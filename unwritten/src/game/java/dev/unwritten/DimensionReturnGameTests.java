package dev.unwritten;

import java.util.*;
import java.io.IOException;
import java.io.UncheckedIOException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.GameType;
import net.neoforged.testframework.DynamicTest;
import net.neoforged.testframework.annotation.TestHolder;
import net.neoforged.testframework.annotation.ForEachTest;
import net.neoforged.testframework.gametest.EmptyTemplate;
import net.neoforged.testframework.gametest.GameTest;
import net.neoforged.testframework.gametest.ExtendedGameTestHelper;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/** Dedicated-server integration test for an actual player dimension round trip. */
@ForEachTest(groups = "unwritten")
public final class DimensionReturnGameTests {
 @GameTest(timeoutTicks=40)
 @EmptyTemplate("3x3x3")
 @TestHolder(description="stalker Is Registered And Transient")
 static void stalkerIsRegisteredAndTransient(DynamicTest test){
  test.onGameTest(helper -> {
  UnwrittenStalker stalker=helper.spawn(StalkerEntityRegistry.STALKER.get(),2.0,2.0,2.0,EntitySpawnReason.EVENT);
  helper.assertTrue(stalker!=null,"Stalker entity type must spawn");
  helper.assertTrue(stalker.getMaxHealth()>=24.0,"Stalker attributes must be registered");
  helper.assertTrue(!stalker.shouldBeSaved(),"Story Stalker must remain transient");
  helper.succeed();
 
  });
 }

 @GameTest(timeoutTicks=200)
 @EmptyTemplate("3x3x3")
 @TestHolder(description="help Entry And Return Preserve Origin")
 static void helpEntryAndReturnPreserveOrigin(DynamicTest test){
  test.onGameTest(helper -> {
  ServerLevel source=helper.getLevel();
  ServerPlayer player=helper.makeTickingMockServerPlayerInLevel(GameType.SURVIVAL);
  var server=source.getServer();
  var target=server.getLevel(ResourceKey.create(Registries.DIMENSION,Identifier.fromNamespaceAndPath("unwritten","help")));
  helper.assertTrue(target!=null,"Help dimension must be registered");
  target.getChunkSource().getChunk(-1,-1,ChunkStatus.FULL,true);
  target.getChunkSource().getChunk(-1,0,ChunkStatus.FULL,true);
  target.getChunkSource().getChunk(0,-1,ChunkStatus.FULL,true);
  target.getChunkSource().getChunk(0,0,ChunkStatus.FULL,true);

  BlockPos origin=helper.absolutePos(new BlockPos(2,2,2));
  source.getChunkSource().getChunk(origin.getX()>>4,origin.getZ()>>4,ChunkStatus.FULL,true);
  source.setBlock(origin.below(),Blocks.STONE.defaultBlockState(),3);
  source.setBlock(origin,Blocks.AIR.defaultBlockState(),3);
  source.setBlock(origin.above(),Blocks.AIR.defaultBlockState(),3);
  player.setPos(origin.getX()+.5,origin.getY(),origin.getZ()+.5);

  Map<UUID,PlayerStateStore.State> states=new HashMap<>();
  DimensionReturnManager returns=new DimensionReturnManager(
   p->states.computeIfAbsent(p.getUUID(),id->PlayerStateStore.fresh(17L)),
   (id,state)->{});
  var from=source.dimension();
  var to=target.dimension();
  returns.onTravel(new EntityTravelToDimensionEvent(player,to));
  boolean[] completed={false};
  DimensionTravelManager travel=new DimensionTravelManager();
  boolean accepted=travel.enterFromStory(player,"help",success->completed[0]=success);
  helper.assertTrue(accepted&&completed[0],"Safe story travel must complete immediately on preloaded spawn chunks");
  returns.onChangedDimension(new PlayerEvent.PlayerChangedDimensionEvent(player,from,to));
  helper.assertTrue(states.get(player.getUUID()).history().returnAnchor().isPresent(),"First origin must be saved");

  int returned=returns.requestReturn(player,false);
  helper.assertTrue(returned>0,"Return request must complete");
  helper.assertTrue(player.level()==source,"Player must return to the original dimension");
  helper.assertTrue(states.get(player.getUUID()).history().returnAnchor().isEmpty(),"Anchor is consumed only after successful return");
  helper.assertTrue(player.distanceToSqr(origin.getX()+.5,origin.getY(),origin.getZ()+.5)<1.0,"Original position must be restored");
  helper.succeed();
 
  });
 }
 
