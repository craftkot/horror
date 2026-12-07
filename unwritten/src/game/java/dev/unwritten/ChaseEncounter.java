package dev.unwritten;
import java.util.*;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/** Real server-side chase using the registered, owner-bound Stalker mob. */
final class ChaseEncounter {
 private static final String MARK="unwritten_chase_proxy";
 private record Chase(ServerPlayer player,Mob mob,int age,int lost,Vec3 lastSeen,Vec3 previousPlayer,ChasePolicy.Mode mode){}
 private final Map<UUID,Chase> active=new HashMap<>();
 private final Map<UUID,UUID> owners=new HashMap<>();
 boolean hasChase(ServerPlayer p){return active.containsKey(p.getUUID());}
 Mob mobFor(ServerPlayer p){var c=active.get(p.getUUID());return c==null?null:c.mob();}
 boolean start(ServerPlayer p,Vec3 point){
  if(hasChase(p)||!p.isAlive()||p.isCreative()||p.isSpectator())return false;
  var level=p.level();var pos=BlockPos.containing(point);
  if(!level.hasChunkAt(pos.getX(),pos.getZ())||!level.getBlockState(pos).isAir()||!level.getBlockState(pos.above()).isAir()||!level.getBlockState(pos.below()).isSolidRender())return false;
  Mob mob=StalkerEntityRegistry.STALKER.get().create(level,EntitySpawnReason.EVENT);
  if(mob==null)return false;
  mob.setPos(point.x,point.y,point.z);
  if (mob instanceof UnwrittenStalker stalker) stalker.setRunning(false);
  if(!level.noCollision(mob))return false;
  mob.getPersistentData().putBoolean(MARK,true);mob.setCanPickUpLoot(false);
  owners.put(mob.getUUID(),p.getUUID());
  if(!level.addFreshEntity(mob)){owners.remove(mob.getUUID());return false;}
  active.put(p.getUUID(),new Chase(p,mob,0,0,p.position(),p.position(),ChasePolicy.Mode.LAST_KNOWN));
  if(Boolean.getBoolean("unwritten.clientWorldSmokeServer"))
   LogUtils.getLogger().info("UNWRITTEN_CINEMATIC_CHASE_START viewer={} x={} y={} z={}",
     p.getGameProfile().name(),point.x,point.y,point.z);
  if(mob.getSensing().hasLineOfSight(p))mob.setTarget(p);
  p.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(
    net.minecraft.core.Holder.direct(StorySounds.REVEAL.get()),net.minecraft.sounds.SoundSource.HOSTILE,
    point.x,point.y+1,point.z,.75f,.95f,p.getRandom().nextLong()));
  return true;
 }
 void tick(List<ServerPlayer> players){
  var it=active.entrySet().iterator();
  while(it.hasNext()){
   var entry=it.next();var c=entry.getValue();var p=c.player();var mob=c.mob();
   boolean same=mob.level()==p.level();
   boolean eligible=players.contains(p)&&p.isAlive()&&!p.isCreative()&&!p.isSpectator()&&mob.isAlive()&&!mob.isRemoved();
   if(!eligible||!same){remove(c);it.remove();continue;}
   boolean visible=mob.getSensing().hasLineOfSight(p);
   double distance=mob.distanceToSqr(p);
   boolean heard=!visible&&(ChasePolicy.hears(p.isShiftKeyDown(),p.isSprinting(),p.position().distanceToSqr(c.previousPlayer()),distance)||MicServer.heard(p,distance));
   int lost=visible||heard?0:c.lost()+1;
   var last=visible||heard?p.position():c.lastSeen();
   var mode=ChasePolicy.mode(visible,heard,lost);
   if (mob instanceof UnwrittenStalker stalker) stalker.setRunning(mode == ChasePolicy.Mode.PURSUIT);
   if(ChasePolicy.ends(c.age(),lost,distance,eligible,same)){remove(c);it.remove();continue;}
   if(c.age()%10==0||mode!=c.mode()){
    if(mode==ChasePolicy.Mode.PURSUIT){
     mob.setTarget(p);mob.getNavigation().moveTo(p,1.2);
    }else{
     mob.setTarget(null);
     if(mode==ChasePolicy.Mode.SEARCH){
      var offset=ChasePolicy.searchOffset(lost,mob.getUUID().hashCode());
      var destination=last.add(offset.x(),0,offset.z());
      var block=BlockPos.containing(destination);
      if(!mob.level().hasChunkAt(block.getX(),block.getZ())||!mob.getNavigation().moveTo(destination.x,destination.y,destination.z,.95))
       mob.getNavigation().moveTo(last.x,last.y,last.z,.95);
     }else mob.getNavigation().moveTo(last.x,last.y,last.z,mode==ChasePolicy.Mode.TRACK_SOUND?1.15:1.0);
    }
   }
   entry.setValue(new Chase(p,mob,c.age()+1,lost,last,p.position(),mode));
  }
 }
 void onJoin(EntityJoinLevelEvent event){
  if(!event.getLevel().isClientSide()&&event.getEntity().getPersistentData().contains(MARK)&&!owners.containsKey(event.getEntity().getUUID()))event.setCanceled(true);
 }
 void onTarget(LivingChangeTargetEvent event){
  if(!event.getEntity().getPersistentData().contains(MARK))return;
  var owner=owners.get(event.getEntity().getUUID());var next=event.getNewAboutToBeSetTarget();
  if(next!=null&&(owner==null||!owner.equals(next.getUUID())
    ||event.getEntity() instanceof Mob mob&&!mob.getSensing().hasLineOfSight(next)))event.setNewAboutToBeSetTarget(null);
 }
 void onDamage(LivingIncomingDamageEvent event){
  var source=event.getSource().getEntity();
  if(source==null||!source.getPersistentData().contains(MARK))source=event.getSource().getDirectEntity();
  if(source==null||!source.getPersistentData().contains(MARK))return;
  UUID owner=owners.get(source.getUUID());
  if(owner==null||!owner.equals(event.getEntity().getUUID()))event.setCanceled(true);
  else if(source instanceof UnwrittenStalker stalker)stalker.animateContact();
 }
 void onDrops(LivingDropsEvent event){if(event.getEntity().getPersistentData().contains(MARK))event.setCanceled(true);}
 private void remove(Chase c){owners.remove(c.mob().getUUID());c.mob().discard();}
 void clear(){active.values().forEach(this::remove);active.clear();owners.clear();}
}
