package com.playerreinforcements.network;

import com.playerreinforcements.PlayerReinforcements;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraftforge.fml.common.network.ByteBufUtils;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

public final class WhitelistStateMessage implements IMessage {
    public static final int MAX_ROWS = 1024;
    public boolean clearInput;
    public final List<Entry> grants = new ArrayList<>();
    public final List<String> candidates = new ArrayList<>();

    public WhitelistStateMessage() { }

    public WhitelistStateMessage(boolean clearInput) {
        this.clearInput = clearInput;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        clearInput = buf.readBoolean();
        int count = readCount(buf);
        for (int i = 0; i < count; i++) {
            UUID id = new UUID(buf.readLong(), buf.readLong());
            grants.add(new Entry(id, ByteBufUtils.readUTF8String(buf), buf.readBoolean()));
        }
        count = readCount(buf);
        for (int i = 0; i < count; i++) candidates.add(ByteBufUtils.readUTF8String(buf));
    }

    private static int readCount(ByteBuf buf) {
        int count = buf.readUnsignedShort();
        if (count > MAX_ROWS) throw new IllegalArgumentException("Invalid whitelist row count");
        return count;
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeBoolean(clearInput);
        int count = Math.min(grants.size(), MAX_ROWS);
        buf.writeShort(count);
        for (int i = 0; i < count; i++) {
            Entry entry = grants.get(i);
            buf.writeLong(entry.id.getMostSignificantBits());
            buf.writeLong(entry.id.getLeastSignificantBits());
            ByteBufUtils.writeUTF8String(buf, entry.name);
            buf.writeBoolean(entry.online);
        }
        count = Math.min(candidates.size(), MAX_ROWS);
        buf.writeShort(count);
        for (int i = 0; i < count; i++) ByteBufUtils.writeUTF8String(buf, candidates.get(i));
    }

    public static final class Entry {
        public final UUID id;
        public final String name;
        public final boolean online;

        public Entry(UUID id, String name, boolean online) {
            this.id = id;
            this.name = name;
            this.online = online;
        }
    }

    public static final class Handler implements IMessageHandler<WhitelistStateMessage, IMessage> {
        @Override
        public IMessage onMessage(WhitelistStateMessage message, MessageContext ctx) {
            PlayerReinforcements.PROXY.receiveWhitelist(message);
            return null;
        }
    }
}
