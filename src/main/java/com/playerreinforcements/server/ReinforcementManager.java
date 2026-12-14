package com.playerreinforcements.server;

import com.playerreinforcements.PlayerReinforcements;
import com.playerreinforcements.config.ReinforcementsConfig;
import com.playerreinforcements.network.StatusMessage;
import com.playerreinforcements.network.WhitelistRequestMessage.Action;
import com.playerreinforcements.network.WhitelistStateMessage;
import com.playerreinforcements.server.RespawnWhitelist.PlayerTarget;
import com.playerreinforcements.network.MinigameStateMessage;
import com.playerreinforcements.network.MinigameScoresMessage;
import com.playerreinforcements.minigame.MinigameSession;
import com.mojang.authlib.properties.Property;
import net.minecraft.command.CommandException;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.play.server.SPacketUpdateHealth;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** All world access and respawn decisions run on the server thread. */
public final class ReinforcementManager {
    public static final ReinforcementManager INSTANCE = new ReinforcementManager();
    private MinecraftServer server;
    private ReinforcementsData saved;
    private PlayerSettlementsCompat settlements;
    private final TestDummyManager dummies = TestDummyManager.INSTANCE;
    private final Set<UUID> reconnectingDeadPlayers = new HashSet<>();
    private final Map<UUID, MinigamePlayer> minigames = new HashMap<>();

    private ReinforcementManager() { }

    public void start(MinecraftServer server) {
        this.server = server;
        this.saved = null;
        this.settlements = PlayerSettlementsCompat.connectIfLoaded();
        minigames.clear();
        reconnectingDeadPlayers.clear();
        dummies.start(server);
        data().rememberExistingPlayers(server.getPlayerList().getAvailablePlayerDat());
        NBTTagCompound host = server.getWorld(0).getWorldInfo().getPlayerNBTTagCompound();
        if (host != null && host.hasUniqueId("UUID")) data().markJoined(host.getUniqueId("UUID"));
    }

    public void stop() {
        dummies.stop();
        minigames.clear();
        reconnectingDeadPlayers.clear();
        server = null;
        saved = null;
        settlements = null;
    }

    private ReinforcementsData data() {
        if (saved == null) saved = ReinforcementsData.get(server.getWorld(0));
        return saved;
    }

    private long now() { return server.getWorld(0).getTotalWorldTime(); }

    public boolean isWaiting(UUID id) {
        return server != null && server.getWorld(0) != null && data().queue.isWaiting(id);
    }

    private boolean member(EntityPlayerMP player) {
        return !(player instanceof FakePlayer) && !dummies.isDummy(player) && !player.isSpectator();
    }

    private boolean living(EntityPlayerMP player) {
        return (member(player) || dummies.isDummy(player)) && player.isEntityAlive()
                && !isWaiting(player.getUniqueID()) && !player.queuedEndExit;
    }

