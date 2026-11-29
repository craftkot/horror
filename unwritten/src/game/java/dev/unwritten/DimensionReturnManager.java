package dev.unwritten;

import java.util.*;
import java.util.function.*;
import com.mojang.brigadier.Command;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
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
 private final Map<UUID,PendingOrigin> origins=new HashMap<>();
 private final Map<UUID,PendingReturn> returns=new HashMap<>();
 private record PendingOrigin(String from,String to,PlayerHistory.ReturnAnchor anchor){}
 private record PendingReturn(ServerPlayer player,ServerLevel source,ServerLevel target,ChunkPos chunk,
                               PlayerHistory.ReturnAnchor anchor,int age,boolean sendMessage){}
 private record Search(Vec3 position,boolean anyLoaded){}
 private enum Attempt { SUCCESS, WAITING, UNSAFE, FAILED }

 DimensionReturnManager(Function<ServerPlayer,PlayerStateStore.State> state,
                        BiConsumer<UUID,PlayerStateStore.State> save){
  this.state=state;this.save=save;
 }

 void onTravel(EntityTravelToDimensionEvent event){
  if(!(event.getEntity() instanceof ServerPlayer player))return;
  String from=player.level().dimension().identifier().toString();
  String to=event.getDimension().identifier().toString();
  if(!ReturnAnchorPolicy.shouldCapture(from,to))return;
  var history=state.apply(player).history();
  if(history.returnAnchor().isPresent())return;
  origins.put(player.getUUID(),new PendingOrigin(from,to,new PlayerHistory.ReturnAnchor(
    from,player.getX(),player.getY(),player.getZ(),player.getYRot(),player.getXRot())));
 }

 void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event){
  if(!(event.getEntity() instanceof ServerPlayer player))return;
  String from=event.getFrom().identifier().toString();
  String to=event.getTo().identifier().toString();
  var playerState=state.apply(player);
  var history=playerState.history();
  var pending=origins.remove(player.getUUID());
  if(pending!=null&&pending.from().equals(from)&&pending.to().equals(to)){
   if(history.rememberReturnAnchor(pending.anchor()))save.accept(player.getUUID(),playerState);
  }
  var anchor=history.returnAnchor().orElse(null);
  if(ReturnAnchorPolicy.shouldClearOnArrival(anchor,from,to)){
   history.clearReturnAnchor();
   save.accept(player.getUUID(),playerState);
  }
 }

 void onLogin(PlayerEvent.PlayerLoggedInEvent event){
  if(event.getEntity() instanceof ServerPlayer player)recover(player);
 }
 void onRespawn(PlayerEvent.PlayerRespawnEvent event){
  if(event.getEntity() instanceof ServerPlayer player)recover(player);
 }
 void onLogout(PlayerEvent.PlayerLoggedOutEvent event){
  UUID id=event.getEntity().getUUID();
  origins.remove(id);
  cancelReturn(id);
 }
 private void recover(ServerPlayer player){
  var playerState=state.apply(player);
  var history=playerState.history();
  var anchor=history.returnAnchor().orElse(null);
  if(anchor==null)return;
  String current=player.level().dimension().identifier().toString();
  if(anchor.dimension().equals(current)){
   history.clearReturnAnchor();
   save.accept(player.getUUID(),playerState);
   return;
  }
  if(ReturnAnchorPolicy.shouldRecover(anchor,current))requestReturn(player,true);
 }

 void registerCommands(RegisterCommandsEvent event){
  event.getDispatcher().register(Commands.literal("unwritten")
   .then(Commands.literal("return")
    .executes(ctx->ctx.getSource().getEntity() instanceof ServerPlayer player?requestReturn(player,true):0)
    .then(Commands.literal("mark").executes(ctx->ctx.getSource().getEntity() instanceof ServerPlayer player?mark(player):0))));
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

 private int requestReturn(ServerPlayer player,boolean notify){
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
  target.getChunkSource().addTicketWithRadius(TicketType.PORTAL,chunk,1);
  var pending=new PendingReturn(player,player.level(),target,chunk,anchor,0,notify);
  returns.put(player.getUUID(),pending);
  Attempt attempt=attempt(pending);
  if(attempt==Attempt.WAITING){
   if(notify)player.sendSystemMessage(Component.translatable("event.unwritten.return.loading"));
  }else{
   finish(player.getUUID(),pending,attempt);
   returns.remove(player.getUUID());
  }
  return attempt==Attempt.SUCCESS||attempt==Attempt.WAITING?Command.SINGLE_SUCCESS:0;
 }

 void tick(MinecraftServer server){
  origins.clear();
  var iterator=returns.entrySet().iterator();
  while(iterator.hasNext()){
   var entry=iterator.next();
   var pending=entry.getValue();
   var player=pending.player();
   boolean samePlayer=server.getPlayerList().getPlayer(entry.getKey())==player&&!player.isRemoved();
   boolean sameSource=samePlayer&&player.level()==pending.source();
   boolean anchorUnchanged=samePlayer&&state.apply(player).history().returnAnchor().filter(pending.anchor()::equals).isPresent();
   if(!ReturnAnchorPolicy.shouldContinuePendingReturn(samePlayer,sameSource,anchorUnchanged)){
    removeTicket(pending);iterator.remove();continue;
   }
   if(pending.target().getChunkSource().hasChunk(pending.chunk().x(),pending.chunk().z())){
    Attempt attempt=attempt(pending);
    if(attempt!=Attempt.WAITING){
     finish(entry.getKey(),pending,attempt);
     iterator.remove();
    }else entry.setValue(new PendingReturn(player,pending.source(),pending.target(),pending.chunk(),pending.anchor(),pending.age()+1,pending.sendMessage()));
   }else if(pending.age()+1>=CHUNK_WAIT_TICKS){
    finish(entry.getKey(),pending,Attempt.WAITING);
    iterator.remove();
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
  boolean moved=player.teleportTo(target,pos.x,pos.y,pos.z,Set.of(),anchor.yaw(),anchor.pitch(),true);
  if(!moved)return Attempt.FAILED;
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
     if(target.isOutsideBuildHeight(floor)||target.isOutsideBuildHeight(feet)||target.isOutsideBuildHeight(head))continue;
     if(!target.getWorldBorder().isWithinBounds(feet)||!target.getWorldBorder().isWithinBounds(head))continue;
     if(!target.getFluidState(feet).isEmpty()||!target.getFluidState(head).isEmpty())continue;
     if(!target.getBlockState(feet).getCollisionShape(target,feet).isEmpty()||
        !target.getBlockState(head).getCollisionShape(target,head).isEmpty())continue;
     if(!target.getBlockState(floor).isFaceSturdy(target,floor,Direction.UP))continue;
     AABB box=player.getBoundingBox().move(x-player.getX(),y-player.getY(),z-player.getZ());
     if(!target.noCollision(box))continue;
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
  pending.target().getChunkSource().removeTicketWithRadius(TicketType.PORTAL,pending.chunk(),1);
 }
 private void cancelReturn(UUID id){
  var pending=returns.remove(id);
  if(pending!=null)removeTicket(pending);
 }
 void clear(){origins.clear();for(var pending:returns.values())removeTicket(pending);returns.clear();}
}
