package dev.unwritten;
import java.util.*;
import java.util.function.Consumer;
import com.mojang.brigadier.Command;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
/** Safe asynchronous entry into the mod's data-pack registered story dimensions. */
final class DimensionTravelManager {
 private static final int CHUNK_WAIT_TICKS=100, SEARCH_RADIUS=8;
 private static final int[] HEIGHT_OFFSETS={0,1,-1,2,-2};
 private static final ChunkPos SPAWN_CHUNK=new ChunkPos(0,0);
 private record FollowOffer(UUID leader,ServerLevel source,ServerLevel target,Vec3 departure,long expires){}
 private record Pending(ServerPlayer player,ServerLevel source,ServerLevel target,ChunkPos chunk,String dimension,int age,boolean sendMessage,Consumer<Boolean> onComplete,boolean invite,FollowOffer follow){}
 private final Map<UUID,FollowOffer> offers=new HashMap<>();
 private long clock;
 private record Search(Vec3 position,boolean anyLoaded){}
 private enum Attempt { SUCCESS, WAITING, UNSAFE, FAILED }
 private final Map<UUID,Pending> pending=new HashMap<>();
 private final DimensionReturnManager returns;
 private final StoryChunkTickets tickets;
 DimensionTravelManager(DimensionReturnManager returns,StoryChunkTickets tickets){
  this.returns=Objects.requireNonNull(returns);this.tickets=Objects.requireNonNull(tickets);
 }
 void onServerStarted(ServerStartedEvent event){
  var server=event.getServer();
  // Mojang's isolated GameTestServer deliberately creates only its test Overworld;
  // the normal dedicated-server job validates the mod's data-pack dimensions.
  if(server instanceof GameTestServer){
   LogUtils.getLogger().info("Skipping story-dimension bootstrap in isolated GameTestServer; dedicated-server validation covers it.");
   return;
  }
  for(String destination:List.of("help","sacrifice")){
   String id=DimensionTravelPolicy.dimensionId(destination).orElseThrow();
   ServerLevel level=resolve(server,id);
   if(level==null)throw new IllegalStateException("The Unwritten dimension was not loaded from its data pack: "+id);
   // Pre-generate the bounded arrival area; this also runs the Sacrifice void-start-platform feature.
   for(int chunkX=-1;chunkX<=0;chunkX++)for(int chunkZ=-1;chunkZ<=0;chunkZ++)level.getChunk(chunkX,chunkZ);
   var biomeKey=ResourceKey.create(Registries.BIOME,Identifier.fromNamespaceAndPath("unwritten",destination));
   if(!level.getBiome(new BlockPos(0,64,0)).is(biomeKey))throw new IllegalStateException("Wrong fixed biome in story dimension "+id);
   if(!hasSafeArrival(level)){
    createEmergencyArrivalPlatform(level,destination);
    if(!hasSafeArrival(level))throw new IllegalStateException("No safe arrival surface, even after creating the emergency platform, in story dimension "+id);
    LogUtils.getLogger().warn("Created emergency arrival platform for story dimension {}",id);
   }
   LogUtils.getLogger().info("Generated story dimension and verified safe arrival: {}",id);
  }
  LogUtils.getLogger().info("The Unwritten story dimensions are ready: {}, {}",DimensionTravelPolicy.HELP_ID,DimensionTravelPolicy.SACRIFICE_ID);
 }
 private void createEmergencyArrivalPlatform(ServerLevel level,String destination){
  // The amplified forest and floating-island density functions can produce a seed
  // with no collision-safe natural surface near the origin. Keep the spawn reliable.
  int floorY=level.getMaxY()-8;
  if(level.isOutsideBuildHeight(floorY)||level.isOutsideBuildHeight(floorY+2))return;
  var floor=destination.equals("help")?Blocks.POLISHED_DEEPSLATE.defaultBlockState():Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
  var wall=destination.equals("help")?Blocks.DEEPSLATE_BRICKS.defaultBlockState():Blocks.POLISHED_BASALT.defaultBlockState();
  for(int x=-5;x<=5;x++)for(int z=-5;z<=5;z++){
   level.setBlock(new BlockPos(x,floorY,z),floor,3);
   for(int y=1;y<=2;y++)level.setBlock(new BlockPos(x,floorY+y,z),Blocks.AIR.defaultBlockState(),3);
   if(Math.abs(x)==5||Math.abs(z)==5){
    level.setBlock(new BlockPos(x,floorY+1,z),wall,3);
    level.setBlock(new BlockPos(x,floorY+2,z),wall,3);
   }
  }
  for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)for(int y=1;y<=2;y++)
   level.setBlock(new BlockPos(x,floorY+y,z),Blocks.AIR.defaultBlockState(),3);
 }
 private boolean hasSafeArrival(ServerLevel target){
  for(int radius=0;radius<=SEARCH_RADIUS;radius++){
   for(int dx=-radius;dx<=radius;dx++)for(int dz=-radius;dz<=radius;dz++){
    if(Math.max(Math.abs(dx),Math.abs(dz))!=radius)continue;
    int x=dx,z=dz;if(!target.getChunkSource().hasChunk(x>>4,z>>4))continue;
    BlockPos surface=target.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,BlockPos.containing(x,target.getMinY(),z));
    for(int dy:HEIGHT_OFFSETS){
     int y=surface.getY()+dy;BlockPos feet=BlockPos.containing(x,y,z),head=feet.above(),floor=feet.below();
     if(StoryLandingSafety.safe(target,x+.5,y,z+.5,new AABB(x+.2,y,z+.2,x+.8,y+1.8,z+.8)))return true;
    }
   }
  }
  return false;
 }
 void registerCommands(RegisterCommandsEvent event){
  event.getDispatcher().register(Commands.literal("unwritten")
   .then(Commands.literal("enter").requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
    .then(Commands.literal("help").executes(ctx->ctx.getSource().getEntity() instanceof ServerPlayer player?commandEnter(player,"help"):0))
    .then(Commands.literal("sacrifice").executes(ctx->ctx.getSource().getEntity() instanceof ServerPlayer player?commandEnter(player,"sacrifice"):0)))
   .then(Commands.literal("follow").executes(ctx->ctx.getSource().getEntity() instanceof ServerPlayer player?follow(player):0)));
 }
 private int commandEnter(ServerPlayer player,String destination){return request(player,destination,true)?Command.SINGLE_SUCCESS:0;}
 boolean enterFromStory(ServerPlayer player,String destination){return enterFromStory(player,destination,null);}
 boolean enterFromStory(ServerPlayer player,String destination,Consumer<Boolean> onComplete){return request(player,destination,true,onComplete,true,null);}
 private boolean request(ServerPlayer player,String destination,boolean sendMessage){return request(player,destination,sendMessage,null,false,null);}
 private boolean request(ServerPlayer player,String destination,boolean sendMessage,Consumer<Boolean> onComplete,boolean invite,FollowOffer follow){
  if(!player.isAlive()||player.isRemoved())return false;
  String id=DimensionTravelPolicy.dimensionId(destination).orElse(null);
  if(id==null)return false;
  String current=player.level().dimension().identifier().toString();
  if(!DimensionTravelPolicy.canEnter(current,id)){
   if(sendMessage)player.sendSystemMessage(Component.translatable("event.unwritten.dimension.already"));
   return false;
  }
  ServerLevel target=resolve(player.level().getServer(),id);
  if(target==null){
   if(sendMessage)player.sendSystemMessage(Component.translatable("event.unwritten.dimension.missing"));
   return false;
  }
  cancel(player.getUUID());
  tickets.acquire(target,SPAWN_CHUNK);
  Pending request=new Pending(player,player.level(),target,SPAWN_CHUNK,id,0,sendMessage,onComplete,invite,follow);
  pending.put(player.getUUID(),request);
  Attempt attempt=attempt(request);
  if(attempt==Attempt.WAITING){
   if(sendMessage)player.sendSystemMessage(Component.translatable("event.unwritten.dimension.loading"));
  }else{
   finish(request,attempt);pending.remove(player.getUUID());
  }
  return attempt==Attempt.SUCCESS||attempt==Attempt.WAITING;
 }
 void tick(MinecraftServer server){
  clock++;
  offers.entrySet().removeIf(entry->{
   var offer=entry.getValue();
   var viewer=server.getPlayerList().getPlayer(entry.getKey());
   return viewer==null||!eligible(viewer)||viewer.level()!=offer.source()||!leaderAvailable(offer,server)||clock>=offer.expires();
  });
  var iterator=pending.entrySet().iterator();
  while(iterator.hasNext()){
   var entry=iterator.next();Pending request=entry.getValue();ServerPlayer player=request.player();
   if(server.getPlayerList().getPlayer(entry.getKey())!=player||player.isRemoved()||!player.isAlive()||player.level()!=request.source()){
    removeTicket(request);complete(request,false);iterator.remove();continue;
   }
   Attempt result=attempt(request);
   if(result!=Attempt.WAITING||request.age()+1>=CHUNK_WAIT_TICKS){
    iterator.remove();finish(request,result);
   }else entry.setValue(new Pending(player,request.source(),request.target(),request.chunk(),request.dimension(),request.age()+1,request.sendMessage(),request.onComplete(),request.invite(),request.follow()));
  }
 }
 private Attempt attempt(Pending request){
  if(request.follow()!=null&&!validFollow(request.player(),request.follow()))return Attempt.FAILED;
  if(!request.target().getChunkSource().hasChunk(request.chunk().x(),request.chunk().z()))return Attempt.WAITING;
  Search search=findSafe(request.player(),request.target());
  if(!search.anyLoaded())return Attempt.WAITING;
  if(search.position()==null)return Attempt.UNSAFE;
  Vec3 pos=search.position();ServerPlayer player=request.player();
  Vec3 departure=player.position();
  String from=returns.beginStoryEntry(player,request.dimension());
  boolean moved=false;
  try{
   moved=player.teleportTo(request.target(),pos.x,pos.y,pos.z,Set.of(),player.getYRot(),player.getXRot(),true);
   moved=moved&&player.level()==request.target();
   return moved?Attempt.SUCCESS:Attempt.FAILED;
  }finally{
   returns.finishStoryEntry(player,from,request.dimension(),moved);
   if(moved&&request.invite())offerFollow(player,request.source(),request.target(),departure);
  }
 }
 private static boolean eligible(ServerPlayer p){return p.isAlive()&&!p.isRemoved()&&!p.isCreative()&&!p.isSpectator();}
 private static boolean leaderAvailable(FollowOffer offer,MinecraftServer server){
  var leader=server.getPlayerList().getPlayer(offer.leader());
  return leader!=null&&eligible(leader)&&leader.level()==offer.target();
 }
 private boolean validFollow(ServerPlayer player,FollowOffer offer){
  return eligible(player)&&player.level()==offer.source()&&leaderAvailable(offer,player.level().getServer())
    &&DimensionTravelPolicy.canFollow(player.level().dimension().identifier().toString(),
      offer.source().dimension().identifier().toString(),offer.target().dimension().identifier().toString(),
      player.position().distanceToSqr(offer.departure()),clock-(offer.expires()-DimensionTravelPolicy.FOLLOW_TICKS));
 }
 private void offerFollow(ServerPlayer leader,ServerLevel source,ServerLevel target,Vec3 departure){
  var offer=new FollowOffer(leader.getUUID(),source,target,departure,clock+DimensionTravelPolicy.FOLLOW_TICKS);
  for(var companion:source.players()){
   if(companion==leader||pending.containsKey(companion.getUUID())||!validFollow(companion,offer))continue;
   offers.put(companion.getUUID(),offer);
   companion.sendSystemMessage(Component.translatable("event.unwritten.follow.offer",leader.getGameProfile().name()));
  }
 }
 boolean hasFollowOffer(ServerPlayer p){var offer=offers.get(p.getUUID());return offer!=null&&validFollow(p,offer);}
 int follow(ServerPlayer p){
  var offer=offers.get(p.getUUID());
  if(offer==null||!validFollow(p,offer)||pending.containsKey(p.getUUID())){
   p.sendSystemMessage(Component.translatable("event.unwritten.follow.unavailable"));return 0;
  }
  String destination=offer.target().dimension().identifier().toString().equals(DimensionTravelPolicy.HELP_ID)?"help":"sacrifice";
  offers.remove(p.getUUID());
  return request(p,destination,true,null,false,offer)?Command.SINGLE_SUCCESS:0;
 }
 private Search findSafe(ServerPlayer player,ServerLevel target){
  boolean anyLoaded=false;
  for(int radius=0;radius<=SEARCH_RADIUS;radius++){
   for(int dx=-radius;dx<=radius;dx++)for(int dz=-radius;dz<=radius;dz++){
    if(Math.max(Math.abs(dx),Math.abs(dz))!=radius)continue;
    int x=dx,z=dz;if(!target.getChunkSource().hasChunk(x>>4,z>>4))continue;anyLoaded=true;
    BlockPos column=BlockPos.containing(x,target.getMinY(),z);
    BlockPos surface=target.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,column);
    for(int dy:HEIGHT_OFFSETS){
     int y=surface.getY()+dy;BlockPos feet=BlockPos.containing(x,y,z),head=feet.above(),floor=feet.below();
     double px=x+.5,pz=z+.5;
     AABB actual=player.getBoundingBox().move(px-player.getX(),y-player.getY(),pz-player.getZ());
     AABB box=new AABB(Math.min(px-.3,actual.minX),Math.min(y,actual.minY),Math.min(pz-.3,actual.minZ),
       Math.max(px+.3,actual.maxX),Math.max(y+1.8,actual.maxY),Math.max(pz+.3,actual.maxZ));
     if(!StoryLandingSafety.safe(target,px,y,pz,box)||target.players().stream().anyMatch(other->other!=player&&box.intersects(other.getBoundingBox())))continue;
     return new Search(new Vec3(px,y,pz),true);
    }
   }
  }
  return new Search(null,anyLoaded);
 }
 private static ServerLevel resolve(MinecraftServer server,String dimension){
  try{
   int separator=dimension.indexOf(':');if(separator<=0||separator==dimension.length()-1)return null;
   Identifier id=Identifier.fromNamespaceAndPath(dimension.substring(0,separator),dimension.substring(separator+1));
   return server.getLevel(ResourceKey.create(Registries.DIMENSION,id));
  }catch(IllegalArgumentException ex){return null;}
 }
 private void finish(Pending request,Attempt result){
  removeTicket(request);
  complete(request,result==Attempt.SUCCESS);
  if(!request.sendMessage())return;
  var player=request.player();
  try{
   switch(result){
    case SUCCESS -> player.sendSystemMessage(Component.translatable(request.dimension().equals(DimensionTravelPolicy.HELP_ID)?"event.unwritten.dimension.arrived.help":"event.unwritten.dimension.arrived.sacrifice"));
    case UNSAFE -> player.sendSystemMessage(Component.translatable("event.unwritten.dimension.unsafe"));
    case FAILED -> player.sendSystemMessage(Component.translatable("event.unwritten.dimension.failed"));
    case WAITING -> player.sendSystemMessage(Component.translatable("event.unwritten.dimension.timeout"));
   }
  }catch(RuntimeException ex){LogUtils.getLogger().warn("Unwritten: could not send dimension travel feedback to {}",player.getUUID(),ex);}
 }
 private void complete(Pending request,boolean success){
  if(request.onComplete()==null)return;
  try{request.onComplete().accept(success);}
  catch(RuntimeException error){LogUtils.getLogger().error("Story travel completion callback failed for {}",request.dimension(),error);}
 }
 private void removeTicket(Pending request){tickets.release(request.target(),request.chunk());}
 private void cancel(UUID id){Pending request=pending.remove(id);if(request!=null){removeTicket(request);complete(request,false);}}
 void onLogout(PlayerEvent.PlayerLoggedOutEvent event){UUID id=event.getEntity().getUUID();cancel(id);offers.remove(id);offers.values().removeIf(offer->offer.leader().equals(id));}
 void clear(){for(Pending request:pending.values()){removeTicket(request);complete(request,false);}pending.clear();offers.clear();clock=0;}
}