 @GameTest(timeoutTicks=300)
 @EmptyTemplate("16x4x16")
 @TestHolder(description="multiplayer Return Anchors Remain Independent")
 static void multiplayerReturnAnchorsRemainIndependent(DynamicTest test){
  test.onGameTest(helper -> {
  ServerLevel source=helper.getLevel();
  var server=source.getServer();
  var target=server.getLevel(ResourceKey.create(Registries.DIMENSION,Identifier.fromNamespaceAndPath("unwritten","help")));
  helper.assertTrue(target!=null,"Help dimension must be registered");
  target.getChunkSource().getChunk(-1,-1,ChunkStatus.FULL,true);
  target.getChunkSource().getChunk(-1,0,ChunkStatus.FULL,true);
  target.getChunkSource().getChunk(0,-1,ChunkStatus.FULL,true);
  target.getChunkSource().getChunk(0,0,ChunkStatus.FULL,true);
  prepareSafeLanding(target,8,8);

  ServerPlayer first=helper.makeTickingMockServerPlayerInLevel(GameType.SURVIVAL);
  ServerPlayer second=helper.makeTickingMockServerPlayerInLevel(GameType.SURVIVAL);
  BlockPos firstOrigin=helper.absolutePos(new BlockPos(2,2,2));
  BlockPos secondOrigin=helper.absolutePos(new BlockPos(10,2,2));
  prepareOrigin(source,firstOrigin);
  prepareOrigin(source,secondOrigin);
  first.setPos(firstOrigin.getX()+.5,firstOrigin.getY(),firstOrigin.getZ()+.5);
  second.setPos(secondOrigin.getX()+.5,secondOrigin.getY(),secondOrigin.getZ()+.5);

  Map<UUID,PlayerStateStore.State> states=new HashMap<>();
  DimensionReturnManager returns=new DimensionReturnManager(
   p->states.computeIfAbsent(p.getUUID(),id->PlayerStateStore.fresh(23L)),
   (id,state)->{});
  DimensionTravelManager travel=new DimensionTravelManager();
  var from=source.dimension();
  var to=target.dimension();

  returns.onTravel(new EntityTravelToDimensionEvent(first,to));
  boolean[] firstDone={false};
  helper.assertTrue(travel.enterFromStory(first,"help",success->firstDone[0]=success)&&firstDone[0],"First player must enter Help");
  returns.onChangedDimension(new PlayerEvent.PlayerChangedDimensionEvent(first,from,to));

  returns.onTravel(new EntityTravelToDimensionEvent(second,to));
  boolean[] secondDone={false};
  helper.assertTrue(travel.enterFromStory(second,"help",success->secondDone[0]=success)&&secondDone[0],"Second player must enter Help without colliding with the first");
  returns.onChangedDimension(new PlayerEvent.PlayerChangedDimensionEvent(second,from,to));
  helper.assertTrue(!first.getBoundingBox().intersects(second.getBoundingBox()),"Concurrent arrivals must not overlap player hitboxes");

  var firstAnchor=states.get(first.getUUID()).history().returnAnchor().orElseThrow();
  var secondAnchor=states.get(second.getUUID()).history().returnAnchor().orElseThrow();
  helper.assertTrue(!firstAnchor.equals(secondAnchor),"Players must retain distinct origin anchors");

  helper.assertTrue(returns.requestReturn(second,false)>0,"Second player return must succeed");
  helper.assertTrue(returns.requestReturn(first,false)>0,"First player return must succeed");
  helper.assertTrue(first.level()==source&&second.level()==source,"Both players must return to the source dimension");
  helper.assertTrue(first.distanceToSqr(firstOrigin.getX()+.5,firstOrigin.getY(),firstOrigin.getZ()+.5)<1.0,"First player must recover their own position");
  helper.assertTrue(second.distanceToSqr(secondOrigin.getX()+.5,secondOrigin.getY(),secondOrigin.getZ()+.5)<1.0,"Second player must recover their own position");
  helper.assertTrue(states.get(first.getUUID()).history().returnAnchor().isEmpty()&&states.get(second.getUUID()).history().returnAnchor().isEmpty(),"Both successful returns must consume only their own anchors");
  helper.succeed();
 
  });
 }