    private boolean rememberDeath(EntityPlayerMP player) {
        boolean changed = data().queue.markDead(player.getUniqueID(), now());
        if (changed) data().markDirty();
        return changed;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.player instanceof EntityPlayerMP) || server == null) return;
        EntityPlayerMP player = (EntityPlayerMP) event.player;
        minigames.remove(player.getUniqueID());
        boolean firstJoin = !(player instanceof FakePlayer) && !dummies.isDummy(player)
                && data().markJoined(player.getUniqueID());
        if (data().whitelist.updateName(player.getUniqueID(), player.getName())) data().markDirty();
        if (isWaiting(player.getUniqueID())) {
            // A reconnect must not revive someone or restart the persisted cooldown.
            player.setHealth(0.0F);
            reconnectingDeadPlayers.add(player.getUniqueID());
            return;
        }
        if (firstJoin && living(player)) {
            joinLivingGroup(player);
        }
        sendStatus(player);
        broadcastWaiting();
    }

    private void joinLivingGroup(EntityPlayerMP player) {
        boolean hasTeammate = false;
        for (EntityPlayerMP candidate : server.getPlayerList().getPlayers()) {
            if (candidate == player || !member(candidate) || !living(candidate)) continue;
            hasTeammate = true;
            Optional<Vec3d> location = RespawnLocation.near(player, candidate);
            if (location.isPresent()) {
                place(player, candidate, location.get());
                return;
            }
        }
        if (hasTeammate) {
            PlayerReinforcements.LOGGER.warn("Could not find a safe initial group spawn for {}.", player.getName());
        }
    }

    @SubscribeEvent
    public void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || server == null || server.getWorld(0) == null) return;
        dummies.tick();
        boolean changed = false;
        List<EntityPlayerMP> newlyDead = new ArrayList<>();
        for (EntityPlayerMP player : server.getPlayerList().getPlayers()) {
            if (!member(player)) continue;
            changed |= reconnectingDeadPlayers.remove(player.getUniqueID());
            // Observe accepted deaths after every LivingDeathEvent subscriber has run.
            if (player.getHealth() <= 0.0F && !player.queuedEndExit && !isWaiting(player.getUniqueID())) {
                if (rememberDeath(player)) newlyDead.add(player);
            }
        }
        reconnectingDeadPlayers.clear();
        // Take every initial decision before respawning anyone from this tick's deaths.
        Map<EntityPlayerMP, InitialDestination> initialDestinations = new LinkedHashMap<>();
        for (EntityPlayerMP player : newlyDead) {
            boolean personal = hasPersonalSpawn(player);
            InitialDestination destination = initialDestination(personal, availableColony() != null, livingRoster(player, personal));
            if (destination != null) initialDestinations.put(player, destination);
        }
        initialDestinations.forEach((player, destination) -> respawn(player, destination.target, destination.colony, false));
        tickMinigames();
        if (changed || !newlyDead.isEmpty() || now() % 20 == 0) {
            data().whitelist.pruneDummies(id -> {
                EntityPlayerMP dummy = dummies.find(id);
                return dummy != null && living(dummy);
            });
            broadcastWaiting();
        }
    }

    public void sendStatus(EntityPlayerMP player) {
        sendStatus(player, "");
    }

    private void sendStatus(EntityPlayerMP player, String error) {
        if (server == null || player.connection == null || !player.connection.netManager.isChannelOpen()
                || reconnectingDeadPlayers.contains(player.getUniqueID())) return;
        boolean waiting = isWaiting(player.getUniqueID());
        boolean personal = waiting && hasPersonalSpawn(player);
        boolean colony = waiting && availableColony() != null;
        List<StatusMessage.Teammate> roster = waiting ? livingRoster(player, personal) : Collections.emptyList();
        boolean publicPlayers = roster.stream().anyMatch(target -> !target.namedTeammate);
        long remaining = publicPlayers ? data().queue.remaining(player.getUniqueID(), now()) : 0;
        PlayerReinforcements.NETWORK.sendTo(new StatusMessage(waiting, (int) Math.min(Integer.MAX_VALUE, remaining),
                waiting && roster.isEmpty(), roster, error, ReinforcementsConfig.showTeammateDimensions(),
                ReinforcementsConfig.enableDeathMinigames(), ReinforcementsConfig.minigameReducesRespawnTimer(),
                personal, colony), player);
    }

    private PlayerTarget playerTarget(EntityPlayerMP player, EntityPlayerMP target, boolean personal) {
        if (!member(player) || target == null || player == target || !living(target)) return PlayerTarget.UNAVAILABLE;
        return data().whitelist.respawnTarget(player.getUniqueID(), target.getUniqueID(), personal);
    }

    private List<StatusMessage.Teammate> livingRoster(EntityPlayerMP player, boolean personal) {
        List<StatusMessage.Teammate> roster = new ArrayList<>();
        addLivingPlayers(player, server.getPlayerList().getPlayers(), roster, personal);
        addLivingPlayers(player, dummies.members(), roster, personal);
        return roster;
    }

    private void addLivingPlayers(EntityPlayerMP player, List<EntityPlayerMP> candidates,
                                  List<StatusMessage.Teammate> roster, boolean personal) {
        for (EntityPlayerMP candidate : candidates) {
            PlayerTarget type = playerTarget(player, candidate, personal);
            if (type != PlayerTarget.UNAVAILABLE) {
                roster.add(new StatusMessage.Teammate(candidate.getUniqueID(), candidate.getName(),
                        candidate.dimension, type == PlayerTarget.WHITELISTED));
            }
        }
    }

    private void broadcastWaiting() {
        for (EntityPlayerMP player : server.getPlayerList().getPlayers()) {
            if (isWaiting(player.getUniqueID())) sendStatus(player);
        }
    }

    static InitialDestination initialDestination(boolean personal, boolean colony, List<StatusMessage.Teammate> roster) {
        int choices = roster.size() + (personal ? 1 : 0) + (colony ? 1 : 0);
        if (choices > 1) return null;
        if (roster.isEmpty()) return new InitialDestination(null, colony); // Includes the normal world fallback.
        StatusMessage.Teammate onlyPlayer = roster.get(0);
        return onlyPlayer.namedTeammate ? new InitialDestination(onlyPlayer.id, false) : null;
    }

    static final class InitialDestination {
        final UUID target;
        final boolean colony;

        InitialDestination(UUID target, boolean colony) {
            this.target = target;
            this.colony = colony;
        }
    }

    public void requestRespawn(EntityPlayerMP player, UUID targetId, boolean colony) {
        respawn(player, targetId, colony, true);
    }

    private void respawn(EntityPlayerMP player, UUID targetId, boolean colony, boolean refreshOthers) {
        if (!isConnectedPlayer(player) || player.queuedEndExit || !isWaiting(player.getUniqueID())) return;
        player.markPlayerActive();
        if (colony) {
            respawnAtColony(player, refreshOthers);
            return;
        }
        if (targetId == null) {
            boolean personal = hasPersonalSpawn(player);
            boolean hasPlayerTargets = !livingRoster(player, personal).isEmpty();
            // An initial fallback was decided before any other player from this tick was revived.
            if (refreshOthers && hasPlayerTargets && !personal) {
                sendStatus(player, "playerreinforcements.error.spawnpoint");
                return;
            }
            boolean resetDummies = ReinforcementsConfig.testDummies() && member(player)
                    && !hasPlayerTargets;
            EntityPlayerMP fresh = respawnNormally(player);
            if (resetDummies) dummies.resetAfterWipe(fresh);
            if (refreshOthers) broadcastWaiting();
            return;
        }
        EntityPlayerMP target = server.getPlayerList().getPlayerByUUID(targetId);
        if (target == null) target = dummies.find(targetId);
        PlayerTarget type = playerTarget(player, target, hasPersonalSpawn(player));
        if (type == PlayerTarget.UNAVAILABLE) {
            sendStatus(player, "playerreinforcements.error.target");
            return;
        }
        if (data().queue.remaining(player.getUniqueID(), now()) > 0
                && type == PlayerTarget.PUBLIC_PLAYER) {
            sendStatus(player);
            return;
        }
        Optional<Vec3d> location = RespawnLocation.near(player, target);
        if (!location.isPresent()) {
            sendStatus(player, "playerreinforcements.error.location");
            return;
        }
        EntityPlayerMP fresh = recreate(player);
        place(fresh, target, location.get());
        finish(fresh);
        if (refreshOthers) broadcastWaiting();
    }

    private boolean hasPersonalSpawn(EntityPlayerMP player) {
        // Resolve the same dimension and spawnpoint as Forge's recreatePlayerEntity.
        WorldServer world = server.getWorld(player.dimension);
        if (world == null) {
            world = server.getWorld(player.getSpawnDimension());
        } else if (!world.provider.canRespawnHere()) {
            world = server.getWorld(world.provider.getRespawnDimension(player));
        }
        if (world == null) world = server.getWorld(0);
        int dimension = world.provider.getDimension();
        BlockPos spawn = player.getBedLocation(dimension);
        return spawn != null && EntityPlayer.getBedSpawnLocation(world, spawn, player.isSpawnForced(dimension)) != null;
    }

    private WorldColony availableColony() {
        WorldColony colony = null;
        if (settlements != null) {
            try {
                colony = settlements.findColony(server.getWorld(0));
            } catch (ReflectiveOperationException | LinkageError e) {
                PlayerReinforcements.LOGGER.warn("Could not read the PlayerSettlements World Settlement.", e);
                settlements = null;
            }
        }
        if (colony == null) colony = data().colony;
        return colony != null && DimensionManager.isDimensionRegistered(colony.dimension) ? colony : null;
    }

    private void respawnAtColony(EntityPlayerMP player, boolean refreshOthers) {
        WorldColony colony = availableColony();
        if (colony == null) {
            sendStatus(player, "playerreinforcements.error.colony");
            return;
        }
        Optional<Vec3d> location = colony.resolve(server.getWorld(colony.dimension), player);
        if (!location.isPresent()) {
            sendStatus(player, "playerreinforcements.error.colony");
            return;
        }
        EntityPlayerMP fresh = recreate(player);
        place(fresh, colony.dimension, fresh.rotationYaw, location.get());
        finish(fresh);
        if (refreshOthers) broadcastWaiting();
    }

    void setColony(EntityPlayerMP player) throws CommandException {
        if (!isConnectedPlayer(player) || !living(player)) throw new CommandException("Stand at the colony while alive.");
        WorldColony colony = new WorldColony(player.dimension, player.getPosition());
        if (!colony.resolve(player.getServerWorld(), player).isPresent()) {
            throw new CommandException("Stand near a safe place to respawn before setting the World Colony.");
        }
        data().setColony(colony);
        broadcastWaiting();
    }

    void clearColony() {
        data().setColony(null);
        broadcastWaiting();
    }

    TestDummyPlayer spawnDummy(EntityPlayerMP player, TestDummyPlayer.Behavior behavior) throws CommandException {
        if (!isConnectedPlayer(player) || !living(player)) throw new CommandException("Only a living player can spawn a dummy.");
        TestDummyPlayer dummy = dummies.spawnManual(player, behavior);
        if (dummy == null) throw new CommandException("Dummy could not spawn. Check for nearby open space or live test dummies.");
        broadcastWaiting();
        return dummy;
    }

    public void requestSkipTime(EntityPlayerMP player) {
        if (ReinforcementsCommand.canUseOperatorCommands(player)) clearRespawnTimer(player);
    }

    void skipTime(EntityPlayerMP player) throws CommandException {
        if (!clearRespawnTimer(player)) throw new CommandException("That player has no active respawn timer.");
    }

    private boolean clearRespawnTimer(EntityPlayerMP player) {
        if (!isConnectedPlayer(player) || !data().queue.reduce(player.getUniqueID(), Long.MAX_VALUE, now())) {
            return false;
        }
        data().markDirty();
        sendStatus(player);
        return true;
    }

    private EntityPlayerMP respawnNormally(EntityPlayerMP dead) {
        EntityPlayerMP fresh = recreate(dead);
        finish(fresh);
        return fresh;
    }

    private EntityPlayerMP recreate(EntityPlayerMP dead) {
        // Keep normal Forge clone/respawn hooks for First Aid, Corpse Complex, and other mods.
        EntityPlayerMP fresh = server.getPlayerList().recreatePlayerEntity(dead, dead.dimension, false);
        fresh.connection.player = fresh;
        return fresh;
    }

    private void place(EntityPlayerMP fresh, EntityPlayerMP anchor, Vec3d location) {
        place(fresh, anchor.dimension, anchor.rotationYaw, location);
    }

    private void place(EntityPlayerMP fresh, int dimension, float yaw, Vec3d location) {
        if (fresh.dimension != dimension) {
            // A placement teleporter preserves dimension-change synchronization without creating portals.
            server.getPlayerList().transferPlayerToDimension(fresh, dimension,
                    (world, entity, ignored) -> entity.setLocationAndAngles(location.x, location.y, location.z, yaw, 0.0F));
        }
        fresh.connection.setPlayerLocation(location.x, location.y, location.z, yaw, 0.0F);
        fresh.motionX = fresh.motionY = fresh.motionZ = 0.0D;
        fresh.fallDistance = 0.0F;
    }

    private void finish(EntityPlayerMP fresh) {
        minigames.remove(fresh.getUniqueID());
        reconnectingDeadPlayers.remove(fresh.getUniqueID());
        if (data().queue.remove(fresh.getUniqueID())) data().markDirty();
        // Send health before status so the client can close the death screen immediately.
        fresh.connection.sendPacket(new SPacketUpdateHealth(fresh.getHealth(), fresh.getFoodStats().getFoodLevel(),
                fresh.getFoodStats().getSaturationLevel()));
        sendStatus(fresh);
    }

    WhitelistStateMessage whitelistState(EntityPlayerMP player, boolean clearInput) {
        UUID id = player.getUniqueID();
        WhitelistStateMessage message = new WhitelistStateMessage(clearInput);
        for (RespawnWhitelist.Grant grant : data().whitelist.grants(id).values()) {
            boolean online = server.getPlayerList().getPlayerByUUID(grant.guest) != null || dummies.find(grant.guest) != null;
            message.grants.add(new WhitelistStateMessage.Entry(grant.guest, grant.name, online));
        }
        List<EntityPlayerMP> candidates = new ArrayList<>(server.getPlayerList().getPlayers());
        candidates.addAll(dummies.members());
        for (EntityPlayerMP candidate : candidates) {
            if (candidate != player && !(candidate instanceof FakePlayer)
                    && (!dummies.isDummy(candidate) || living(candidate))
                    && !data().whitelist.grants(id).containsKey(candidate.getUniqueID())) {
                message.candidates.add(candidate.getName());
            }
        }
        message.candidates.sort(String.CASE_INSENSITIVE_ORDER);
        return message;
    }

    String performWhitelistAction(EntityPlayerMP player, Action action, String argument) throws CommandException {
        if (!isConnectedPlayer(player) || player instanceof FakePlayer) throw new CommandException("Player unavailable.");
        if (action == Action.LIST) return "";
        player.markPlayerActive();
        String feedback = WhitelistActions.apply(data().whitelist, server.getPlayerList(), dummies, player, action, argument);
        data().markDirty();
        broadcastWaiting();
        return feedback;
    }

    public void requestWhitelistAction(EntityPlayerMP player, Action action, String argument) {
        if (!isConnectedPlayer(player)) return;
        boolean clearInput = false;
        try {
            performWhitelistAction(player, action, argument);
            clearInput = action == Action.ADD;
        } catch (CommandException ignored) {
            // Refresh the rows and keep the typed name available to correct.
        }
        PlayerReinforcements.NETWORK.sendTo(whitelistState(player, clearInput), player);
    }

    private boolean canPlayMinigames(EntityPlayerMP player, boolean waiting) {
        return ReinforcementsConfig.enableDeathMinigames() && player != null && isWaiting(player.getUniqueID()) == waiting
                && (waiting || (player.isEntityAlive() && !player.queuedEndExit));
    }

    private boolean isConnectedPlayer(EntityPlayerMP player) {
        return server != null && server.getPlayerList().getPlayerByUUID(player.getUniqueID()) == player
                && player.connection != null && player.connection.player == player;
    }

    public void minigamePanel(EntityPlayerMP player, boolean open, boolean waiting) {
        if (!isConnectedPlayer(player)) return;
        UUID id = player.getUniqueID();
        MinigamePlayer viewer = minigames.get(id);
        if (!open) {
            if (viewer != null && viewer.waiting == waiting) minigames.remove(id);
            return;
        }
        if (!canPlayMinigames(player, waiting) || (viewer != null && viewer.waiting == waiting)) return;
        minigames.put(id, new MinigamePlayer(waiting));
        sendHighScores(player, MinigameSession.FLAPPY, data().highScores.leader(MinigameSession.FLAPPY));
        sendHighScores(player, MinigameSession.TETRIS, data().highScores.leader(MinigameSession.TETRIS));
    }

    /** Only authenticated clients with an open panel can control server-owned games. */
    public void minigameInput(EntityPlayerMP player, int startType, int controls) {
        if (!isConnectedPlayer(player) || startType < -1 || startType > MinigameSession.TETRIS
                || (controls & ~MinigameSession.ALL_CONTROLS) != 0) return;
        MinigamePlayer viewer = minigames.get(player.getUniqueID());
        if (viewer == null || !canPlayMinigames(player, viewer.waiting)) return;
        MinigameRun run = viewer.run;
        if (startType >= 0) {
            // Bound reset requests; a reset never awards or re-awards any points.
            if (run != null && now() - run.startedAt < 10
                    && (startType != run.session.type() || !run.session.gameOver())) return;
            run = new MinigameRun(new MinigameSession(startType, player.getServerWorld().rand.nextLong()), now());
            viewer.run = run;
        }
        if (run != null) run.controls |= controls;
    }

    private void tickMinigames() {
        Iterator<Map.Entry<UUID, MinigamePlayer>> iterator = minigames.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, MinigamePlayer> entry = iterator.next();
            EntityPlayerMP player = server.getPlayerList().getPlayerByUUID(entry.getKey());
            MinigamePlayer viewer = entry.getValue();
            if (!canPlayMinigames(player, viewer.waiting)) {
                iterator.remove();
                continue;
            }
            MinigameRun run = viewer.run;
            if (run == null) continue;
            int previous = run.session.score();
            boolean changed = run.session.tick(run.controls);
            run.controls = 0;
            int points = run.session.score() - previous;
            if (points > 0) {
                Iterator<Property> textures = player.getGameProfile().getProperties().get("textures").iterator();
                Property skin = textures.hasNext() ? textures.next() : null;
                if (data().highScores.record(run.session.type(), entry.getKey(), player.getName(), run.session.score(),
                        skin == null ? "" : skin.getValue(), skin == null || !skin.hasSignature() ? "" : skin.getSignature())) {
                    data().markDirty();
                    broadcastHighScores(run.session.type());
                }
            }
            if (points > 0 && viewer.waiting && ReinforcementsConfig.minigameReducesRespawnTimer()
                    && data().queue.reduce(entry.getKey(), (long) points * 200L, now())) {
                data().markDirty();
                sendStatus(player);
            }
            if (changed || !run.published) {
                PlayerReinforcements.NETWORK.sendTo(new MinigameStateMessage(run.session), player);
                run.published = true;
            }
        }
    }

    private void sendHighScores(EntityPlayerMP player, int game, MinigameHighScores.Entry leader) {
        PlayerReinforcements.NETWORK.sendTo(new MinigameScoresMessage(game,
                data().highScores.best(game, player.getUniqueID()),
                leader == null ? null : leader.player, leader == null ? "" : leader.name,
                leader == null ? 0 : leader.score, leader == null ? "" : leader.texture,
                leader == null ? "" : leader.textureSignature), player);
    }

    private void broadcastHighScores(int game) {
        MinigameHighScores.Entry leader = data().highScores.leader(game);
        for (Map.Entry<UUID, MinigamePlayer> entry : minigames.entrySet()) {
            EntityPlayerMP player = server.getPlayerList().getPlayerByUUID(entry.getKey());
            if (canPlayMinigames(player, entry.getValue().waiting)) sendHighScores(player, game, leader);
        }
    }

    private static final class MinigamePlayer {
        private final boolean waiting;
        private MinigameRun run;

        private MinigamePlayer(boolean waiting) {
            this.waiting = waiting;
        }
    }

    private static final class MinigameRun {
        private final MinigameSession session;
        private final long startedAt;
        private int controls;
        private boolean published;

        private MinigameRun(MinigameSession session, long startedAt) {
            this.session = session;
            this.startedAt = startedAt;
        }
    }
}
