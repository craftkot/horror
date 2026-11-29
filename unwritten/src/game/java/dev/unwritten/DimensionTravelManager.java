package dev.unwritten;
import java.util.*;
import com.mojang.brigadier.Command;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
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
 private record Pending(ServerPlayer player,ServerLevel source,ServerLevel target,ChunkPos chunk,String dimension,int age,boolean sendMessage){}
 private record Search(Vec3 position,boolean anyLoaded){}
 private enum Attempt { SUCCESS, WAITING, UNSAFE, FAILED }
 private final Map<UUID,Pending> pending=new HashMap<>();
 void onServerStarted(ServerStartedEvent event){
  var server=event.getServer();
  for(String destination:List.of("help","sacrifice")){
   String id=DimensionTravelPolicy.dimensionId(destination).orElseThrow();
   if(resolve(server,id)==null)throw new IllegalStateException("The Unwritten dimension was not loaded from its data pack: "+id);
  }
  LogUtils.getLogger().info("The Unwritten story dimensions are ready: {}, {}",DimensionTravelPolicy.HELP_ID,DimensionTravelPolicy.SACRIFICE_ID);
 }
 void registerCommands(RegisterCommandsEvent event){
  event.getDispatcher().register(Commands.literal("unwritten")
   .then(Commands.literal("enter").requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
    .then(Commands.literal("help").executes(ctx->ctx.getSource().getEntity() instanceof ServerPlayer player?commandEnter(player,"help"):0))
    .then(Commands.literal("sacrifice").executes(ctx->ctx.getSource().getEntity() instanceof ServerPlayer player?commandEnter(player,"sacrifice"):0))));
 }
 private int commandEnter(ServerPlayer player,String destination){return request(player,destination,true)?Command.SINGLE_SUCCESS:0;}
 boolean enterFromStory(ServerPlayer player,String destination){return request(player,destination,true);}
 private boolean request(ServerPlayer player,String destination,boolean sendMessage){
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
  target.getChunkSource().addTicketWithRadius(TicketType.PORTAL,SPAWN_CHUNK,1);
  Pending request=new Pending(player,player.level(),target,SPAWN_CHUNK,id,0,sendMessage);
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
  var iterator=pending.entrySet().iterator();
  while(iterator.hasNext()){
   var entry=iterator.next();Pending request=entry.getValue();ServerPlayer player=request.player();
   if(server.getPlayerList().getPlayer(entry.getKey())!=player||player.isRemoved()||player.level()!=request.source()){
    removeTicket(request);iterator.remove();continue;
   }
   if(request.target().getChunkSource().hasChunk(request.chunk().x(),request.chunk().z())){
    Attempt attempt=attempt(request);
    if(attempt!=Attempt.WAITING){finish(request,attempt);iterator.remove();}
    else entry.setValue(new Pending(player,request.source(),request.target(),request.chunk(),request.dimension(),request.age()+1,request.sendMessage()));
   }else if(request.age()+1>=CHUNK_WAIT_TICKS){finish(request,Attempt.WAITING);iterator.remove();}
   else entry.setValue(new Pending(player,request.source(),request.target(),request.chunk(),request.dimension(),request.age()+1,request.sendMessage()));
  }
 }
 private Attempt attempt(Pending request){
  if(!request.target().getChunkSource().hasChunk(request.chunk().x(),request.chunk().z()))return Attempt.WAITING;
  Search search=findSafe(request.player(),request.target());
  if(!search.anyLoaded())return Attempt.WAITING;
  if(search.position()==null)return Attempt.UNSAFE;
  Vec3 pos=search.position();ServerPlayer player=request.player();
  boolean moved=player.teleportTo(request.target(),pos.x,pos.y,pos.z,Set.of(),player.getYRot(),player.getXRot(),true);
  return moved?Attempt.SUCCESS:Attempt.FAILED;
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
     if(target.isOutsideBuildHeight(floor)||target.isOutsideBuildHeight(feet)||target.isOutsideBuildHeight(head))continue;
     if(!target.getWorldBorder().isWithinBounds(feet)||!target.getWorldBorder().isWithinBounds(head))continue;
     if(!target.getFluidState(feet).isEmpty()||!target.getFluidState(head).isEmpty())continue;
     if(!target.getBlockState(feet).getCollisionShape(target,feet).isEmpty()||!target.getBlockState(head).getCollisionShape(target,head).isEmpty())continue;
     if(!target.getBlockState(floor).isFaceSturdy(target,floor,Direction.UP))continue;
     double px=x+.5,pz=z+.5;AABB box=player.getBoundingBox().move(px-player.getX(),y-player.getY(),pz-player.getZ());
     if(!target.noCollision(box)||target.players().stream().anyMatch(other->other!=player&&box.intersects(other.getBoundingBox())))continue;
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
  removeTicket(request);if(!request.sendMessage())return;var player=request.player();
  switch(result){
   case SUCCESS -> player.sendSystemMessage(Component.translatable(request.dimension().equals(DimensionTravelPolicy.HELP_ID)?"event.unwritten.dimension.arrived.help":"event.unwritten.dimension.arrived.sacrifice"));
   case UNSAFE -> player.sendSystemMessage(Component.translatable("event.unwritten.dimension.unsafe"));
   case FAILED -> player.sendSystemMessage(Component.translatable("event.unwritten.dimension.failed"));
   case WAITING -> player.sendSystemMessage(Component.translatable("event.unwritten.dimension.timeout"));
  }
 }
 private void removeTicket(Pending request){request.target().getChunkSource().removeTicketWithRadius(TicketType.PORTAL,request.chunk(),1);}
 private void cancel(UUID id){Pending request=pending.remove(id);if(request!=null)removeTicket(request);}
 void onLogout(PlayerEvent.PlayerLoggedOutEvent event){cancel(event.getEntity().getUUID());}
 void clear(){for(Pending request:pending.values())removeTicket(request);pending.clear();}
}