 @GameTest(timeoutTicks=300)
 @EmptyTemplate("3x3x3")
 @TestHolder(description="help To Sacrifice Keeps First Origin")
 static void helpToSacrificeKeepsFirstOrigin(DynamicTest test){
  test.onGameTest(helper -> {
  ServerLevel source=helper.getLevel();
  var server=source.getServer();
  var help=server.getLevel(ResourceKey.create(Registries.DIMENSION,Identifier.fromNamespaceAndPath("unwritten","help")));
  var sacrifice=server.getLevel(ResourceKey.create(Registries.DIMENSION,Identifier.fromNamespaceAndPath("unwritten","sacrifice")));
  helper.assertTrue(help!=null&&sacrifice!=null,"Both story dimensions must be registered");
  for(ServerLevel target:List.of(help,sacrifice)){
   for(int x=-1;x<=0;x++)for(int z=-1;z<=0;z++)target.getChunkSource().getChunk(x,z,ChunkStatus.FULL,true);
   prepareSafeLanding(target,8,8);
  }
  ServerPlayer player=helper.makeTickingMockServerPlayerInLevel(GameType.SURVIVAL);
  BlockPos origin=helper.absolutePos(new BlockPos(2,2,2));
  prepareOrigin(source,origin);
  player.setPos(origin.getX()+.5,origin.getY(),origin.getZ()+.5);
  Map<UUID,PlayerStateStore.State> states=new HashMap<>();
  DimensionReturnManager returns=new DimensionReturnManager(p->states.computeIfAbsent(p.getUUID(),id->PlayerStateStore.fresh(53L)),(id,state)->{});
  DimensionTravelManager travel=new DimensionTravelManager();

  var overworld=source.dimension();
  returns.onTravel(new EntityTravelToDimensionEvent(player,help.dimension()));
  boolean[] helpDone={false};
  helper.assertTrue(travel.enterFromStory(player,"help",success->helpDone[0]=success)&&helpDone[0],"Player must enter Help");
  returns.onChangedDimension(new PlayerEvent.PlayerChangedDimensionEvent(player,overworld,help.dimension()));
  var original=states.get(player.getUUID()).history().returnAnchor().orElseThrow();

  returns.onTravel(new EntityTravelToDimensionEvent(player,sacrifice.dimension()));
  boolean[] sacrificeDone={false};
  helper.assertTrue(travel.enterFromStory(player,"sacrifice",success->sacrificeDone[0]=success)&&sacrificeDone[0],"Player must progress from Help to Sacrifice");
  returns.onChangedDimension(new PlayerEvent.PlayerChangedDimensionEvent(player,help.dimension(),sacrifice.dimension()));
  helper.assertTrue(states.get(player.getUUID()).history().returnAnchor().filter(original::equals).isPresent(),"Story progression must not overwrite the first origin");

  helper.assertTrue(returns.requestReturn(player,false)>0,"Player must be able to return from Sacrifice");
  helper.assertTrue(player.level()==source,"Return must restore the original dimension");
  helper.assertTrue(player.distanceToSqr(original.x(),original.y(),original.z())<1.0,"Return must restore the first origin position");
  helper.succeed();
 
  });
 }


