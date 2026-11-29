package dev.unwritten;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Dedicated-server integration test for an actual player dimension round trip. */
@GameTestHolder("unwritten")
@PrefixGameTestTemplate(false)
public final class DimensionReturnGameTests {
 @GameTest(template="empty",timeoutTicks=40)
 public static void stalkerIsRegisteredAndTransient(GameTestHelper helper){
  UnwrittenStalker stalker=helper.spawn(StalkerEntityRegistry.STALKER.get(),2.0,2.0,2.0,EntitySpawnReason.EVENT);
  helper.assertTrue(stalker!=null,"Stalker entity type must spawn");
  helper.assertTrue(stalker.getMaxHealth()>=24.0,"Stalker attributes must be registered");
  helper.assertTrue(!stalker.shouldBeSaved(),"Story Stalker must remain transient");
  helper.succeed();
 }

 @GameTest(template="empty",timeoutTicks=200)
 public static void helpEntryAndReturnPreserveOrigin(GameTestHelper helper){
  ServerLevel source=helper.getLevel();
  ServerPlayer player=helper.makeMockServerPlayerInLevel();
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
 }

 private DimensionReturnGameTests(){}
}
