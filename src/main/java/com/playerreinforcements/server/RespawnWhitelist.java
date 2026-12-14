package com.playerreinforcements.server;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

/** Each host controls who can respawn near them. */
final class RespawnWhitelist {
    private final Map<UUID, Map<UUID, Grant>> outgoing = new LinkedHashMap<>();

    enum PlayerTarget { PUBLIC_PLAYER, WHITELISTED, UNAVAILABLE }

    static final class Grant {
        final UUID guest;
        final boolean dummy;
        String name;

        Grant(UUID guest, String name, boolean dummy) {
            this.guest = guest;
            this.name = name;
            this.dummy = dummy;
        }
    }

    Map<UUID, Grant> grants(UUID host) {
        return outgoing.getOrDefault(host, Collections.emptyMap());
    }

    void add(UUID host, Grant grant) {
        if (!host.equals(grant.guest)) {
            outgoing.computeIfAbsent(host, id -> new LinkedHashMap<>()).put(grant.guest, grant);
        }
    }

    void remove(UUID host, UUID guest) {
        Map<UUID, Grant> list = outgoing.get(host);
        if (list == null) return;
        list.remove(guest);
        if (list.isEmpty()) outgoing.remove(host);
    }

    PlayerTarget respawnTarget(UUID player, UUID target, boolean hasPersonalSpawn) {
        if (grants(target).containsKey(player)) return PlayerTarget.WHITELISTED;
        return hasPersonalSpawn ? PlayerTarget.UNAVAILABLE : PlayerTarget.PUBLIC_PLAYER;
    }

    boolean updateName(UUID id, String name) {
        boolean changed = false;
        for (Map<UUID, Grant> list : outgoing.values()) {
            Grant grant = list.get(id);
            if (grant != null && !name.equals(grant.name)) {
                grant.name = name;
                changed = true;
            }
        }
        return changed;
    }

    void pruneDummies(Predicate<UUID> exists) {
        outgoing.values().forEach(list -> list.values().removeIf(grant -> grant.dummy && !exists.test(grant.guest)));
        outgoing.values().removeIf(Map::isEmpty);
    }

    NBTTagList write() {
        NBTTagList entries = new NBTTagList();
        outgoing.forEach((host, guests) -> {
            for (Grant grant : guests.values()) {
                if (grant.dummy) continue;
                NBTTagCompound tag = new NBTTagCompound();
                tag.setUniqueId("Host", host);
                tag.setUniqueId("Guest", grant.guest);
                tag.setString("GuestName", grant.name);
                // Preserve directional grants for saves loaded by an older 1.0.3 build.
                tag.setBoolean("Accepted", true);
                entries.appendTag(tag);
            }
        });
        return entries;
    }

    void read(NBTTagCompound tag) {
        outgoing.clear();
        if (!tag.hasKey("RespawnWhitelist", 9)) {
            migrateTeams(tag.getTagList("Teams", 10));
            return;
        }
        NBTTagList entries = tag.getTagList("RespawnWhitelist", 10);
        for (int i = 0; i < entries.tagCount(); i++) {
            NBTTagCompound entry = entries.getCompoundTagAt(i);
            if (!entry.hasUniqueId("Host") || !entry.hasUniqueId("Guest") || !entry.getBoolean("Accepted")) continue;
            add(entry.getUniqueId("Host"), new Grant(entry.getUniqueId("Guest"), entry.getString("GuestName"), false));
        }
    }

    private void migrateTeams(NBTTagList teams) {
        for (int i = 0; i < teams.tagCount(); i++) {
            NBTTagCompound team = teams.getCompoundTagAt(i);
            if (!team.hasUniqueId("Owner")) continue;
            NBTTagList members = team.getTagList("Members", 10);
            Map<UUID, String> names = new LinkedHashMap<>();
            for (int j = 0; j < members.tagCount(); j++) {
                NBTTagCompound member = members.getCompoundTagAt(j);
                if (member.hasUniqueId("Player")) names.put(member.getUniqueId("Player"), member.getString("Name"));
            }
            if (!names.containsKey(team.getUniqueId("Owner"))) continue;
            for (UUID host : names.keySet()) {
                names.forEach((guest, name) -> add(host, new Grant(guest, name, false)));
            }
        }
    }
}
