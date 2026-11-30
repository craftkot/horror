package dev.unwritten;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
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
            helper.assertTrue(StorySounds.REVEAL.get()!=null, "Original Stalker sound must be registered");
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
            BlockPos site = featureSite(origin);
            helper.assertTrue(ShrineTrials.intact(level,site.above(),ShrineTrialPolicy.Kind.HELP), "Generated Help shrine must support the trial");
            assertBlock(level, site, 0, 1, 0, Blocks.CHISELED_DEEPSLATE, "Help shrine central marker");
            assertBlock(level, site, 0, 2, 0, Blocks.SOUL_LANTERN, "Help shrine central light");
            assertBlock(level, site, -1, 1, -1, Blocks.COBBLED_DEEPSLATE, "Help shrine west divider");
            assertBlock(level, site, 1, 1, 1, Blocks.COBBLED_DEEPSLATE, "Help shrine east divider");
            assertAir(level, site, 1, 1, 0, "Help shrine connecting doorway");
            assertAir(level, site, -1, 1, 0, "Help shrine second connecting doorway");
            assertBlock(level, site, -4, 0, 0, Blocks.COBBLED_DEEPSLATE, "Help shrine outer foundation");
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
            BlockPos site = featureSite(origin);
            helper.assertTrue(ShrineTrials.intact(level,site.above(),ShrineTrialPolicy.Kind.SACRIFICE), "Generated Sacrifice shrine must support the trial");
            assertBlock(level, site, 0, 1, 0, Blocks.CRYING_OBSIDIAN, "Sacrifice altar core");
            assertBlock(level, site, 0, 2, 0, Blocks.SOUL_LANTERN, "Sacrifice altar flame");
            assertBlock(level, site, 1, 0, 1, Blocks.MAGMA_BLOCK, "Sacrifice inner ritual ring");
            assertBlock(level, site, -4, 0, -4, Blocks.BLACKSTONE, "Sacrifice outer foundation");
            assertBlock(level, site, 4, 2, 4, Blocks.BASALT, "Sacrifice corner pylon");
            assertBlock(level, site, -1, 1, 3, Blocks.POLISHED_BASALT, "Sacrifice side altar");
            helper.succeed();
        });
    }

    @GameTest(timeoutTicks = 200)
    @EmptyTemplate("16x100x16")
    @TestHolder(value = "shrine_refuses_to_replace_obstructed_terrain", description = "Shrine refuses to replace obstructed terrain", enabledByDefault = true)
    static void shrineRefusesToReplaceObstructedTerrain(DynamicTest test) {
        test.onGameTest(helper -> {
            ServerLevel level = helper.getLevel();
            BlockPos origin = prepareFlatFeatureSite(helper, level);
            int chunkX = origin.getX() >> 4;
            int chunkZ = origin.getZ() >> 4;
            // Obstruct every possible 9x9 candidate footprint with source water.
            // A feature must fail closed instead of clearing or replacing the water.
            for (int x = (chunkX << 4) + 2; x <= (chunkX << 4) + 14; x++) {
                for (int z = (chunkZ << 4) + 2; z <= (chunkZ << 4) + 14; z++) {
                    level.setBlock(new BlockPos(x, origin.getY(), z), Blocks.WATER.defaultBlockState(), 3);
                }
            }
            boolean placed = new StoryShrineFeatures.Help().place(
                    level, level.getChunkSource().getGenerator(), RandomSource.create(113L), origin);
            helper.assertTrue(!placed, "Shrine must refuse an obstructed footprint");
            for (int x = (chunkX << 4) + 2; x <= (chunkX << 4) + 14; x++) {
                for (int z = (chunkZ << 4) + 2; z <= (chunkZ << 4) + 14; z++) {
                    helper.assertTrue(level.getBlockState(new BlockPos(x, origin.getY(), z)).is(Blocks.WATER),
                            "Shrine placement must preserve pre-existing water at " + x + "," + z);
                }
            }
            helper.succeed();
        });
    }

    @GameTest(timeoutTicks = 200)
    @EmptyTemplate("16x100x16")
    @TestHolder(value = "story_landing_rejects_hazards", description = "Story landing rejects dangerous blocks and blocked headroom", enabledByDefault = true)
    static void storyLandingRejectsHazards(DynamicTest test) {
        test.onGameTest(helper -> {
            ServerLevel level = helper.getLevel();
            BlockPos origin = prepareFlatFeatureSite(helper, level);
            BlockPos feet = featureSite(origin);
            double x = feet.getX() + .5, y = feet.getY(), z = feet.getZ() + .5;
            var box = new net.minecraft.world.phys.AABB(x-.3,y,z-.3,x+.3,y+1.8,z+.3);
            helper.assertTrue(StoryLandingSafety.safe(level,x,y,z,box), "Clear stone landing must be safe");
            level.setBlock(feet.below(), Blocks.MAGMA_BLOCK.defaultBlockState(), 3);
            helper.assertTrue(!StoryLandingSafety.safe(level,x,y,z,box), "Magma floor must be rejected");
            level.setBlock(feet.below(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(feet, Blocks.WATER.defaultBlockState(), 3);
            helper.assertTrue(!StoryLandingSafety.safe(level,x,y,z,box), "Water must be rejected");
            level.setBlock(feet, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(feet.above(), Blocks.STONE.defaultBlockState(), 3);
            helper.assertTrue(!StoryLandingSafety.safe(level,x,y,z,box), "Blocked headroom must be rejected");
            level.setBlock(feet.above(), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(feet.below(), Blocks.AIR.defaultBlockState(), 3);
            helper.assertTrue(!StoryLandingSafety.safe(level,x,y,z,box), "Missing support must be rejected");
            level.setBlock(feet.below(), Blocks.STONE.defaultBlockState(), 3);
            helper.assertTrue(StoryLandingSafety.safe(level,x,y,z,box), "Restored landing must be safe");
            helper.succeed();
        });
    }

    @GameTest(timeoutTicks = 200)
    @EmptyTemplate("16x100x16")
    @TestHolder(value = "return_manager_restores_mock_player", description = "Return manager rejects obstruction and restores the server-side player", enabledByDefault = true)
    static void returnManagerRestoresMockPlayer(DynamicTest test) {
        test.onGameTest(helper -> {
            ServerLevel level = helper.getLevel();
            BlockPos origin = featureSite(prepareFlatFeatureSite(helper, level));
            var player = helper.makeTickingMockServerPlayerInLevel(net.minecraft.world.level.GameType.SURVIVAL);
            player.setPos(origin.getX()+6.5, origin.getY(), origin.getZ()+6.5);
            var state = PlayerStateStore.fresh(97L);
            var anchor = new PlayerHistory.ReturnAnchor(level.dimension().identifier().toString(),
                    origin.getX()+.5, origin.getY(), origin.getZ()+.5, 37f, -12f);
            helper.assertTrue(state.history().rememberReturnAnchor(anchor), "Test seeds a return anchor");
            var manager = new DimensionReturnManager(p -> state, (id, value) -> {}, new StoryChunkTickets());
            // Block every candidate in the return search without changing the saved anchor.
            for (int dx=-4; dx<=4; dx++) for (int dz=-4; dz<=4; dz++) for (int dy=0; dy<=3; dy++)
                level.setBlock(origin.offset(dx,dy,dz), Blocks.STONE.defaultBlockState(), 3);
            try {
                helper.assertTrue(manager.requestReturn(player,false)==0, "Entire obstructed landing must be rejected");
                helper.assertTrue(state.history().returnAnchor().filter(anchor::equals).isPresent(),
                        "Rejected return must preserve the exact anchor");
                helper.assertTrue(player.distanceToSqr(origin.getX()+6.5,origin.getY(),origin.getZ()+6.5)<.01,
                        "Rejected return must not move the player");
                for (int dx=-4; dx<=4; dx++) for (int dz=-4; dz<=4; dz++) for (int dy=0; dy<=3; dy++)
                    level.setBlock(origin.offset(dx,dy,dz), Blocks.AIR.defaultBlockState(), 3);
                helper.assertTrue(manager.requestReturn(player,false)>0, "Unobstructed return must succeed");
                helper.assertTrue(player.level()==level && player.distanceToSqr(anchor.x(),anchor.y(),anchor.z())<.01,
                        "Server player must return to the exact saved position");
                helper.assertTrue(Math.abs(player.getYRot()-anchor.yaw())<.01f
                        && Math.abs(player.getXRot()-anchor.pitch())<.01f, "Saved rotation must be restored");
                helper.assertTrue(state.history().returnAnchor().isEmpty(), "Successful return consumes only its anchor");
            } finally {
                manager.clear();
            }
            helper.succeed();
        });
    }

    @GameTest(timeoutTicks = 200)
    @EmptyTemplate("16x100x16")
    @TestHolder(value = "help_memorial_builds_landmark", description = "Help memorial builds a distinct landmark", enabledByDefault = true)
    static void helpMemorialBuildsLandmark(DynamicTest test) {
        test.onGameTest(helper -> {
            ServerLevel level=helper.getLevel();
            BlockPos origin=prepareFlatFeatureSite(helper,level),site=featureSite(origin);
            helper.assertTrue(new StoryShrineFeatures.HelpMemorial().place(level,level.getChunkSource().getGenerator(),RandomSource.create(71L),origin),"Memorial places");
            assertBlock(level,site,0,1,0,Blocks.CHISELED_STONE_BRICKS,"Memorial marker");
            assertBlock(level,site,0,2,0,Blocks.SOUL_LANTERN,"Memorial lantern");
            helper.assertTrue(countFeatureBlocks(level,origin)>=35,"Distinct memorial geometry");
            helper.assertTrue(LandmarkLore.recognizes(level,site.above(),PlayerHistory.Landmark.MEMORIAL),"Memorial lore marker recognized");
            helper.assertTrue(!ShrineTrials.intact(level,site.above(),ShrineTrialPolicy.Kind.HELP),"Memorial is not a shrine");
            helper.succeed();
        });
    }

    @GameTest(timeoutTicks = 200)
    @EmptyTemplate("16x100x16")
    @TestHolder(value = "sacrifice_gate_builds_landmark", description = "Sacrifice gate builds an open ruined arch", enabledByDefault = true)
    static void sacrificeGateBuildsLandmark(DynamicTest test) {
        test.onGameTest(helper -> {
            ServerLevel level=helper.getLevel();
            BlockPos origin=prepareFlatFeatureSite(helper,level),site=featureSite(origin);
            helper.assertTrue(new StoryShrineFeatures.SacrificeGate().place(level,level.getChunkSource().getGenerator(),RandomSource.create(97L),origin),"Gate places");
            assertBlock(level,site,0,4,0,Blocks.CRYING_OBSIDIAN,"Gate lintel");
            assertAir(level,site,0,1,0,"Gate passage");
            assertAir(level,site,0,2,0,"Gate headroom");
            helper.assertTrue(countFeatureBlocks(level,origin)>=35,"Distinct gate geometry");
            helper.assertTrue(LandmarkLore.recognizes(level,site.offset(2,1,0),PlayerHistory.Landmark.GATE)||LandmarkLore.recognizes(level,site.offset(0,1,2),PlayerHistory.Landmark.GATE),"Gate lore marker recognized");
            helper.succeed();
        });
    }

    @GameTest(timeoutTicks = 200)
    @EmptyTemplate("16x100x16")
    @TestHolder(value = "shrine_adapts_to_shallow_terraces", description = "Shrine foundations preserve and bridge shallow natural terrain", enabledByDefault = true)
    static void shrineAdaptsToShallowTerraces(DynamicTest test) {
        test.onGameTest(helper -> {
            ServerLevel level=helper.getLevel();
            BlockPos origin=prepareFlatFeatureSite(helper,level),site=featureSite(origin);
            // A two-block step across half the footprint. Existing lower stone must survive.
            for(int dx=-4;dx<=-1;dx++)for(int dz=-4;dz<=4;dz++){
                level.setBlock(site.offset(dx,-3,dz),Blocks.STONE.defaultBlockState(),3);
                level.setBlock(site.offset(dx,-2,dz),Blocks.AIR.defaultBlockState(),3);
                level.setBlock(site.offset(dx,-1,dz),Blocks.AIR.defaultBlockState(),3);
            }
            helper.assertTrue(new StoryShrineFeatures.Help().place(level,level.getChunkSource().getGenerator(),RandomSource.create(71L),origin),"Shrine must adapt to a shallow terrace");
            helper.assertTrue(ShrineTrials.intact(level,site.above(),ShrineTrialPolicy.Kind.HELP),"Terraced shrine remains usable");
            for(int dx=-4;dx<=-1;dx++)for(int dz=-4;dz<=4;dz++){
                assertBlock(level,site,dx,-3,dz,Blocks.STONE,"Original terrace");
                assertBlock(level,site,dx,-2,dz,Blocks.COBBLED_DEEPSLATE,"Lower support");
                assertBlock(level,site,dx,-1,dz,Blocks.COBBLED_DEEPSLATE,"Upper support");
            }
            helper.succeed();
        });
    }

    private static BlockPos prepareFlatFeatureSite(GameTestHelper helper, ServerLevel level) {
        BlockPos origin = helper.absolutePos(new BlockPos(8, 80, 8));
        int chunkX = origin.getX() >> 4;
        int chunkZ = origin.getZ() >> 4;
        level.getChunkSource().getChunk(chunkX, chunkZ, ChunkStatus.FULL, true);

        // The isolated GameTest world has a roof and may contain generated terrain.
        // Build our fixture above existing blocks rather than erasing the roof or
        // relying on a fixed world Y. Use the same height API as the production feature.
        int floorY = origin.getY() - 1;
        for (int x = (chunkX << 4) + 1; x <= (chunkX << 4) + 14; x++) {
            for (int z = (chunkZ << 4) + 1; z <= (chunkZ << 4) + 14; z++) {
                int surface = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        new BlockPos(x, level.getMinY(), z)).getY();
                floorY = Math.max(floorY, surface);
                // The heightmap ignores leaves and other non-motion-blocking blocks.
                for (int y = surface; !level.isOutsideBuildHeight(y); y++) {
                    if (!level.getBlockState(new BlockPos(x, y, z)).isAir()) {
                        floorY = Math.max(floorY, y + 1);
                    }
                }
            }
        }
        if (level.isOutsideBuildHeight(floorY + 5)) {
            throw new IllegalStateException("No vertical space for isolated shrine fixture");
        }
        origin = new BlockPos(origin.getX(), floorY + 1, origin.getZ());
        for (int x = (chunkX << 4) + 1; x <= (chunkX << 4) + 14; x++) {
            for (int z = (chunkZ << 4) + 1; z <= (chunkZ << 4) + 14; z++) {
                BlockPos floor = new BlockPos(x, floorY, z);
                if (!level.getBlockState(floor).isAir() ||
                        !level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3)) {
                    throw new IllegalStateException("Could not place isolated test floor at " + floor);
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

    private static BlockPos featureSite(BlockPos origin) {
        return new BlockPos((origin.getX() >> 4) * 16 + 6, origin.getY(), (origin.getZ() >> 4) * 16 + 6);
    }

    private static void assertBlock(ServerLevel level, BlockPos site, int dx, int dy, int dz,
                                    net.minecraft.world.level.block.Block expected, String description) {
        BlockPos pos = site.offset(dx, dy, dz);
        if (!level.getBlockState(pos).is(expected)) {
            throw new AssertionError(description + " missing at " + pos + "; found " + level.getBlockState(pos));
        }
    }

    private static void assertAir(ServerLevel level, BlockPos site, int dx, int dy, int dz, String description) {
        BlockPos pos = site.offset(dx, dy, dz);
        if (!level.getBlockState(pos).isAir()) {
            throw new AssertionError(description + " must remain open at " + pos + "; found " + level.getBlockState(pos));
        }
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