 @GameTest(timeoutTicks=200)
 @EmptyTemplate("16x100x16")
 @TestHolder(description="help Shrine Feature Builds Connected Rooms")
 static void helpShrineFeatureBuildsConnectedRooms(DynamicTest test){
  test.onGameTest(helper -> {
  ServerLevel level=helper.getLevel();
  BlockPos origin=prepareFlatFeatureSite(helper,level);
  boolean placed=new StoryShrineFeatures.Help().place(level,level.getChunkSource().getGenerator(),RandomSource.create(71L),origin);
  helper.assertTrue(placed,"Help shrine feature must place on a verified flat site");
  int blocks=countFeatureBlocks(level,origin);
  helper.assertTrue(blocks>=150,"Help shrine must generate its connected multi-room layout");
  helper.succeed();
 
  });
 }

 @GameTest(timeoutTicks=200)
 @EmptyTemplate("16x100x16")
 @TestHolder(description="sacrifice Shrine Feature Builds Ritual Court")
 static void sacrificeShrineFeatureBuildsRitualCourt(DynamicTest test){
  test.onGameTest(helper -> {
  ServerLevel level=helper.getLevel();
  BlockPos origin=prepareFlatFeatureSite(helper,level);
  boolean placed=new StoryShrineFeatures.Sacrifice().place(level,level.getChunkSource().getGenerator(),RandomSource.create(97L),origin);
  helper.assertTrue(placed,"Sacrifice shrine feature must place on a verified flat site");
  int blocks=countFeatureBlocks(level,origin);
  helper.assertTrue(blocks>=140,"Sacrifice shrine must generate its ritual court and pylons");
  helper.succeed();
 
  });
 }

 private static BlockPos prepareFlatFeatureSite(GameTestHelper helper,ServerLevel level){
  BlockPos origin=helper.absolutePos(new BlockPos(8,80,8));
  int chunkX=origin.getX()>>4,chunkZ=origin.getZ()>>4;
  level.getChunkSource().getChunk(chunkX,chunkZ,ChunkStatus.FULL,true);
  for(int x=(chunkX<<4)+1;x<=(chunkX<<4)+14;x++)for(int z=(chunkZ<<4)+1;z<=(chunkZ<<4)+14;z++){
   level.setBlock(new BlockPos(x,79,z),Blocks.STONE.defaultBlockState(),3);
   for(int y=80;y<=85;y++)level.setBlock(new BlockPos(x,y,z),Blocks.AIR.defaultBlockState(),3);
  }
  return origin;
 }

 private static int countFeatureBlocks(ServerLevel level,BlockPos origin){
  int chunkX=origin.getX()>>4,chunkZ=origin.getZ()>>4,count=0;
  for(int x=(chunkX<<4)+2;x<=(chunkX<<4)+10;x++)for(int z=(chunkZ<<4)+2;z<=(chunkZ<<4)+10;z++)for(int y=80;y<=84;y++)
   if(!level.getBlockState(new BlockPos(x,y,z)).isAir())count++;
  return count;
 }

 @GameTest(timeoutTicks=200)
 @EmptyTemplate("3x3x3")
 @TestHolder(description="respawn Inside Help Recovers Saved Origin")
 static void respawnInsideHelpRecoversSavedOrigin(DynamicTest test){
  test.onGameTest(helper -> {
  assertAutomaticRecovery(helper,false);
 
  });
 }

 @GameTest(timeoutTicks=200)
 @EmptyTemplate("3x3x3")
 @TestHolder(description="reconnect Inside Help Recovers Saved Origin")
 static void reconnectInsideHelpRecoversSavedOrigin(DynamicTest test){
  test.onGameTest(helper -> {
  assertAutomaticRecovery(helper,true);
 
  });
 }

