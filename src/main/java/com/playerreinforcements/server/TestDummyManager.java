package com.playerreinforcements.server;

import com.playerreinforcements.PlayerReinforcements;
import com.playerreinforcements.config.ReinforcementsConfig;
import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.play.server.SPacketPlayerListItem;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/** Keeps temporary test actors separate from the server's real player list. */
public final class TestDummyManager {
    public static final TestDummyManager INSTANCE = new TestDummyManager();
    private static final int MANUAL_PER_PLAYER = 8;
    private static final int MANUAL_PER_SERVER = 32;
    private final List<TestDummyPlayer> automatic = new ArrayList<>();
    private final Map<UUID, TestDummyPlayer> manual = new LinkedHashMap<>();
    private MinecraftServer server;
    private UUID automaticOwner;
    private boolean automaticSpawned;

    private TestDummyManager() { }

    public void start(MinecraftServer server) {
        stop();
        this.server = server;
    }

    public void stop() {
        removeDummies(automatic);
        removeDummies(manual.values());
        server = null;
        automaticOwner = null;
        automaticSpawned = false;
    }

    public boolean isDummy(Entity player) {
        return player instanceof TestDummyPlayer;
    }

    public List<EntityPlayerMP> members() {
        List<EntityPlayerMP> members = new ArrayList<>(automatic);
        members.addAll(manual.values());
        return Collections.unmodifiableList(members);
    }

    public EntityPlayerMP find(UUID id) {
        TestDummyPlayer requested = manual.get(id);
        if (requested != null) return requested;
        for (TestDummyPlayer dummy : automatic) {
            if (dummy.getUniqueID().equals(id)) return dummy;
        }
        return null;
    }

    public UUID manualOwner(EntityPlayerMP dummy) {
        TestDummyPlayer requested = manual.get(dummy.getUniqueID());
        return requested != null && requested == dummy ? requested.owner() : null;
    }

    public TestDummyPlayer spawnManual(EntityPlayerMP owner, TestDummyPlayer.Behavior behavior) {
        UUID ownerId = owner.getUniqueID();
        if (server == null || server.getPlayerList().getPlayerByUUID(ownerId) != owner
                || owner instanceof FakePlayer || !owner.isEntityAlive() || owner.isSpectator()
                || manual.size() >= MANUAL_PER_SERVER
                || manual.values().stream().filter(dummy -> ownerId.equals(dummy.owner())).count() >= MANUAL_PER_PLAYER) {
            return null;
        }
        Vec3d location = safeLocation(owner, owner, behavior.ordinal());
        if (location == null) return null;

        // Reuse display names when actors leave, but give each spawn a new respawn target ID.
        Set<String> usedNames = manual.values().stream().map(EntityPlayerMP::getName).collect(Collectors.toSet());
        int slot = 1;
        while (usedNames.contains("PRDummy-" + slot)) slot++;
        GameProfile profile = new GameProfile(UUID.randomUUID(), "PRDummy-" + slot);
        TestDummyPlayer dummy = new TestDummyPlayer(server, owner.getServerWorld(), behavior, ownerId, profile);
        if (!spawn(dummy, owner, location)) return null;
        manual.put(dummy.getUniqueID(), dummy);
        return dummy;
    }

    public void tick() {
        if (server == null) return;
        List<EntityPlayerMP> players = server.getPlayerList().getPlayers().stream()
                .filter(p -> !isDummy(p) && !(p instanceof FakePlayer))
                .collect(Collectors.toList());
        updateAutomatic(players);
        if (automatic.isEmpty() && manual.isEmpty()) return;
        // Native spawn and removal already update the sleep flag.
        Set<WorldServer> changedSleepWorlds = new HashSet<>();
        for (TestDummyPlayer dummy : automatic) {
            dummy.setOwner(automaticOwner);
            if (isWorldLoaded(dummy)) {
                updateSleep(dummy, players, changedSleepWorlds);
            } else if (!dummy.isDead) {
                dummy.setDead();
            }
        }
        Iterator<TestDummyPlayer> iterator = manual.values().iterator();
        while (iterator.hasNext()) {
            TestDummyPlayer dummy = iterator.next();
            if (dummy.isDead || !isWorldLoaded(dummy)
                    || server.getPlayerList().getPlayerByUUID(dummy.owner()) == null) {
                iterator.remove();
                removeDummy(dummy);
                sendProfiles(SPacketPlayerListItem.Action.REMOVE_PLAYER, Collections.singletonList(dummy));
            } else {
                updateSleep(dummy, players, changedSleepWorlds);
            }
        }
        for (WorldServer world : changedSleepWorlds) world.updateAllPlayersSleepingFlag();
    }

    private void updateAutomatic(List<EntityPlayerMP> players) {
        if (!ReinforcementsConfig.testDummies() || players.isEmpty()) {
            removeDummies(automatic);
            automaticSpawned = false;
            automaticOwner = null;
            return;
        }
        EntityPlayerMP anchor = players.stream().filter(p -> p.getUniqueID().equals(automaticOwner))
                .findFirst().orElse(players.get(0));
        automaticOwner = anchor.getUniqueID();
        if (!automaticSpawned && anchor.isEntityAlive() && !anchor.isSpectator()) spawnAutomatic(anchor);
    }

    private static boolean isWorldLoaded(TestDummyPlayer dummy) {
        return DimensionManager.getWorld(dummy.dimension) == dummy.getServerWorld();
    }

    private static void updateSleep(TestDummyPlayer dummy, List<EntityPlayerMP> players,
                                    Set<WorldServer> changedSleepWorlds) {
        WorldServer world = dummy.getServerWorld();
        if (dummy.setSleepWithPlayers(allRealPlayersSleeping(players, world))) changedSleepWorlds.add(world);
    }

