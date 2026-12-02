package dev.unwritten;

import java.util.*;
import java.util.function.*;
import com.mojang.brigadier.Command;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/** Persisted, player-scoped return trip manager. */
final class DimensionReturnManager {
 private static final int CHUNK_WAIT_TICKS=100, SEARCH_RADIUS=4;
 private static final int[] HEIGHT_OFFSETS={0,1,-1,2,-2};
 private final Function<ServerPlayer,PlayerStateStore.State> state;
 private final BiConsumer<UUID,PlayerStateStore.State> save;
 private final ReturnOriginTracker origins=new ReturnOriginTracker();
 private final StoryChunkTickets tickets;
 private final Map<UUID,PendingReturn> returns=new HashMap<>();
 private final Set<UUID> storyDeaths=new HashSet<>();
 // Respawn can emit a dimension-change event after PlayerRespawnEvent. Do not
 // mistake that vanilla respawn placement for a completed story return.
 private final Map<UUID,Integer> respawnArrivalGrace=new HashMap<>();
 private final Map<UUID,Recovery> recoveries=new HashMap<>();
 private record Recovery(ServerPlayer player,boolean fromStoryDeath,int age){}
 private record PendingReturn(ServerPlayer player,ServerLevel source,ServerLevel target,ChunkPos chunk,
                               PlayerHistory.ReturnAnchor anchor,int age,boolean sendMessage){}
 private record Search(Vec3 position,boolean anyLoaded){}
 private enum Attempt { SUCCESS, WAITING, UNSAFE, FAILED }

 DimensionReturnManager(Function<ServerPlayer,PlayerStateStore.State> state,
                        BiConsumer<UUID,PlayerStateStore.State> save,StoryChunkTickets tickets){
  this.state=state;this.save=save;this.tickets=Objects.requireNonNull(tickets);
 }

 void onTravel(EntityTravelToDimensionEvent event){
  if(event.isCanceled()||!(event.getEntity() instanceof ServerPlayer player))return;
  String from=player.level().dimension().identifier().toString();
  String to=event.getDimension().identifier().toString();
  capture(player,from,to);
 }

 private void capture(ServerPlayer player,String from,String to){
  if(!ReturnAnchorPolicy.shouldCapture(from,to))return;
  var history=state.apply(player).history();
  origins.stage(player.getUUID(),from,to,new PlayerHistory.ReturnAnchor(
    from,player.getX(),player.getY(),player.getZ(),player.getYRot(),player.getXRot()),
    history.returnAnchor().isPresent());
 }

 // Our own teleport call is an explicit transaction, not dependent on another
 // mod or vanilla emitting the expected pre-travel/change events.
 String beginStoryEntry(ServerPlayer player,String destination){
  String from=player.level().dimension().identifier().toString();
  origins.discard(player.getUUID());
  capture(player,from,destination);
  return from;
 }
 void finishStoryEntry(ServerPlayer player,String from,String destination,boolean moved){
  if(!moved||!destination.equals(player.level().dimension().identifier().toString())){
   origins.discard(player.getUUID());
   return;
  }
  var playerState=state.apply(player);
  if(origins.commit(player.getUUID(),from,destination,playerState.history()))
   save.accept(player.getUUID(),playerState);
 }

