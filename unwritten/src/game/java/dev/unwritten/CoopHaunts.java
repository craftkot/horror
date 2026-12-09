package dev.unwritten;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;

/** Two nearby players experience a deliberately different private account of one event. */
final class CoopHaunts {
 private record Pair(ServerPlayer first,ServerPlayer second,Object world,int age,boolean revealCopy){}
 private final List<Pair> active=new ArrayList<>();
 private final Map<UUID,Integer> cooldown=new HashMap<>();
 private final Map<UUID,Integer> pairedSeconds=new HashMap<>();
 private final Set<UUID> witnessed=new HashSet<>();
 private final Set<UUID> lastViewer=new HashSet<>();
 boolean busy(ServerPlayer p){return active.stream().anyMatch(pair->pair.first()==p||pair.second()==p);}
 boolean start(ServerPlayer p,List<ServerPlayer> online,Predicate<ServerPlayer> blocked){
  return start(p,online,blocked,false);
 }
 boolean start(ServerPlayer p,List<ServerPlayer> online,Predicate<ServerPlayer> blocked,boolean revealCopy){
  if(!available(p,blocked))return false;
  var target=partner(p,online,blocked);
  if(target==null)return false;
  return begin(p,target,revealCopy);
 }
 private ServerPlayer partner(ServerPlayer p,List<ServerPlayer> online,Predicate<ServerPlayer> blocked){
  return online.stream().filter(other->other!=p&&available(other,blocked)
     &&other.level()==p.level()&&PresenceSequencePolicy.coopDistance(other.distanceToSqr(p)))
     .min(Comparator.comparingDouble(other->other.distanceToSqr(p))).orElse(null);
 }
 // Called once per second. The first available nearby pair gets an immediate
 // quiet cue, even in a lit base; later private doubles retain their spacing.
 void observe(ServerPlayer p,List<ServerPlayer> online,Predicate<ServerPlayer> blocked){
  if(!available(p,blocked)){pairedSeconds.remove(p.getUUID());return;}
  var target=partner(p,online,blocked);
  if(target==null){pairedSeconds.remove(p.getUUID());return;}
  boolean repeat=witnessed.contains(p.getUUID())&&witnessed.contains(target.getUUID());
  int elapsed=pairedSeconds.merge(p.getUUID(),1,Integer::sum);
  if(PresenceSequencePolicy.coopDue(repeat,elapsed)){
   // The server iterates players in a stable order. Explicitly rotate the
   // witness so that the host does not always receive the private double.
   if(lastViewer.contains(p.getUUID())&&!lastViewer.contains(target.getUUID()))begin(target,p,repeat);
   else begin(p,target,repeat);
  }
 }
 private boolean begin(ServerPlayer p,ServerPlayer target,boolean revealCopy){
  pairedSeconds.remove(p.getUUID());pairedSeconds.remove(target.getUUID());
  witnessed.add(p.getUUID());witnessed.add(target.getUUID());
  lastViewer.add(p.getUUID());lastViewer.remove(target.getUUID());
  active.add(new Pair(p,target,p.level(),0,revealCopy));
  cooldown.put(p.getUUID(),PresenceSequencePolicy.COOP_COOLDOWN);
  cooldown.put(target.getUUID(),PresenceSequencePolicy.COOP_COOLDOWN);
  return true;
 }
 private boolean available(ServerPlayer p,Predicate<ServerPlayer> blocked){
  return eligible(p)&&!busy(p)&&!cooldown.containsKey(p.getUUID())&&!blocked.test(p);
 }
 private static boolean eligible(ServerPlayer p){return p.isAlive()&&!p.isRemoved()&&!p.isCreative()&&!p.isSpectator()&&!p.isSleeping();}
 void tick(List<ServerPlayer> online,Predicate<ServerPlayer> blocked){
  tick(online,blocked,null);
 }
 void tick(List<ServerPlayer> online,Predicate<ServerPlayer> blocked,MimicEncounter mimics){
  pairedSeconds.keySet().removeIf(id->online.stream().noneMatch(p->p.getUUID().equals(id)&&eligible(p)));
  cooldown.replaceAll((id,left)->left-1);
  cooldown.entrySet().removeIf(e->e.getValue()<=0||online.stream().noneMatch(p->p.getUUID().equals(e.getKey())));
  var it=active.listIterator();
  while(it.hasNext()){
   var pair=it.next();var a=pair.first();var b=pair.second();
   if(!online.contains(a)||!online.contains(b)||!eligible(a)||!eligible(b)
      ||a.level()!=pair.world()||b.level()!=pair.world()||blocked.test(a)||blocked.test(b)
      ||!PresenceSequencePolicy.coopDistance(a.distanceToSqr(b))||pair.age()>=PresenceSequencePolicy.COOP_DURATION){
    it.remove();continue;
   }
   if(pair.age()==0){
    Apparitions.soundBehind(a,SoundEvents.GRASS_STEP,.75f,.75f);
    Apparitions.soundBehind(b,SoundEvents.PLAYER_BREATH,.55f,.65f);
   }
   if(pair.age()==40){
    message(a,"event.unwritten.coop.footsteps");
    message(b,"event.unwritten.coop.breath");
   }
   if(pair.age()==100){
    Apparitions.soundBehind(a,SoundEvents.AMBIENT_CAVE.value(),.5f,.8f);
    Apparitions.soundBehind(b,SoundEvents.AMBIENT_CAVE.value(),.5f,.8f);
    message(a,"event.unwritten.coop.end");message(b,"event.unwritten.coop.end");
    if(pair.revealCopy()&&mimics!=null){
     // Only A receives the synthetic double of B, not the actual player.
     if(mimics.startCopy(a,UUID.randomUUID(),b)){
      // The impersonated partner never receives this private, fabricated whisper.
      String key="event.unwritten.coop.double."+a.getRandom().nextInt(5);
      a.sendSystemMessage(Component.translatable("commands.message.display.incoming",
          Component.literal(b.getGameProfile().name()),Component.translatable(key))
          .withStyle(ChatFormatting.GRAY,ChatFormatting.ITALIC));
     }
     it.remove();continue;
    }
   }
   it.set(new Pair(a,b,pair.world(),pair.age()+1,pair.revealCopy()));
  }
 }
 private static void message(ServerPlayer p,String key){p.sendSystemMessage(Component.translatable(key).withStyle(ChatFormatting.GRAY,ChatFormatting.ITALIC));}
 void clear(){active.clear();cooldown.clear();pairedSeconds.clear();witnessed.clear();lastViewer.clear();}
}
