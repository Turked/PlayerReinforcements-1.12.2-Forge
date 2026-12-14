package com.playerreinforcements.server;

import com.playerreinforcements.network.WhitelistRequestMessage.Action;
import com.playerreinforcements.network.WhitelistStateMessage;
import java.util.UUID;
import net.minecraft.command.CommandException;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.management.PlayerList;
import net.minecraftforge.common.util.FakePlayer;

final class WhitelistActions {
    private WhitelistActions() { }

    static String apply(RespawnWhitelist whitelist, PlayerList players, TestDummyManager dummies,
                        EntityPlayerMP player, Action action, String argument) throws CommandException {
        UUID host = player.getUniqueID();
        if (action == Action.ADD) {
            EntityPlayerMP guest = players.getPlayerByUsername(argument);
            if (guest == null) {
                guest = dummies.members().stream()
                        .filter(dummy -> dummy.isEntityAlive() && dummy.getName().equalsIgnoreCase(argument))
                        .findFirst().orElse(null);
            }
            if (guest == null || guest instanceof FakePlayer || guest == player) {
                throw new CommandException("Enter the name of another online player or a living test dummy.");
            }
            UUID guestId = guest.getUniqueID();
            if (whitelist.grants(host).containsKey(guestId)) throw new CommandException("That player is already on your whitelist.");
            if (whitelist.grants(host).size() >= WhitelistStateMessage.MAX_ROWS) throw new CommandException("Your whitelist is full.");
            whitelist.add(host, new RespawnWhitelist.Grant(guestId, guest.getName(), dummies.isDummy(guest)));
            return "Added " + guest.getName() + ".";
        }
        if (action == Action.REMOVE) {
            RespawnWhitelist.Grant match = null;
            for (RespawnWhitelist.Grant grant : whitelist.grants(host).values()) {
                if (grant.guest.toString().equalsIgnoreCase(argument)) {
                    match = grant;
                    break;
                }
                if (grant.name.equalsIgnoreCase(argument)) {
                    if (match != null) throw new CommandException("More than one player matches that name. Use the Whitelist screen.");
                    match = grant;
                }
            }
            if (match == null) throw new CommandException("That player is not on your whitelist.");
            whitelist.remove(host, match.guest);
            return "Removed " + match.name + ".";
        }
        return "";
    }
}
