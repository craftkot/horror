package dev.unwritten;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** Server-thread only. Stores recent levels, never raw microphone streams or a word bank. */
final class MicServer {
 private record Sample(ServerPlayer player,Object world,int level,boolean words,long tick){}
 private record Quiet(ServerPlayer player,Object world,MicrophonePolicy.Silence state){}
 private record Pending(ServerPlayer viewer,ServerPlayer donor,Object world,UUID projection,long deadline){}
 private record Playing(ServerPlayer viewer,ServerPlayer donor,Object world,long end){}
 private static final Map<UUID,Sample> samples=new HashMap<>();
 private static final Map<UUID,Quiet> quiet=new HashMap<>();
 private static final Map<UUID,Integer> undergroundSeconds=new HashMap<>();
 private static final Map<UUID,Long> cooldown=new HashMap<>();
 private static final Map<UUID,Pending> pending=new HashMap<>();
 private static final Map<UUID,Playing> playing=new HashMap<>();
 private static long clock;
 static void report(ServerPlayer p,int level,boolean words){
  if(level< -1||level>100)return;
  UUID id=p.getUUID();
  if(level==-1){forget(id);return;}
  if(!eligible(p))return;
  var old=samples.get(id);
  if(old!=null&&old.player()==p&&old.world()==p.level()&&clock-old.tick()<3){
   // A withdrawal of word-sharing consent is never rate-limited.
   if(old.words()&&!words){samples.put(id,new Sample(p,p.level(),old.level(),false,old.tick()));stopFor(id);}
   return;
  }
  samples.put(id,new Sample(p,p.level(),level,words,clock));
  if(!words&&old!=null&&old.words())stopFor(id);
 }
 private static boolean eligible(ServerPlayer p){return p.isAlive()&&!p.isRemoved()&&!p.isCreative()&&!p.isSpectator()&&!p.isSleeping();}
 private static Sample sample(ServerPlayer p){
  var s=samples.get(p.getUUID());
  return s!=null&&s.player()==p&&s.world()==p.level()&&eligible(p)&&MicrophonePolicy.fresh(clock,s.tick())?s:null;
 }
 private static boolean words(ServerPlayer p){var s=sample(p);return s!=null&&s.words();}
 static boolean heard(ServerPlayer p,double distance){var s=sample(p);return s!=null&&MicrophonePolicy.heard(s.level(),distance);}
 static boolean busy(ServerPlayer p){return quiet.containsKey(p.getUUID());}
 static void observe(ServerPlayer p,boolean underground,boolean blocked){observe(p,underground,blocked,1);}
 static void observe(ServerPlayer p,boolean underground,boolean blocked,int speed){
  UUID id=p.getUUID();
  if(!underground||sample(p)==null){undergroundSeconds.remove(id);return;}
  if(blocked||busy(p)||clock<cooldown.getOrDefault(id,0L))return;
  int elapsed=undergroundSeconds.merge(id,speed,Integer::sum);
  if(elapsed>=90){
   undergroundSeconds.remove(id);cooldown.put(id,clock+6000/speed);
   startQuiet(p);
  }
 }
 static boolean startQuiet(ServerPlayer p){
  if(sample(p)==null||busy(p))return false;
  quiet.put(p.getUUID(),new Quiet(p,p.level(),MicrophonePolicy.Silence.start()));
  cue(p,"event.unwritten.mic.quiet_start");
  Apparitions.soundBehind(p,SoundEvents.AMBIENT_CAVE.value(),.55f,.65f);
  return true;
 }
 static void tick(List<ServerPlayer> players,ChaseEncounter chases){
  clock++;
  samples.entrySet().removeIf(e->!players.contains(e.getValue().player())||sample(e.getValue().player())==null);
  cooldown.entrySet().removeIf(e->clock>=e.getValue());
  undergroundSeconds.keySet().removeIf(id->!samples.containsKey(id));
  pending.entrySet().removeIf(e->{var q=e.getValue();return clock>q.deadline()||!valid(q.viewer(),q.donor(),q.world());});
  for(var entry:List.copyOf(playing.entrySet())){
   var q=entry.getValue();
   if(clock>=q.end()||!valid(q.viewer(),q.donor(),q.world()))cancel(entry.getKey());
  }
  var it=quiet.entrySet().iterator();
  while(it.hasNext()){
   var entry=it.next();var q=entry.getValue();var p=q.player();var s=sample(p);
   boolean available=players.contains(p)&&s!=null&&q.world()==p.level()&&!chases.hasChase(p);
   var step=q.state().tick(available,s==null?-1:s.tick(),s==null?0:s.level());
   switch(step.outcome()){
    case CANCEL->{it.remove();if(players.contains(p)&&eligible(p))cue(p,"event.unwritten.mic.quiet_cancel");}
    case SAFE->{it.remove();cue(p,"event.unwritten.mic.quiet_safe");}
    case CAUGHT->{it.remove();cue(p,"event.unwritten.mic.quiet_caught");if(!spawnChase(p,chases))Apparitions.soundBehind(p,SoundEvents.PLAYER_BREATH,1f,.6f);}
    case WARNING->{cue(p,"event.unwritten.mic.quiet_warning");Apparitions.soundBehind(p,SoundEvents.GRASS_STEP,.6f,.7f);entry.setValue(new Quiet(p,q.world(),step.state()));}
    case WAIT->entry.setValue(new Quiet(p,q.world(),step.state()));
   }
  }
 }
 private static boolean spawnChase(ServerPlayer p,ChaseEncounter chases){
  double yaw=Math.toRadians(p.getYRot());
  for(int i=0;i<20;i++){
   double a=yaw+(p.getRandom().nextDouble()-.5)*Math.PI*1.6;
   double r=5+p.getRandom().nextDouble()*5;
   int x=(int)Math.floor(p.getX()+Math.sin(a)*r),z=(int)Math.floor(p.getZ()-Math.cos(a)*r);
   for(int dy:new int[]{0,-1,1,-2,2})
    if(chases.start(p,Vec3.atBottomCenterOf(new BlockPos(x,p.blockPosition().getY()+dy,z))))return true;
  }
  return false;
 }
 private static void cue(ServerPlayer p,String key){p.sendSystemMessage(Component.translatable(key).withStyle(ChatFormatting.GRAY,ChatFormatting.ITALIC));}
 private static boolean valid(ServerPlayer viewer,ServerPlayer donor,Object world){
  return viewer!=donor&&viewer.level()==world&&donor.level()==world&&words(viewer)&&words(donor);
 }
 static void speak(ServerPlayer viewer,ServerPlayer donor,UUID projection,VoiceWordBank.Context context){
  if(!valid(viewer,donor,viewer.level())||playing.containsKey(projection)
      ||pending.values().stream().anyMatch(q->q.projection().equals(projection)||q.donor()==donor))return;
  UUID request=UUID.randomUUID();
  pending.put(request,new Pending(viewer,donor,viewer.level(),projection,clock+40));
  PacketDistributor.sendToPlayer(donor,new MicPackets.Request(request,context.ordinal()));
 }
 static void response(ServerPlayer donor,UUID request,byte[] audio){
  var q=pending.get(request);
  if(q==null||q.donor()!=donor)return;
  pending.remove(request);
  if(clock>q.deadline()||!valid(q.viewer(),donor,q.world())||MicAudio.samples(audio)==0)return;
  playing.put(q.projection(),new Playing(q.viewer(),donor,q.world(),clock+(MicAudio.samples(audio)*20L+MicAudio.RATE-1)/MicAudio.RATE+10));
  PacketDistributor.sendToPlayer(q.viewer(),new MicPackets.Playback(q.projection(),audio));
 }
 static void cancel(UUID projection){
  pending.values().removeIf(q->q.projection().equals(projection));
  var q=playing.remove(projection);
  if(q!=null&&!q.viewer().isRemoved()&&q.viewer().connection!=null)
   PacketDistributor.sendToPlayer(q.viewer(),new MicPackets.Playback(projection,new byte[0]));
 }
 private static void stopFor(UUID id){
  pending.values().removeIf(q->q.viewer().getUUID().equals(id)||q.donor().getUUID().equals(id));
  for(var e:List.copyOf(playing.entrySet()))
   if(e.getValue().viewer().getUUID().equals(id)||e.getValue().donor().getUUID().equals(id))cancel(e.getKey());
 }
 static void forget(UUID id){samples.remove(id);undergroundSeconds.remove(id);stopFor(id);}
 static void clear(){samples.clear();quiet.clear();undergroundSeconds.clear();cooldown.clear();pending.clear();playing.clear();clock=0;}
 private MicServer(){}
}
