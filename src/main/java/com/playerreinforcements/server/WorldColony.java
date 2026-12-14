package com.playerreinforcements.server;

import java.util.Optional;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.Constants;

/** A server-defined respawn anchor shared across dimensions and teams. */
final class WorldColony {
    final int dimension;
    final BlockPos position;

    WorldColony(int dimension, BlockPos position) {
        this.dimension = dimension;
        this.position = position.toImmutable();
    }

    /** Called on the server thread when validating or using the anchor. */
    Optional<Vec3d> resolve(WorldServer world, EntityPlayerMP player) {
        if (world == null || world.provider.getDimension() != dimension || !world.isValid(position)) {
            return Optional.empty();
        }
        return RespawnLocation.nearColony(world, player, position);
    }

    NBTTagCompound write() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("Dimension", dimension);
        tag.setInteger("X", position.getX());
        tag.setInteger("Y", position.getY());
        tag.setInteger("Z", position.getZ());
        return tag;
    }

    static WorldColony read(NBTTagCompound tag) {
        if (!tag.hasKey("Dimension", Constants.NBT.TAG_INT) || !tag.hasKey("X", Constants.NBT.TAG_INT)
                || !tag.hasKey("Y", Constants.NBT.TAG_INT) || !tag.hasKey("Z", Constants.NBT.TAG_INT)) {
            return null;
        }
        return new WorldColony(tag.getInteger("Dimension"),
                new BlockPos(tag.getInteger("X"), tag.getInteger("Y"), tag.getInteger("Z")));
    }
}
