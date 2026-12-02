package dev.unwritten;
import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
/** Private, reversible visual anomalies. Never calls setBlock or writes world chunks. */
final class LocalAnomalies {
 private final Random random=new Random();
 private record Illusion(ServerPlayer player,ServerLevel world,Map<BlockPos,BlockState> blocks,int age){}
 private final Map<UUID,Illusion> active=new HashMap<>();
 boolean busy(ServerPlayer p){return active.containsKey(p.getUUID());}
 int projectedBlocks(ServerPlayer p){var a=active.get(p.getUUID());return a==null?0:a.blocks().size();}
 void show(ServerPlayer p){show(p,VisualAnomalyPolicy.Kind.MARKER);}
 boolean show(ServerPlayer p,VisualAnomalyPolicy.Kind kind){
  if(busy(p)||!eligible(p))return false;
  double yaw=Math.toRadians(p.getYRot());
  boolean rotate=Math.abs(Math.sin(yaw))>Math.abs(Math.cos(yaw));
  for(int i=0;i<20;i++){
   double a=yaw+(random.nextDouble()-.5)*1.6;
   double r=11+random.nextDouble()*7;
   int x=(int)Math.floor(p.getX()+Math.sin(a)*r),z=(int)Math.floor(p.getZ()-Math.cos(a)*r);
   if(!p.level().hasChunkAt(x,z))continue;
   for(int dy:new int[]{0,1,-1,2,-2,-3})
    if(startAt(p,new BlockPos(x,p.blockPosition().getY()+dy,z),kind,rotate))return true;
  }
  return false;
 }
 boolean startAt(ServerPlayer p,BlockPos center,VisualAnomalyPolicy.Kind kind,boolean rotate){
  if(busy(p)||!eligible(p))return false;
  var level=p.level();
  var delta=Vec3.atCenterOf(center).subtract(p.getEyePosition());
  if(delta.lengthSqr()<100||delta.lengthSqr()>576||p.getLookAngle().dot(delta.normalize())>-.15)return false;
  var plan=new LinkedHashMap<BlockPos,BlockState>();
  for(var cell:VisualAnomalyPolicy.shape(kind)){
   var pos=center.offset(rotate?0:cell.across(),cell.y(),rotate?cell.across():0);
   if(!clear(level,pos))return false;
   if(cell.y()==0){
    var floor=pos.below();
    if(level.isOutsideBuildHeight(floor)||!level.getBlockState(floor).isSolidRender()||!level.getFluidState(floor).isEmpty())return false;
   }
   plan.put(pos,material(cell.material()));
  }
  if(kind==VisualAnomalyPolicy.Kind.GATE&&(!clear(level,center)||!clear(level,center.above())||!clear(level,center.above(2))))return false;
  if(kind==VisualAnomalyPolicy.Kind.MARKER&&!clear(level,center.above()))return false;
  plan.forEach((pos,block)->p.connection.send(new ClientboundBlockUpdatePacket(pos,block)));
  active.put(p.getUUID(),new Illusion(p,level,Map.copyOf(plan),0));
  return true;
 }
 void tick(List<ServerPlayer> players,Predicate<ServerPlayer> interrupted){
  var it=active.entrySet().iterator();
  while(it.hasNext()){
   var entry=it.next();var a=entry.getValue();var p=a.player();
   if(!players.contains(p)){
    var replacement=MimicEncounter.replacementViewer(p,players);
    if(replacement!=null)restore(a,replacement);
    it.remove();continue;
   }
   if(p.level()!=a.world()){restore(a,p);it.remove();continue;}
   double distance=a.blocks().keySet().stream().mapToDouble(pos->p.position().distanceToSqr(Vec3.atCenterOf(pos))).min().orElse(0);
   boolean changed=a.blocks().keySet().stream().anyMatch(pos->!clear(a.world(),pos));
   if(changed||interrupted.test(p)||AnomalyLifetime.expired(a.age(),distance,eligible(p),true)){
    restore(a);it.remove();
   }else entry.setValue(new Illusion(p,a.world(),a.blocks(),a.age()+1));
  }
 }
 private void restore(Illusion a){restore(a,a.player());}
 private void restore(Illusion a,ServerPlayer recipient){
  var level=a.world();
  if(recipient.level()!=level)return;
  for(var pos:a.blocks().keySet())if(level.hasChunkAt(pos.getX(),pos.getZ()))
   recipient.connection.send(new ClientboundBlockUpdatePacket(pos,level.getBlockState(pos)));
 }
 private static boolean eligible(ServerPlayer p){return p.isAlive()&&!p.isCreative()&&!p.isSpectator()&&!p.isRemoved();}
 private static boolean clear(ServerLevel l,BlockPos p){return !l.isOutsideBuildHeight(p)&&l.hasChunkAt(p.getX(),p.getZ())&&l.getBlockState(p).isAir()&&l.getFluidState(p).isEmpty();}
 private static BlockState material(VisualAnomalyPolicy.Material m){
  return switch(m){case OBSIDIAN->Blocks.OBSIDIAN.defaultBlockState();case DARK_BRICKS->Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();case CRACKED_BRICKS->Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS.defaultBlockState();case CRYING_OBSIDIAN->Blocks.CRYING_OBSIDIAN.defaultBlockState();};
 }
 void restoreAll(){active.values().forEach(this::restore);active.clear();}
 void clear(){active.clear();}
}
