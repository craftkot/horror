package dev.unwritten.client;

import dev.unwritten.*;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import java.util.*;

@EventBusSubscriber(modid="unwritten",value=Dist.CLIENT)
public final class DirectMicClient {
 private static DirectMicCapture capture;
 private static ClientPacketListener session;
 private static int sensitivity=50,ticks;
 private static long epoch,lastSequence;
 private static boolean reported;
 private static final Map<UUID,MicPlayback> playing=new HashMap<>();
 private static boolean supported(ClientPacketListener connection){return connection!=null&&net.neoforged.neoforge.network.registration.NetworkRegistry.hasChannel(connection,MicPackets.State.TYPE.id());}
 private static void send(int level,boolean words){if(supported(Minecraft.getInstance().getConnection()))ClientPacketDistributor.sendToServer(new MicPackets.State(level,words));}
 private static void notice(String key,Object... args){
  var p=Minecraft.getInstance().player;if(p!=null)p.sendSystemMessage(Component.translatable(key,args));
 }
 private static void stop(boolean inform){
  epoch++;if(capture!=null){capture.close();capture=null;}
  playing.values().forEach(MicPlayback::close);playing.clear();
  if(inform&&session!=null&&Minecraft.getInstance().getConnection()==session&&reported)send(-1,false);
  reported=false;session=null;lastSequence=0;
 }
 private static int enable(boolean words){
  var mc=Minecraft.getInstance();var connection=mc.getConnection();
  if(connection==null||mc.level==null||mc.player==null)return 0;
  if(!supported(connection)){notice("event.unwritten.mic.unsupported");return 0;}
  if(words&&!LocalVoiceRecognition.configured()){notice("event.unwritten.mic.vosk_missing");return 0;}
  stop(true);session=connection;long generation=epoch;
  notice(words?"event.unwritten.mic.words_start":"event.unwritten.mic.calibrate");
  capture=new DirectMicCapture(words,sensitivity,ok->mc.execute(()->{
   if(generation!=epoch||session!=mc.getConnection())return;
   if(ok)notice("event.unwritten.mic.ready");
   else{notice("event.unwritten.mic.failed");stop(true);}
  }));
  return 1;
 }
 @SubscribeEvent public static void commands(RegisterClientCommandsEvent event){
  event.getDispatcher().register(Commands.literal("unwrittenmic")
   .then(Commands.literal("on").executes(c->enable(false)))
   .then(Commands.literal("words").executes(c->enable(true)))
   .then(Commands.literal("off").executes(c->{stop(true);notice("event.unwritten.mic.off");return 1;}))
   .then(Commands.literal("status").executes(c->{
    var a=capture;
    if(a==null)notice("event.unwritten.mic.off");
    else notice("event.unwritten.mic.status",a.level(),sensitivity,a.wordCount());
    return 1;
   }))
   .then(Commands.literal("sensitivity").then(Commands.argument("value",IntegerArgumentType.integer(1,100)).executes(c->{
    sensitivity=IntegerArgumentType.getInteger(c,"value");
    if(capture!=null)capture.sensitivity(sensitivity);
    notice("event.unwritten.mic.sensitivity",sensitivity);return 1;
   }))));
 }
 @SubscribeEvent public static void register(RegisterClientPayloadHandlersEvent event){
  event.register(MicPackets.Request.TYPE,(payload,context)->{
   var a=capture;byte[] audio=new byte[0];
   if(a!=null&&a.available()&&a.words()&&session==Minecraft.getInstance().getConnection()
      &&payload.context()<VoiceWordBank.Context.values().length){
    audio=a.phrase(VoiceWordBank.Context.values()[payload.context()]);
   }
   ClientPacketDistributor.sendToServer(new MicPackets.Phrase(payload.request(),audio));
  });
  event.register(MicPackets.Playback.TYPE,(payload,context)->{
   var prior=playing.remove(payload.projection());if(prior!=null)prior.close();
   var a=capture;
   if(a==null||!a.available()||!a.words()||MicAudio.samples(payload.audio())==0||playing.size()>=2)return;
   var audio=new MicPlayback(payload.audio());
   if(!position(payload.projection(),audio)){audio.close();return;}
   playing.put(payload.projection(),audio);audio.start();
  });
 }
 private static boolean position(UUID id,MicPlayback audio){
  var mc=Minecraft.getInstance();
  if(mc.level==null||mc.player==null||id.equals(mc.player.getUUID()))return false;
  var mimic=mc.level.players().stream().filter(p->id.equals(p.getUUID())).findFirst().orElse(null);
  if(mimic==null)return false;
  double dx=mimic.getX()-mc.player.getX(),dz=mimic.getZ()-mc.player.getZ();
  double horizontal=Math.hypot(dx,dz),distance=Math.sqrt(mimic.distanceToSqr(mc.player));
  double yaw=Math.toRadians(mc.player.getYRot());
  double pan=horizontal<.01?0:(-Math.cos(yaw)*dx-Math.sin(yaw)*dz)/horizontal;
  audio.position(distance,pan);return distance<=20;
 }
 @SubscribeEvent public static void tick(ClientTickEvent.Post event){
  var mc=Minecraft.getInstance();
  if(session!=null&&(mc.getConnection()!=session||mc.player==null||mc.level==null)){stop(false);return;}
  var a=capture;
  if(a==null)return;
  if(!a.running()){stop(true);return;}
  if(++ticks%MicrophonePolicy.REPORT_TICKS==0){
   if(a.available()){
    long sequence=a.sampleSequence();
    if(sequence!=lastSequence){lastSequence=sequence;send(a.level(),a.words());reported=true;}
   }else if(reported){send(-1,false);reported=false;}
  }
  var it=playing.entrySet().iterator();
  while(it.hasNext()){
   var e=it.next();
   if(!e.getValue().running()||!a.available()||!position(e.getKey(),e.getValue())){e.getValue().close();it.remove();}
  }
 }
 private DirectMicClient(){}
}
