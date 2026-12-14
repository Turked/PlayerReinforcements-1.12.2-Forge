package com.playerreinforcements.network;

import com.playerreinforcements.server.ReinforcementManager;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

public final class RequestRespawnMessage implements IMessage {
    private static final int NORMAL = 0;
    private static final int PLAYER = 1;
    private static final int COLONY = 2;

    private boolean colony;
    private UUID target;

    public RequestRespawnMessage() {
    }

    public RequestRespawnMessage(UUID target) {
        this.target = target;
    }

    public static RequestRespawnMessage atColony() {
        RequestRespawnMessage message = new RequestRespawnMessage();
        message.colony = true;
        return message;
    }

    public UUID getTarget() {
        return target;
    }

    public boolean isColony() {
        return colony;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        int type = buf.readUnsignedByte();
        if (type > COLONY) throw new IllegalArgumentException("Invalid respawn destination");
        colony = type == COLONY;
        target = type == PLAYER ? new UUID(buf.readLong(), buf.readLong()) : null;
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeByte(colony ? COLONY : target == null ? NORMAL : PLAYER);
        if (target != null) {
            buf.writeLong(target.getMostSignificantBits());
            buf.writeLong(target.getLeastSignificantBits());
        }
    }

    public static final class Handler implements IMessageHandler<RequestRespawnMessage, IMessage> {
        @Override
        public IMessage onMessage(RequestRespawnMessage message, MessageContext ctx) {
            EntityPlayerMP sender = ctx.getServerHandler().player;
            sender.getServerWorld().addScheduledTask(() -> ReinforcementManager.INSTANCE.requestRespawn(sender, message.target, message.colony));
            return null;
        }
    }
}
