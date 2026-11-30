package dev.unwritten;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.testframework.DynamicTest;
import net.neoforged.testframework.annotation.TestHolder;
import net.neoforged.testframework.annotation.ForEachTest;
import net.neoforged.testframework.gametest.EmptyTemplate;
import net.neoforged.testframework.gametest.GameTest;

/** GameTests for registered story entities and procedural shrine placement. */
@ForEachTest(groups = "unwritten")
public final class DimensionReturnGameTests {
    @GameTest(timeoutTicks = 40)
    @EmptyTemplate("3x3x3")
    @TestHolder(value = "stalker_is_registered_and_transient", description = "Stalker is registered and transient", enabledByDefault = true)
    static void stalkerIsRegisteredAndTransient(DynamicTest test) {
        test.onGameTest(helper -> {
            UnwrittenStalker stalker = helper.spawn(StalkerEntityRegistry.STALKER.get(), 2.0, 2.0, 2.0, EntitySpawnReason.EVENT);
            helper.assertTrue(stalker != null, "Stalker entity type must spawn");
            helper.assertTrue(stalker.getMaxHealth() >= 24.0, "Stalker attributes must be registered");
            helper.assertTrue(!stalker.shouldBeSaved(), "Story Stalker must remain transient");
            helper.succeed();
        });
    }

    @GameTest(timeoutTicks = 200)
    @EmptyTemplate("16x100x16")
    @TestHolder(value = "help_shrine_builds_connected_rooms", description = "Help shrine builds connected rooms", enabledByDefault = true)
    static void helpShrineFeatureBuildsConnectedRooms(DynamicTest test) {
        test.onGameTest(helper -> {
            ServerLevel level = helper.getLevel();
            BlockPos origin = prepareFlatFeatureSite(helper, level);
            boolean placed = new StoryShrineFeatures.Help().place(level, level.getChunkSource().getGenerator(), RandomSource.create(71L), origin);
            helper.assertTrue(placed, "Help shrine feature must place on a verified flat site");
            int blocks = countFeatureBlocks(level, origin);
            helper.assertTrue(blocks >= 150, "Help shrine must generate its connected multi-room layout");
            helper.succeed();
        });
    }

    @GameTest(timeoutTicks = 200)
    @EmptyTemplate("16x100x16")
    @TestHolder(value = "sacrifice_shrine_builds_ritual_court", description = "Sacrifice shrine builds ritual court", enabledByDefault = true)
    static void sacrificeShrineFeatureBuildsRitualCourt(DynamicTest test) {
        test.onGameTest(helper -> {
            ServerLevel level = helper.getLevel();
            BlockPos origin = prepareFlatFeatureSite(helper, level);
            boolean placed = new StoryShrineFeatures.Sacrifice().place(level, level.getChunkSource().getGenerator(), RandomSource.create(97L), origin);
            helper.assertTrue(placed, "Sacrifice shrine feature must place on a verified flat site");
            int blocks = countFeatureBlocks(level, origin);
            helper.assertTrue(blocks >= 140, "Sacrifice shrine must generate its ritual court and pylons");
            helper.succeed();
        });
    }

    private static BlockPos prepareFlatFeatureSite(GameTestHelper helper, ServerLevel level) {
        BlockPos origin = helper.absolutePos(new BlockPos(8, 80, 8));
        int chunkX = origin.getX() >> 4;
        int chunkZ = origin.getZ() >> 4;
        level.getChunkSource().getChunk(chunkX, chunkZ, ChunkStatus.FULL, true);

        int floorY = origin.getY() - 1;
        // The GameTest world may already contain generated terrain above the template.
        // Clear the entire build-height column so the heightmap sees our test platform,
        // rather than an unrelated mountain at y=106 (the previous flaky failure).
        for (int x = (chunkX << 4) + 1; x <= (chunkX << 4) + 14; x++) {
            for (int z = (chunkZ << 4) + 1; z <= (chunkZ << 4) + 14; z++) {
                level.setBlock(new BlockPos(x, floorY, z), Blocks.STONE.defaultBlockState(), 3);
                for (int y = origin.getY(); y < level.getMaxBuildHeight(); y++) {
                    level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }

        for (int x = (chunkX << 4) + 2; x <= (chunkX << 4) + 14; x++) {
            for (int z = (chunkZ << 4) + 2; z <= (chunkZ << 4) + 14; z++) {
                int surface = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, new BlockPos(x, level.getMinY(), z)).getY();
                if (surface != origin.getY()) {
                    throw new IllegalStateException("Test floor height mismatch at " + x + "," + z + ": expected " + origin.getY() + " got " + surface);
                }
                if (!level.getBlockState(new BlockPos(x, floorY, z)).isSolidRender()) {
                    throw new IllegalStateException("Test floor is not solid at " + x + "," + z);
                }
                if (!level.getBlockState(new BlockPos(x, origin.getY(), z)).isAir()) {
                    throw new IllegalStateException("Test clearance is blocked at " + x + "," + z);
                }
            }
        }
        return origin;
    }

    private static int countFeatureBlocks(ServerLevel level, BlockPos origin) {
        int chunkX = origin.getX() >> 4;
        int chunkZ = origin.getZ() >> 4;
        int count = 0;
        for (int x = (chunkX << 4) + 2; x <= (chunkX << 4) + 10; x++) {
            for (int z = (chunkZ << 4) + 2; z <= (chunkZ << 4) + 10; z++) {
                for (int y = origin.getY(); y <= origin.getY() + 4; y++) {
                    if (!level.getBlockState(new BlockPos(x, y, z)).isAir()) count++;
                }
            }
        }
        return count;
    }

    private DimensionReturnGameTests() {}
}