 private static void assertAutomaticRecovery(ExtendedGameTestHelper helper,boolean login){
  ServerLevel source=helper.getLevel();
  var server=source.getServer();
  var target=server.getLevel(ResourceKey.create(Registries.DIMENSION,Identifier.fromNamespaceAndPath("unwritten","help")));
  helper.assertTrue(target!=null,"Help dimension must be registered");
  target.getChunkSource().getChunk(-1,-1,ChunkStatus.FULL,true);
  target.getChunkSource().getChunk(-1,0,ChunkStatus.FULL,true);
  target.getChunkSource().getChunk(0,-1,ChunkStatus.FULL,true);
  target.getChunkSource().getChunk(0,0,ChunkStatus.FULL,true);
  prepareSafeLanding(target,8,8);
  ServerPlayer player=helper.makeTickingMockServerPlayerInLevel(GameType.SURVIVAL);
  BlockPos origin=helper.absolutePos(new BlockPos(2,2,2));
  prepareOrigin(source,origin);
  var state=PlayerStateStore.fresh(41L);
  var anchor=new PlayerHistory.ReturnAnchor(source.dimension().identifier().toString(),origin.getX()+.5,origin.getY(),origin.getZ()+.5,37.0f,-12.0f);
  helper.assertTrue(state.history().rememberReturnAnchor(anchor),"Test must seed the saved return anchor");
  var stateDirectory=source.getServer().getWorldPath(LevelResource.ROOT).resolve("unwritten-gametest");
  try{PlayerStateStore.save(stateDirectory,player.getUUID(),state);}
  catch(IOException error){throw new AssertionError("Could not seed persisted return anchor",error);}
  Map<UUID,PlayerStateStore.State> loaded=new HashMap<>();
  DimensionReturnManager returns=new DimensionReturnManager(
   p->loaded.computeIfAbsent(p.getUUID(),id->{try{return PlayerStateStore.load(stateDirectory,id,41L);}catch(IOException error){throw new UncheckedIOException(error);}}),
   (id,value)->{try{PlayerStateStore.save(stateDirectory,id,value);}catch(IOException error){throw new UncheckedIOException(error);}});
  boolean moved=player.teleportTo(target,8.5,65.0,8.5,Set.of(),0.0f,0.0f,true);
  helper.assertTrue(moved&&player.level()==target,"Player must begin in the story dimension");
  if(login)returns.onLogin(new PlayerEvent.PlayerLoggedInEvent(player));
  else returns.onRespawn(new PlayerEvent.PlayerRespawnEvent(player,false));
  helper.assertTrue(player.level()==source,"Automatic recovery must return the player to the saved dimension");
  helper.assertTrue(loaded.get(player.getUUID()).history().returnAnchor().isEmpty(),"Successful automatic recovery must consume the persisted anchor");
  helper.assertTrue(player.distanceToSqr(anchor.x(),anchor.y(),anchor.z())<1.0,"Recovery must restore the saved position");
  helper.assertTrue(Math.abs(player.getYRot()-anchor.yaw())<0.01f&&Math.abs(player.getXRot()-anchor.pitch())<0.01f,"Recovery must restore saved orientation");
  helper.succeed();
 }

 private static void prepareSafeLanding(ServerLevel level,int x,int z){
  BlockPos surface=level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,BlockPos.containing(x,level.getMinY(),z));
  int y=surface.getY();
  for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++){
   BlockPos floor=new BlockPos(x+dx,y-1,z+dz);
   level.setBlock(floor,Blocks.STONE.defaultBlockState(),3);
   level.setBlock(floor.above(),Blocks.AIR.defaultBlockState(),3);
   level.setBlock(floor.above(2),Blocks.AIR.defaultBlockState(),3);
  }
 }

 private static void prepareOrigin(ServerLevel level,BlockPos origin){
  level.getChunkSource().getChunk(origin.getX()>>4,origin.getZ()>>4,ChunkStatus.FULL,true);
  level.setBlock(origin.below(),Blocks.STONE.defaultBlockState(),3);
  level.setBlock(origin,Blocks.AIR.defaultBlockState(),3);
  level.setBlock(origin.above(),Blocks.AIR.defaultBlockState(),3);
 }

 private DimensionReturnGameTests(){}
}
