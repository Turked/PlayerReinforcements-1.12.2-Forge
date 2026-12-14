package com.playerreinforcements.server;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.pathfinding.PathNodeType;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldServer;
import net.minecraft.world.border.WorldBorder;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import java.util.Optional;

public final class RespawnLocation {
    private static final int SEARCH_RADIUS = 4;
    private static final int[] HEIGHT_OFFSETS = {0, 1, -1, 2, -2};

    private RespawnLocation() { }

    /** Prefer supported ground nearby; retain the vanilla anchor if it is in water or in midair. */
    public static Optional<Vec3d> near(EntityPlayerMP player, EntityPlayerMP anchor) {
        WorldServer world = anchor.getServerWorld();
        BlockPos origin = new BlockPos(anchor.posX, anchor.posY, anchor.posZ);
        Optional<Vec3d> supported = findSupported(world, player, origin, false);
        if (supported.isPresent()) return supported;
        if (clear(world, player, anchor.posX, anchor.posY, anchor.posZ)) {
            return Optional.of(new Vec3d(anchor.posX, anchor.posY, anchor.posZ));
        }
        return Optional.empty();
    }

    static Optional<Vec3d> nearColony(WorldServer world, EntityPlayerMP player, BlockPos origin) {
        // Load only saved chunks around the anchor. Crossing a chunk boundary must not generate terrain.
        int minX = (origin.getX() - SEARCH_RADIUS) >> 4;
        int maxX = (origin.getX() + SEARCH_RADIUS) >> 4;
        int minZ = (origin.getZ() - SEARCH_RADIUS) >> 4;
        int maxZ = (origin.getZ() + SEARCH_RADIUS) >> 4;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                world.getChunkProvider().loadChunk(x, z);
            }
        }
        return findSupported(world, player, origin, true);
    }

    private static Optional<Vec3d> findSupported(WorldServer world, EntityPlayerMP player, BlockPos origin,
                                                 boolean colony) {
        for (int radius = 0; radius <= SEARCH_RADIUS; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    for (int dy : HEIGHT_OFFSETS) {
                        BlockPos feet = origin.add(dx, dy, dz);
                        BlockPos floor = feet.down();
                        if (colony && !world.isBlockLoaded(floor)) continue;
                        if (world.getBlockState(floor).isSideSolid(world, floor, EnumFacing.UP)
                                && (!colony || safeColonySpace(world, player, feet))
                                && clear(world, player, feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5)) {
                            return Optional.of(new Vec3d(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5));
                        }
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static boolean safeColonySpace(WorldServer world, EntityPlayerMP player, BlockPos feet) {
        AxisAlignedBB box = standingBox(player.width, player.height, feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5);
        WorldBorder border = world.getWorldBorder();
        if (box.minX < border.minX() || box.maxX > border.maxX() || box.minZ < border.minZ() || box.maxZ > border.maxZ()) {
            return false;
        }
        BlockPos min = new BlockPos(box.minX, box.minY, box.minZ);
        BlockPos max = new BlockPos(box.maxX, box.maxY, box.maxZ);
        if (!world.isAreaLoaded(min.down(), max)) return false;
        for (BlockPos pos : BlockPos.getAllInBox(min.down(), new BlockPos(max.getX(), min.getY() - 1, max.getZ()))) {
            IBlockState state = world.getBlockState(pos);
            PathNodeType hazard = state.getBlock().getAiPathNodeType(state, world, pos);
            if (state.getBlock() == Blocks.MAGMA || state.getBlock() == Blocks.CACTUS
                    || hazard == PathNodeType.DAMAGE_FIRE || hazard == PathNodeType.DAMAGE_CACTUS
                    || hazard == PathNodeType.DAMAGE_OTHER) {
                return false;
            }
        }
        for (BlockPos pos : BlockPos.getAllInBox(min, max)) {
            if (!world.isAirBlock(pos)) return false;
        }
        return true;
    }

    private static boolean clear(WorldServer world, EntityPlayerMP player, double x, double y, double z) {
        BlockPos feet = new BlockPos(x, y, z);
        AxisAlignedBB box = standingBox(player.width, player.height, x, y, z);
        if (y < 1 || box.maxY >= world.getHeight() || !world.getWorldBorder().contains(feet)) return false;
        if (!world.getCollisionBoxes(player, box).isEmpty()) return false;
        for (BlockPos block : BlockPos.getAllInBox(new BlockPos(box.minX, box.minY, box.minZ),
                new BlockPos(box.maxX, box.maxY, box.maxZ))) {
            Material material = world.getBlockState(block).getMaterial();
            if (material == Material.LAVA || material == Material.FIRE) return false;
        }
        return true;
    }

    static AxisAlignedBB standingBox(float width, float height, double x, double y, double z) {
        // The dead entity can still be crouching or gliding; the clone respawns standing.
        double halfWidth = Math.max(0.6F, width) / 2.0;
        double standingHeight = Math.max(1.8F, height);
        return new AxisAlignedBB(x - halfWidth, y, z - halfWidth, x + halfWidth, y + standingHeight, z + halfWidth);
    }
}
