package dev.unwritten;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.ClipContext;

/** Multi-beat private events with fixed spatial sources and a gaze-responsive finale. */
final class PresenceSequences {
 private record Sequence(ServerPlayer player,ServerLevel level,PresenceSequencePolicy.Kind kind,Vec3 origin,Vec3 axis,int age,int seen){}
 private final Map<UUID,Sequence> active=new HashMap<>();
 boolean busy(ServerPlayer player){return active.containsKey(player.getUUID());}
 boolean start(ServerPlayer p,PresenceSequencePolicy.Kind kind){
  if(busy(p)||!eligible(p))return false;
  double yaw=Math.toRadians(p.getYRot());
  Vec3 axis=new Vec3(Math.sin(yaw),0,-Math.cos(yaw));
  Vec3 origin=p.position().add(axis.scale(9));
  if(!loaded(p,origin))return false;
  // Mining and knocks are anchored at a nearby solid surface, if one is available.
  if(kind==PresenceSequencePolicy.Kind.KNOCK||kind==PresenceSequencePolicy.Kind.FALSE_MINING){
   Vec3 wall=findWall(p,origin);
   if(wall!=null)origin=wall;
  }
  return startAt(p,kind,origin,axis);
 }
 boolean startAt(ServerPlayer p,PresenceSequencePolicy.Kind kind,Vec3 origin,Vec3 axis){
  if(busy(p)||!eligible(p)||!loaded(p,origin)||p.position().distanceToSqr(origin)>576
    ||!PresenceSequencePolicy.validWorld(kind,p.level().dimension().identifier().toString()))return false;
  Vec3 horizontal=new Vec3(axis.x,0,axis.z);
  if(!Double.isFinite(horizontal.lengthSqr())||horizontal.lengthSqr()<.01)return false;
  active.put(p.getUUID(),new Sequence(p,p.level(),kind,origin,horizontal.normalize(),0,0));
  return true;
 }
 private Vec3 findWall(ServerPlayer p,Vec3 near){
  BlockPos center=BlockPos.containing(near);
  for(int radius=0;radius<=3;radius++)for(int x=-radius;x<=radius;x++)for(int z=-radius;z<=radius;z++){
   if(Math.max(Math.abs(x),Math.abs(z))!=radius)continue;
   BlockPos pos=center.offset(x,1,z);
   if(p.level().hasChunkAt(pos.getX(),pos.getZ())&&p.level().getBlockState(pos).isSolidRender())return Vec3.atCenterOf(pos);
  }
  return null;
 }
 void tick(List<ServerPlayer> players,Predicate<ServerPlayer> interrupted,Apparitions apparitions){
  var it=active.entrySet().iterator();
  while(it.hasNext()){
   var entry=it.next();var s=entry.getValue();var p=s.player();
   if(!players.contains(p)||interrupted.test(p)||PresenceSequencePolicy.ends(s.kind(),s.age(),eligible(p),p.level()==s.level(),p.position().distanceToSqr(s.origin()))){it.remove();continue;}
   int seen=s.seen();
   for(var cue:PresenceSequencePolicy.cues(s.kind())){
    if(cue.tick()!=s.age())continue;
    Vec3 point=s.origin().add(s.axis().scale(cue.along())).add(-s.axis().z*cue.sideways(),0,s.axis().x*cue.sideways());
    if(loaded(p,point))send(p,point,cue.sound(),cue.volume(),cue.pitch());
   }
   if(s.kind()==PresenceSequencePolicy.Kind.BEHIND){
    Vec3 last=s.origin().add(s.axis().scale(-4)).add(0,1.3,0);
    Vec3 delta=last.subtract(p.getEyePosition());
    boolean looking=loaded(p,last)&&delta.lengthSqr()>0&&p.getLookAngle().dot(delta.normalize())>.88
      &&p.level().clip(new ClipContext(p.getEyePosition(),last,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p)).getType()==HitResult.Type.MISS;
    seen=looking?seen+1:0;
    if(PresenceSequencePolicy.reactsToLook(s.kind(),s.age(),seen)){
     send(p,last,PresenceSequencePolicy.Sound.HUSH,.8f,.7f);
     p.sendSystemMessage(Component.translatable("event.unwritten.presence.too_late").withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
     it.remove();continue;
    }
    if(s.age()==60&&!apparitions.hasWatcher(p))apparitions.show(p,true);
   }
   if(s.kind()==PresenceSequencePolicy.Kind.HELP_CALL||s.kind()==PresenceSequencePolicy.Kind.NULL_ECHO){
    boolean help=s.kind()==PresenceSequencePolicy.Kind.HELP_CALL;
    Vec3 focus=s.origin().add(s.axis().scale(help?2:0)).add(0,1.3,0);
    Vec3 delta=focus.subtract(p.getEyePosition());
    boolean looking=loaded(p,focus)&&delta.lengthSqr()>0&&p.getLookAngle().dot(delta.normalize())>.88
      &&p.level().clip(new ClipContext(p.getEyePosition(),focus,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p)).getType()==HitResult.Type.MISS;
    seen=looking?seen+1:0;
    if(help&&s.age()==24)message(p,"event.unwritten.dimension.help.call");
    if(PresenceSequencePolicy.reactsToLook(s.kind(),s.age(),seen)||(help&&delta.lengthSqr()<9)){
     if(help){send(p,focus,PresenceSequencePolicy.Sound.CHIME,.45f,.65f);message(p,"event.unwritten.dimension.help.answer");}
     else{Vec3 opposite=s.origin().add(s.axis().scale(-18));if(loaded(p,opposite))send(p,opposite,PresenceSequencePolicy.Sound.BREATH,.7f,.6f);message(p,"event.unwritten.dimension.null.answer");}
     it.remove();continue;
    }
    if(!help&&s.age()==40)message(p,"event.unwritten.dimension.null.call");
   }
   if(s.kind()==PresenceSequencePolicy.Kind.SACRIFICE_PROCESSION){
    if(s.age()==36)message(p,"event.unwritten.dimension.sacrifice.procession");
    if(s.age()==96&&!apparitions.hasWatcher(p)){
     Vec3 source=s.origin().add(-s.axis().z*4,0,s.axis().x*4);
     Vec3 feet=Vec3.atBottomCenterOf(BlockPos.containing(source));
     if(!apparitions.startAt(p,feet,true,false))apparitions.show(p,true);
    }
   }
   entry.setValue(new Sequence(p,s.level(),s.kind(),s.origin(),s.axis(),s.age()+1,seen));
  }
 }
 private static void message(ServerPlayer p,String key){p.sendSystemMessage(Component.translatable(key).withStyle(net.minecraft.ChatFormatting.GRAY,net.minecraft.ChatFormatting.ITALIC));}
 private static void send(ServerPlayer p,Vec3 point,PresenceSequencePolicy.Sound sound,float volume,float pitch){
  String name=switch(sound){case KNOCK->"block.wood.hit";case BREAK->"block.stone.break";case STEP->"block.stone.step";case BREATH->"entity.player.breath";case HUSH->"ambient.cave";case CHIME->"block.amethyst_block.chime";case ASH_STEP->"block.soul_sand.step";};
  SoundEvent event=sound==PresenceSequencePolicy.Sound.HUSH?StorySounds.REVEAL.get():BuiltInRegistries.SOUND_EVENT.getValue(Identifier.withDefaultNamespace(name));
  if(event==null)return;
  p.connection.send(new ClientboundSoundPacket(Holder.direct(event),SoundSource.AMBIENT,point.x,point.y,point.z,volume,pitch,p.getRandom().nextLong()));
 }
 private static boolean loaded(ServerPlayer p,Vec3 v){var pos=BlockPos.containing(v);return p.level().hasChunkAt(pos.getX(),pos.getZ());}
 private static boolean eligible(ServerPlayer p){return p.isAlive()&&!p.isCreative()&&!p.isSpectator()&&!p.isRemoved();}
 void clear(){active.clear();}
}