    private static boolean allRealPlayersSleeping(List<EntityPlayerMP> players, WorldServer world) {
        boolean hasPlayer = false;
        for (EntityPlayerMP player : players) {
            if (player.world != world || player.isSpectator()) continue;
            if (!player.isPlayerSleeping()) return false;
            hasPlayer = true;
        }
        return hasPlayer;
    }

    /** A complete group wipe recreates the actors beside the group's normal respawn anchor. */
    public void resetAfterWipe(EntityPlayerMP anchor) {
        if (server == null || !ReinforcementsConfig.testDummies()) return;
        removeDummies(automatic);
        automaticOwner = anchor.getUniqueID();
        spawnAutomatic(anchor);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onJoinWorld(EntityJoinWorldEvent event) {
        if (server == null || event.getWorld().isRemote || !(event.getEntity() instanceof EntityPlayerMP)
                || isDummy(event.getEntity()) || event.isCanceled() || (automatic.isEmpty() && manual.isEmpty())) return;
        EntityPlayerMP player = (EntityPlayerMP)event.getEntity();
        if (player.connection != null) {
            // The profile must arrive before the tracker sends SPacketSpawnPlayer.
            player.connection.sendPacket(new SPacketPlayerListItem(SPacketPlayerListItem.Action.ADD_PLAYER,
                    members()));
        }
    }

    private void spawnAutomatic(EntityPlayerMP anchor) {
        automaticSpawned = true;
        for (TestDummyPlayer.Behavior behavior : TestDummyPlayer.Behavior.values()) {
            TestDummyPlayer dummy = new TestDummyPlayer(server, anchor.getServerWorld(), behavior, automaticOwner);
            Vec3d location = safeLocation(dummy, anchor, behavior.ordinal());
            if (location == null) location = RespawnLocation.near(dummy, anchor).orElse(anchor.getPositionVector());
            if (spawn(dummy, anchor, location)) automatic.add(dummy);
        }
    }

    private boolean spawn(TestDummyPlayer dummy, EntityPlayerMP anchor, Vec3d location) {
        dummy.setLocationAndAngles(location.x, location.y, location.z, anchor.rotationYaw, 0.0F);
        List<EntityPlayerMP> profile = Collections.singletonList(dummy);
        // Vanilla clients need tab-list profiles to construct visible player entities.
        sendProfiles(SPacketPlayerListItem.Action.ADD_PLAYER, profile);
        if (anchor.getServerWorld().spawnEntity(dummy)) return true;
        sendProfiles(SPacketPlayerListItem.Action.REMOVE_PLAYER, profile);
        dummy.releaseProfile();
        PlayerReinforcements.LOGGER.warn("Could not spawn test dummy {}: a world-spawn hook rejected it.",
                dummy.getName());
        return false;
    }

    private Vec3d safeLocation(EntityPlayerMP actor, EntityPlayerMP anchor, int index) {
        WorldServer world = anchor.getServerWorld();
        BlockPos origin = anchor.getPosition();
        int[] heights = {0, 1, -1, 2, -2, 3, -3};
        for (int radius = 2; radius <= 6; radius++) {
            // Rotate each actor's first search direction so the three spawn apart.
            for (int step = 0; step < 8 * radius; step++) {
                double angle = ((double)step / (8 * radius) + (double)index / 3) * Math.PI * 2;
                int dx = (int)Math.round(Math.cos(angle) * radius);
                int dz = (int)Math.round(Math.sin(angle) * radius);
                for (int dy : heights) {
                    BlockPos feet = origin.add(dx, dy, dz);
                    if (!world.isBlockLoaded(feet) || feet.getY() < 1 || feet.getY() + 2 >= world.getHeight()
                            || !world.getWorldBorder().contains(feet)) continue;
                    BlockPos floor = feet.down();
                    if (!world.getBlockState(floor).isSideSolid(world, floor, EnumFacing.UP)) continue;
                    double x = feet.getX() + 0.5D;
                    double z = feet.getZ() + 0.5D;
                    AxisAlignedBB box = RespawnLocation.standingBox(actor.width, actor.height, x, feet.getY(), z);
                    if (!world.getCollisionBoxes(actor, box).isEmpty() || !world.checkNoEntityCollision(box, actor)) continue;
                    Material ground = world.getBlockState(floor).getMaterial();
                    Material body = world.getBlockState(feet).getMaterial();
                    Material head = world.getBlockState(feet.up()).getMaterial();
                    if (ground == Material.LAVA || ground == Material.FIRE || body == Material.LAVA
                            || body == Material.FIRE || head == Material.LAVA || head == Material.FIRE) continue;
                    return new Vec3d(x, feet.getY(), z);
                }
            }
        }
        return null;
    }

    private void removeDummies(Collection<TestDummyPlayer> dummies) {
        if (server != null && !dummies.isEmpty()) {
            for (TestDummyPlayer dummy : dummies) removeDummy(dummy);
            sendProfiles(SPacketPlayerListItem.Action.REMOVE_PLAYER, new ArrayList<>(dummies));
        }
        dummies.clear();
    }

    private void removeDummy(TestDummyPlayer dummy) {
        dummy.getServerWorld().getPlayerChunkMap().removePlayer(dummy);
        dummy.getServerWorld().removeEntityDangerously(dummy);
        dummy.releaseProfile();
    }

    private void sendProfiles(SPacketPlayerListItem.Action action, List<EntityPlayerMP> dummies) {
        server.getPlayerList().sendPacketToAllPlayers(new SPacketPlayerListItem(action, dummies));
    }
}
