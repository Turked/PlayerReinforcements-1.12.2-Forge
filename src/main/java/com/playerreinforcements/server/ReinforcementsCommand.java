package com.playerreinforcements.server;

import com.playerreinforcements.network.WhitelistRequestMessage.Action;
import com.playerreinforcements.network.WhitelistStateMessage;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;

public final class ReinforcementsCommand extends CommandBase {
    private static final String NAME = "playerreinforcements";
    private static final List<String> ACTIONS = Arrays.stream(Action.values())
            .map(action -> action.name().toLowerCase(Locale.ROOT)).collect(Collectors.toList());

    @Override
    public String getName() {
        return NAME;
    }

    static boolean canUseOperatorCommands(ICommandSender sender) {
        return sender.canUseCommand(2, NAME);
    }

    @Override
    public List<String> getAliases() {
        return Collections.singletonList("PlayerReinforcements");
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public boolean checkPermission(MinecraftServer server, ICommandSender sender) {
        // Minecraft's default command check can reject non-operators even at permission level zero.
        // The operator-only subcommands still check permission before executing.
        return sender instanceof EntityPlayerMP || super.checkPermission(server, sender);
    }

    @Override
    public String getUsage(ICommandSender sender) {
        return "/PlayerReinforcements <whitelist|dummy <runner|still|follow>|skipTime [player]|colony <set|clear>>";
    }

    @Override
    public void execute(MinecraftServer server, ICommandSender sender, String[] args) throws CommandException {
        if (args.length == 0) throw new WrongUsageException(getUsage(sender));
        String subcommand = args[0].toLowerCase(Locale.ROOT);
        if ("whitelist".equals(subcommand)) {
            executeWhitelist(sender, args);
            return;
        }
        if (!canUseOperatorCommands(sender)) throw new CommandException("commands.generic.permission");
        ReinforcementManager manager = ReinforcementManager.INSTANCE;
        switch (subcommand) {
            case "dummy":
                if (args.length != 2) throw new WrongUsageException("/PlayerReinforcements dummy <runner|still|follow>");
                TestDummyPlayer.Behavior behavior;
                try {
                    behavior = TestDummyPlayer.Behavior.valueOf(args[1].toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    throw new WrongUsageException("/PlayerReinforcements dummy <runner|still|follow>");
                }
                TestDummyPlayer dummy = manager.spawnDummy(getCommandSenderAsPlayer(sender), behavior);
                sender.sendMessage(new TextComponentString("Spawned " + dummy.getName() + " (" + args[1].toLowerCase(Locale.ROOT) + ")."));
                break;
            case "skiptime":
                if (args.length > 2) throw new WrongUsageException("/PlayerReinforcements skipTime [player]");
                EntityPlayerMP target = args.length == 2 ? getPlayer(server, sender, args[1]) : getCommandSenderAsPlayer(sender);
                manager.skipTime(target);
                sender.sendMessage(new TextComponentString("Skipped the current respawn timer for " + target.getName() + "."));
                break;
            case "colony":
                if (args.length == 2 && "set".equalsIgnoreCase(args[1])) {
                    manager.setColony(getCommandSenderAsPlayer(sender));
                    sender.sendMessage(new TextComponentString("Set the World Colony at your current location."));
                } else if (args.length == 2 && "clear".equalsIgnoreCase(args[1])) {
                    manager.clearColony();
                    sender.sendMessage(new TextComponentString("Cleared the World Colony."));
                } else {
                    throw new WrongUsageException("/PlayerReinforcements colony <set|clear>");
                }
                break;
            default:
                throw new WrongUsageException(getUsage(sender));
        }
    }

    private void executeWhitelist(ICommandSender sender, String[] args) throws CommandException {
        String usage = "/PlayerReinforcements Whitelist <List|Add <player>|Remove <player>>";
        Action action;
        try {
            action = args.length == 1 ? Action.LIST : Action.valueOf(args[1].toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new WrongUsageException(usage);
        }
        if ((action.needsArgument && args.length != 3) || (!action.needsArgument && args.length > 2)) {
            throw new WrongUsageException(usage);
        }
        EntityPlayerMP player = getCommandSenderAsPlayer(sender);
        ReinforcementManager manager = ReinforcementManager.INSTANCE;
        String feedback = manager.performWhitelistAction(player, action, action.needsArgument ? args[2] : "");
        if (action == Action.LIST) {
            String roster = manager.whitelistState(player, false).grants.stream().map(entry -> entry.name)
                    .collect(Collectors.joining(", "));
            feedback = roster.isEmpty() ? "Your respawn whitelist is empty." : "Respawn whitelist: " + roster;
        }
        player.sendMessage(new TextComponentString(feedback));
    }

    @Override
    public List<String> getTabCompletions(MinecraftServer server, ICommandSender sender, String[] args, BlockPos pos) {
        boolean operator = canUseOperatorCommands(sender);
        if (args.length == 1) {
            return operator ? getListOfStringsMatchingLastWord(args, "whitelist", "dummy", "skipTime", "colony")
                    : getListOfStringsMatchingLastWord(args, "whitelist");
        }
        if (!"whitelist".equalsIgnoreCase(args[0])) {
            if (args.length != 2 || !operator) return Collections.emptyList();
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "dummy": return getListOfStringsMatchingLastWord(args, "runner", "still", "follow");
                case "skiptime": return getListOfStringsMatchingLastWord(args, server.getOnlinePlayerNames());
                case "colony": return getListOfStringsMatchingLastWord(args, "set", "clear");
                default: return Collections.emptyList();
            }
        }
        if (args.length == 2) return getListOfStringsMatchingLastWord(args, ACTIONS);
        if (args.length == 3 && sender instanceof EntityPlayerMP) {
            WhitelistStateMessage state = ReinforcementManager.INSTANCE.whitelistState((EntityPlayerMP) sender, false);
            if ("add".equalsIgnoreCase(args[1])) return getListOfStringsMatchingLastWord(args, state.candidates);
            if ("remove".equalsIgnoreCase(args[1])) {
                return getListOfStringsMatchingLastWord(args, state.grants.stream().map(entry -> entry.name).collect(Collectors.toList()));
            }
        }
        return Collections.emptyList();
    }
}
