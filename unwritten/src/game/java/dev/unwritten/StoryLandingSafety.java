package dev.unwritten;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** Shared conservative landing validation for story entry, return and startup checks. */
final class StoryLandingSafety {
    static boolean safe(ServerLevel level, double x, double y, double z, AABB box) {
        BlockPos feet = BlockPos.containing(x, y, z);
        BlockPos floor = feet.below();
        if (level.isOutsideBuildHeight(floor) ||
                !level.getChunkSource().hasChunk(floor.getX() >> 4, floor.getZ() >> 4)) return false;
        BlockState ground = level.getBlockState(floor);
        if (!ground.isFaceSturdy(level, floor, Direction.UP) || dangerous(ground)
                || !level.getFluidState(floor).isEmpty()) return false;
        // Inspect every block touched by the body, including across chunk boundaries.
        int minX = (int)Math.floor(box.minX), maxX = (int)Math.floor(Math.nextDown(box.maxX));
        int minY = (int)Math.floor(box.minY), maxY = (int)Math.floor(Math.nextDown(box.maxY));
        int minZ = (int)Math.floor(box.minZ), maxZ = (int)Math.floor(Math.nextDown(box.maxZ));
        for (int bx = minX; bx <= maxX; bx++) {
            for (int bz = minZ; bz <= maxZ; bz++) {
                if (!level.getChunkSource().hasChunk(bx >> 4, bz >> 4)) return false;
                for (int by = minY; by <= maxY; by++) {
                    BlockPos p = new BlockPos(bx, by, bz);
                    if (level.isOutsideBuildHeight(p) || !level.getWorldBorder().isWithinBounds(p)
                            || !level.getFluidState(p).isEmpty() || dangerous(level.getBlockState(p))) return false;
                }
            }
        }
        // Reject nonempty feet/head shapes conservatively, even for narrow entities.
        BlockPos head = feet.above();
        if (level.isOutsideBuildHeight(head) || !level.getWorldBorder().isWithinBounds(head)
                || !level.getFluidState(head).isEmpty() || dangerous(level.getBlockState(head))
                || !level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                || !level.getBlockState(head).getCollisionShape(level, head).isEmpty()) return false;
        return level.noCollision(box);
    }

    private static boolean dangerous(BlockState state) {
        return state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CACTUS)
                || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)
                || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)
                || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(Blocks.WITHER_ROSE) || state.is(Blocks.POINTED_DRIPSTONE)
                || state.is(Blocks.NETHER_PORTAL) || state.is(Blocks.END_PORTAL)
                || state.is(Blocks.END_GATEWAY);
    }

    private StoryLandingSafety() {}
}
