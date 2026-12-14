package com.playerreinforcements.network;

import com.playerreinforcements.server.ReinforcementManager;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.fml.common.network.ByteBufUtils;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

public final class WhitelistRequestMessage implements IMessage {
    public enum Action {
        LIST(false), ADD(true), REMOVE(true);

        public final boolean needsArgument;

        Action(boolean needsArgument) {
            this.needsArgument = needsArgument;
        }
    }

    private Action action;
    private String argument;

    public WhitelistRequestMessage() { }

    public WhitelistRequestMessage(Action action, String argument) {
        this.action = action;
        this.argument = argument;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        int index = buf.readUnsignedByte();
        if (index >= Action.values().length) throw new IllegalArgumentException("Invalid whitelist action");
        action = Action.values()[index];
        argument = ByteBufUtils.readUTF8String(buf);
        if (argument.length() > 36) throw new IllegalArgumentException("Invalid whitelist argument");
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeByte(action.ordinal());
        ByteBufUtils.writeUTF8String(buf, argument);
    }

    public static final class Handler implements IMessageHandler<WhitelistRequestMessage, IMessage> {
        @Override
        public IMessage onMessage(WhitelistRequestMessage message, MessageContext ctx) {
            EntityPlayerMP sender = ctx.getServerHandler().player;
            sender.getServerWorld().addScheduledTask(() ->
                    ReinforcementManager.INSTANCE.requestWhitelistAction(sender, message.action, message.argument));
            return null;
        }
    }
}