 void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event){
  if(!(event.getEntity() instanceof ServerPlayer player))return;
  UUID id=player.getUUID();
  if(storyDeaths.contains(id)||respawnArrivalGrace.containsKey(id))return;
  String from=event.getFrom().identifier().toString();
  String to=event.getTo().identifier().toString();
  var playerState=state.apply(player);
  var history=playerState.history();
  if(origins.commit(player.getUUID(),from,to,history))save.accept(player.getUUID(),playerState);
  var anchor=history.returnAnchor().orElse(null);
  if(ReturnAnchorPolicy.shouldClearOnArrival(anchor,from,to)){
   history.clearReturnAnchor();
   save.accept(player.getUUID(),playerState);
  }
 }

 void onLogin(PlayerEvent.PlayerLoggedInEvent event){
  if(event.getEntity() instanceof ServerPlayer player)scheduleRecovery(player,false);
 }
 void onClone(PlayerEvent.Clone event){
  if(!(event.getEntity() instanceof ServerPlayer player))return;
  UUID id=player.getUUID();
  storyDeaths.remove(id);
  respawnArrivalGrace.remove(id);
  if(event.isWasDeath()&&ReturnAnchorPolicy.isOwnedDimension(event.getOriginal().level().dimension().identifier().toString()))
   storyDeaths.add(id);
 }
 void onRespawn(PlayerEvent.PlayerRespawnEvent event){
  if(event.getEntity() instanceof ServerPlayer player){
   UUID id=player.getUUID();
   cancelReturn(id);
   origins.discard(id);
   boolean fromStoryDeath=storyDeaths.remove(id);
   if(fromStoryDeath){
    respawnArrivalGrace.put(id,100);
    var playerState=state.apply(player);
    if(playerState.history().markReturnRecoveryPending())save.accept(id,playerState);
   }
   scheduleRecovery(player,fromStoryDeath);
  }
 }
 void onLogout(PlayerEvent.PlayerLoggedOutEvent event){
  UUID id=event.getEntity().getUUID();
  origins.discard(id);
  storyDeaths.remove(id);
  respawnArrivalGrace.remove(id);
  recoveries.remove(id);
  cancelReturn(id);
 }
 boolean hasPendingRecovery(UUID id){return recoveries.containsKey(id);}
 boolean hasPendingReturn(UUID id){return returns.containsKey(id);}
 boolean hasRespawnArrivalGrace(UUID id){return respawnArrivalGrace.containsKey(id);}
 private void scheduleRecovery(ServerPlayer player,boolean fromStoryDeath){
  UUID id=player.getUUID();
  recoveries.remove(id);
  var playerState=state.apply(player);
  var history=playerState.history();
  var anchor=history.returnAnchor().orElse(null);
  if(anchor==null){
   if(history.returnRecoveryPending()){
    history.clearReturnAnchor();
    save.accept(id,playerState);
   }
   return;
  }
  String current=player.level().dimension().identifier().toString();
  boolean required=fromStoryDeath||history.returnRecoveryPending();
  if(ReturnAnchorPolicy.shouldRecover(anchor,current,required))
   recoveries.put(id,new Recovery(player,required,0));
 }
 private void tickRecoveries(MinecraftServer server){
  var it=recoveries.entrySet().iterator();
  while(it.hasNext()){
   var entry=it.next();
   var recovery=entry.getValue();
   var player=recovery.player();
   if(player.isRemoved()||recovery.age()>=CHUNK_WAIT_TICKS){respawnArrivalGrace.remove(entry.getKey());it.remove();continue;}
   if(server.getPlayerList().getPlayer(entry.getKey())!=player||!player.isAlive()){
    entry.setValue(new Recovery(player,recovery.fromStoryDeath(),recovery.age()+1));
    continue;
   }
   it.remove();
   var anchor=state.apply(player).history().returnAnchor().orElse(null);
   if(ReturnAnchorPolicy.shouldRecover(anchor,player.level().dimension().identifier().toString(),recovery.fromStoryDeath())){
    if(requestReturn(player,true)==0)respawnArrivalGrace.remove(entry.getKey());
   }else respawnArrivalGrace.remove(entry.getKey());
  }
 }

 void registerCommands(RegisterCommandsEvent event){
  event.getDispatcher().register(Commands.literal("unwritten")
   .then(Commands.literal("return")
    .executes(ctx->ctx.getSource().getEntity() instanceof ServerPlayer player?requestReturn(player,true):0)
    .then(Commands.literal("mark").requires(Commands.hasPermission(Commands.LEVEL_ADMINS)).executes(ctx->ctx.getSource().getEntity() instanceof ServerPlayer player?mark(player):0))));
 }

 private int mark(ServerPlayer player){
  var playerState=state.apply(player);
  var history=playerState.history();
  var anchor=new PlayerHistory.ReturnAnchor(player.level().dimension().identifier().toString(),
   player.getX(),player.getY(),player.getZ(),player.getYRot(),player.getXRot());
  if(!history.rememberReturnAnchor(anchor)){
   player.sendSystemMessage(Component.translatable("event.unwritten.return.already"));
   return 0;
  }
  save.accept(player.getUUID(),playerState);
  player.sendSystemMessage(Component.translatable("event.unwritten.return.marked"));
  return Command.SINGLE_SUCCESS;
 }

 int requestReturn(ServerPlayer player,boolean notify){
  if(!player.isAlive()||player.isRemoved())return 0;
  var playerState=state.apply(player);
  var anchor=playerState.history().returnAnchor().orElse(null);
  if(anchor==null){
   if(notify)player.sendSystemMessage(Component.translatable("event.unwritten.return.none"));
   return 0;
  }
  var target=resolve(player.level().getServer(),anchor.dimension());
  if(target==null){
   if(notify)player.sendSystemMessage(Component.translatable("event.unwritten.return.dimension_missing"));
   return 0;
  }
  cancelReturn(player.getUUID());
  var block=BlockPos.containing(anchor.x(),anchor.y(),anchor.z());
  var chunk=new ChunkPos(block.getX() >> 4,block.getZ() >> 4);
  tickets.acquire(target,chunk);
  var pending=new PendingReturn(player,player.level(),target,chunk,anchor,0,notify);
  returns.put(player.getUUID(),pending);
  Attempt attempt=attempt(pending);
  if(attempt==Attempt.SUCCESS)respawnArrivalGrace.remove(player.getUUID());
  if(attempt==Attempt.WAITING){
   if(notify)player.sendSystemMessage(Component.translatable("event.unwritten.return.loading"));
  }else{
   finish(player.getUUID(),pending,attempt);
   returns.remove(player.getUUID());
  }
  return attempt==Attempt.SUCCESS||attempt==Attempt.WAITING?Command.SINGLE_SUCCESS:0;
 }

 void tick(MinecraftServer server){
  respawnArrivalGrace.replaceAll((id,remaining)->remaining-1);
  respawnArrivalGrace.values().removeIf(remaining->remaining<=0);
  origins.tick();
  tickRecoveries(server);
  var iterator=returns.entrySet().iterator();
  while(iterator.hasNext()){
   var entry=iterator.next();
   var pending=entry.getValue();
   var player=pending.player();
   boolean samePlayer=server.getPlayerList().getPlayer(entry.getKey())==player&&!player.isRemoved()&&player.isAlive();
   boolean sameSource=samePlayer&&(player.level()==pending.source()||player.level()==pending.target());
   boolean anchorUnchanged=samePlayer&&state.apply(player).history().returnAnchor().filter(pending.anchor()::equals).isPresent();
   if(!ReturnAnchorPolicy.shouldContinuePendingReturn(samePlayer,sameSource,anchorUnchanged)){
    removeTicket(pending);iterator.remove();respawnArrivalGrace.remove(entry.getKey());continue;
   }
   Attempt result=attempt(pending);
   if(result!=Attempt.WAITING||pending.age()+1>=CHUNK_WAIT_TICKS){
    iterator.remove();
    finish(entry.getKey(),pending,result);
    respawnArrivalGrace.remove(entry.getKey());
   }else entry.setValue(new PendingReturn(player,pending.source(),pending.target(),pending.chunk(),pending.anchor(),pending.age()+1,pending.sendMessage()));
  }
 }

 private Attempt attempt(PendingReturn pending){
  var player=pending.player();
  var target=pending.target();
  var anchor=pending.anchor();
  BlockPos origin=BlockPos.containing(anchor.x(),anchor.y(),anchor.z());
  if(!target.getChunkSource().hasChunk(origin.getX()>>4,origin.getZ()>>4))return Attempt.WAITING;
  var search=findSafe(player,target,anchor);
  if(!search.anyLoaded())return Attempt.WAITING;
  if(search.position()==null)return Attempt.UNSAFE;
  var result=ReturnAnchorPolicy.evaluate(anchor,player.level().dimension().identifier().toString(),true,true);
  if(result!=ReturnAnchorPolicy.Result.READY&&result!=ReturnAnchorPolicy.Result.SAME_DIMENSION)return Attempt.FAILED;
  Vec3 pos=search.position();
  boolean moved;
  if(target==player.level()){
   // Same-dimension teleports use the connection path directly. This also
   // works during the first ticks after PlayerList.respawn.
   player.connection.teleport(pos.x,pos.y,pos.z,anchor.yaw(),anchor.pitch());
   // Keep the authoritative server entity in sync even for memory connections
   // used by integration tests; the packet alone is not the state transition.
   player.setPos(pos.x,pos.y,pos.z);
   player.setYRot(anchor.yaw());
   player.setXRot(anchor.pitch());
   moved=true;
  }else{
   moved=player.teleportTo(target,pos.x,pos.y,pos.z,Set.of(),anchor.yaw(),anchor.pitch(),true);
  }
  if(!moved)return Attempt.FAILED;
  // Never consume an anchor just because the teleport API accepted a request.
  // Verify the authoritative server-side level and coordinates first.
  if(player.level()!=target||player.distanceToSqr(pos.x,pos.y,pos.z)>.01)return Attempt.WAITING;
  var playerState=state.apply(player);
  if(playerState.history().returnAnchor().filter(anchor::equals).isPresent()&&ReturnAnchorPolicy.shouldClear(result,true)){
   playerState.history().clearReturnAnchor();
   save.accept(player.getUUID(),playerState);
  }
  return Attempt.SUCCESS;
 }

 private Search findSafe(ServerPlayer player,ServerLevel target,PlayerHistory.ReturnAnchor anchor){
  boolean anyLoaded=false;
  for(int radius=0;radius<=SEARCH_RADIUS;radius++){
   for(int dx=-radius;dx<=radius;dx++)for(int dz=-radius;dz<=radius;dz++){
    if(Math.max(Math.abs(dx),Math.abs(dz))!=radius)continue;
    double x=anchor.x()+dx,z=anchor.z()+dz;
    for(int dy:HEIGHT_OFFSETS){
     double y=anchor.y()+dy;
     BlockPos feet=BlockPos.containing(x,y,z),head=feet.above(),floor=feet.below();
     if(!target.getChunkSource().hasChunk(feet.getX()>>4,feet.getZ()>>4))continue;
     anyLoaded=true;
     AABB actual=player.getBoundingBox().move(x-player.getX(),y-player.getY(),z-player.getZ());
     AABB box=new AABB(Math.min(x-.3,actual.minX),Math.min(y,actual.minY),Math.min(z-.3,actual.minZ),
       Math.max(x+.3,actual.maxX),Math.max(y+1.8,actual.maxY),Math.max(z+.3,actual.maxZ));
     if(!StoryLandingSafety.safe(target,x,y,z,box))continue;
     if(target.players().stream().anyMatch(other->other!=player&&box.intersects(other.getBoundingBox())))continue;
     return new Search(new Vec3(x,y,z),true);
    }
   }
  }
  return new Search(null,anyLoaded);
 }

 private static ServerLevel resolve(MinecraftServer server,String dimension){
  try{
   int separator=dimension.indexOf(':');
   if(separator<=0||separator==dimension.length()-1)return null;
   var id=Identifier.fromNamespaceAndPath(dimension.substring(0,separator),dimension.substring(separator+1));
   return server.getLevel(ResourceKey.create(Registries.DIMENSION,id));
  }catch(IllegalArgumentException ex){return null;}
 }

 private void finish(UUID id,PendingReturn pending,Attempt result){
  removeTicket(pending);
  if(!pending.sendMessage())return;
  var player=pending.player();
  switch(result){
   case SUCCESS -> player.sendSystemMessage(Component.translatable("event.unwritten.return.success"));
   case UNSAFE -> player.sendSystemMessage(Component.translatable("event.unwritten.return.unsafe"));
   case FAILED -> player.sendSystemMessage(Component.translatable("event.unwritten.return.failed"));
   case WAITING -> player.sendSystemMessage(Component.translatable("event.unwritten.return.chunk_timeout"));
  }
 }
 private void removeTicket(PendingReturn pending){
  tickets.release(pending.target(),pending.chunk());
 }
 private void cancelReturn(UUID id){
  var pending=returns.remove(id);
  if(pending!=null)removeTicket(pending);
 }
 void clear(){origins.clear();storyDeaths.clear();respawnArrivalGrace.clear();recoveries.clear();for(var pending:returns.values())removeTicket(pending);returns.clear();}
}
