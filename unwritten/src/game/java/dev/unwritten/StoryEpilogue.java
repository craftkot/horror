package dev.unwritten;

import java.util.*;
import java.util.function.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;

/** Optional one-time chapter after both landmarks and trials; ordinary horror continues. */
final class StoryEpilogue {
 static final int DURATION=160, RETRY_TICKS=600;
 private record Sequence(ServerPlayer player,int age){}
 private final Map<UUID,Sequence> active=new HashMap<>();
 private final Map<UUID,Integer> retry=new HashMap<>();
 private final Function<ServerPlayer,PlayerStateStore.State> state;
 private final BiConsumer<UUID,PlayerStateStore.State> save;
 StoryEpilogue(Function<ServerPlayer,PlayerStateStore.State> state,BiConsumer<UUID,PlayerStateStore.State> save){
  this.state=state;this.save=save;
 }
 boolean busy(ServerPlayer p){return active.containsKey(p.getUUID());}
 boolean start(ServerPlayer p,boolean calm){
  if(!calm||!eligible(p)||busy(p)||retry.containsKey(p.getUUID())||!state.apply(p).history().epilogueReady())return false;
  active.put(p.getUUID(),new Sequence(p,0));return true;
 }
 void tick(List<ServerPlayer> players,Predicate<ServerPlayer> interrupted){
  var online=new HashSet<UUID>();
  for(var p:players)online.add(p.getUUID());
  retry.entrySet().removeIf(e->!online.contains(e.getKey())||e.getValue()<=1);
  retry.replaceAll((id,age)->age-1);
  var it=active.entrySet().iterator();
  while(it.hasNext()){
   var e=it.next();var s=e.getValue();var p=s.player();
   if(!players.contains(p)){it.remove();continue;}
   if(!eligible(p)||interrupted.test(p)||!state.apply(p).history().epilogueReady()){
    retry.put(p.getUUID(),RETRY_TICKS);it.remove();continue;
   }
   int age=s.age()+1;
   if(age==40){
    message(p,1);Apparitions.soundBehind(p,SoundEvents.AMBIENT_CAVE.value(),.55f,.65f);
   }
   if(age==100){
    message(p,2);Apparitions.soundBehind(p,SoundEvents.PLAYER_BREATH,.5f,.7f);
   }
   if(age>=DURATION){
    var playerState=state.apply(p);
    if(playerState.history().completeEpilogue()){
     save.accept(p.getUUID(),playerState);message(p,3);
    }
    it.remove();continue;
   }
   e.setValue(new Sequence(p,age));
  }
 }
 private static boolean eligible(ServerPlayer p){
  return p.isAlive()&&!p.isRemoved()&&!p.isCreative()&&!p.isSpectator()&&!p.isSleeping()
   &&p.level().dimension().identifier().toString().equals("minecraft:overworld");
 }
 private static void message(ServerPlayer p,int line){
  p.sendSystemMessage(Component.translatable("event.unwritten.epilogue."+line).withStyle(ChatFormatting.GRAY,ChatFormatting.ITALIC));
 }
 void clear(){active.clear();retry.clear();}
}
