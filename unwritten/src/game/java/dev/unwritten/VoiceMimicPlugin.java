package dev.unwritten;

import de.maxhenkel.voicechat.api.*;
import de.maxhenkel.voicechat.api.audiochannel.*;
import de.maxhenkel.voicechat.api.events.*;
import de.maxhenkel.voicechat.api.opus.OpusDecoder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import com.mojang.logging.LogUtils;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Optional Simple Voice Chat adapter. Recording and playback require both players' opt-in. */
@ForgeVoicechatPlugin
public final class VoiceMimicPlugin implements VoicechatPlugin,VoiceHooks.Backend {
 private static final long SILENCE_NS=650_000_000L;
 private static final int MIN_SAMPLES=VoiceWordBank.RATE/3;
 private final Map<UUID,Session> sessions=new ConcurrentHashMap<>();
 private final Map<UUID,Playing> playing=new ConcurrentHashMap<>();
 private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,30,TimeUnit.SECONDS,
     new ArrayBlockingQueue<>(4),r->{Thread t=new Thread(r,"Unwritten-local-voice");t.setDaemon(true);return t;});
 private volatile VoicechatServerApi api;
 private boolean warned;
 private static final class Session{
  final VoiceWordBank bank=new VoiceWordBank();
  final short[] capture=new short[VoiceWordBank.MAX_UTTERANCE];
  int length; long lastPacket; OpusDecoder decoder; volatile Process process; volatile boolean live=true;
 }
 private record Playing(UUID donor,UUID viewer,LocationalAudioChannel channel,AudioPlayer player,short[] pcm,AtomicBoolean live){}
 @Override public String getPluginId(){return "unwritten_voice";}
 @Override public void initialize(VoicechatApi ignored){VoiceHooks.install(this);worker.allowCoreThreadTimeOut(true);}
 @Override public void registerEvents(EventRegistration registration){
  registration.registerEvent(VoicechatServerStartedEvent.class,e->{clear();api=e.getVoicechat();});
  registration.registerEvent(VoicechatServerStoppedEvent.class,e->{clear();api=null;});
  registration.registerEvent(PlayerDisconnectedEvent.class,e->consent(e.getPlayerUuid(),false));
  registration.registerEvent(MicrophonePacketEvent.class,this::microphone);
 }
 @Override public boolean ready(){return api!=null&&LocalVoiceRecognition.configured();}
 @Override public boolean consented(UUID id){return sessions.containsKey(id);}
 @Override public int words(UUID id){Session s=sessions.get(id);return s==null?0:s.bank.size();}
 @Override public synchronized void consent(UUID id,boolean yes){
  if(yes){if(ready()&&sessions.size()<16)sessions.computeIfAbsent(id,k->new Session());return;}
  Session s=sessions.remove(id);
  if(s!=null){
   s.live=false;
   if(s.process!=null)s.process.destroyForcibly();
   worker.getQueue().removeIf(r->{if(r instanceof RecognitionJob j&&j.session==s){j.wipe();return true;}return false;});
   s.bank.clear();Arrays.fill(s.capture,(short)0);s.length=0;
   if(s.decoder!=null){s.decoder.close();s.decoder=null;}
  }
  for(var entry:playing.entrySet())if(entry.getValue().donor().equals(id)||entry.getValue().viewer().equals(id))cancel(entry.getKey());
  if(sessions.size()<2)for(Session other:sessions.values()){
   Arrays.fill(other.capture,(short)0);other.length=0;other.lastPacket=0;
  }
 }
 private synchronized void microphone(MicrophonePacketEvent event){
  var sender=event.getSenderConnection();
  if(sender==null||sender.isMuted()||sender.isDisabled()||sender.isForceMuted()||sender.isForceDisabled()||sender.isInGroup()||sessions.size()<2||!ready())return;
  Session s=sessions.get(sender.getPlayer().getUuid());
  if(s==null||!s.live)return;
  byte[] opus=event.getPacket().getOpusEncodedData();
  if(opus==null||opus.length==0||opus.length>4096)return;
  try{
   long now=System.nanoTime();
   if(s.length>0&&now-s.lastPacket>SILENCE_NS)submit(s);
   if(s.decoder==null||s.decoder.isClosed())s.decoder=event.getVoicechat().createDecoder();
   short[] pcm=s.decoder.decode(opus);
   if(pcm==null||pcm.length==0||pcm.length>5760)return;
   if(s.length+pcm.length>s.capture.length)submit(s);
   System.arraycopy(pcm,0,s.capture,s.length,pcm.length);s.length+=pcm.length;s.lastPacket=now;
   Arrays.fill(pcm,(short)0);
   if(s.length==s.capture.length)submit(s);
  }catch(RuntimeException|LinkageError e){s.length=0;Arrays.fill(s.capture,(short)0);}
 }
 private void submit(Session s){
  if(s.length>=MIN_SAMPLES&&s.live){
   RecognitionJob job=new RecognitionJob(s,Arrays.copyOf(s.capture,s.length));
   try{worker.execute(job);}catch(RejectedExecutionException e){job.wipe();}
  }
  Arrays.fill(s.capture,0,s.length,(short)0);s.length=0;
 }
 private final class RecognitionJob implements Runnable{
  final Session session; final short[] pcm;
  RecognitionJob(Session session,short[] pcm){this.session=session;this.pcm=pcm;}
  void wipe(){Arrays.fill(pcm,(short)0);}
  @Override public void run(){
   try{
    if(!session.live||sessions.size()<2)return;
    var words=LocalVoiceRecognition.recognize(pcm,p->{
     session.process=p;
     if(!session.live)p.destroyForcibly();
    });
    synchronized(VoiceMimicPlugin.this){if(session.live&&sessions.size()>=2)session.bank.learn(pcm,words);}
   }catch(Exception|LinkageError e){
    synchronized(VoiceMimicPlugin.this){
     if(!warned){warned=true;LogUtils.getLogger().warn("Unwritten voice recognition unavailable; check local Vosk installation and model path");}
    }
   }finally{session.process=null;wipe();}
  }
 }
 @Override public synchronized void tick(){
  long now=System.nanoTime();
  for(Session s:sessions.values())if(s.length>0&&now-s.lastPacket>SILENCE_NS)submit(s);
  for(var e:playing.entrySet())if(e.getValue().player().isStopped())cancel(e.getKey());
 }
 @Override public synchronized void speak(ServerPlayer viewer,UUID donor,UUID projection,Vec3 at,VoiceWordBank.Context context){
  UUID receiver=viewer.getUUID();var service=api;
  if(service==null||receiver.equals(donor)||playing.containsKey(projection)||!consented(receiver)||!consented(donor))return;
  var connection=service.getConnectionOf(receiver);
  if(connection==null||!connection.isConnected()||connection.isDisabled()||connection.isForceDisabled())return;
  Session source=sessions.get(donor);if(source==null)return;
  var phrase=source.bank.compose(context,ThreadLocalRandom.current());if(phrase.isEmpty())return;
  short[] audio=phrase.get().pcm();
  try{
   var channel=service.createLocationalAudioChannel(projection,service.fromServerLevel(viewer.level()),service.createPosition(at.x,at.y+1.5,at.z));
   if(channel==null){Arrays.fill(audio,(short)0);return;}
   channel.setDistance(18);
   var active=new AtomicBoolean(true);
   channel.setFilter(p->active.get()&&receiver.equals(p.getUuid())&&consented(receiver)&&consented(donor));
   var player=service.createAudioPlayer(channel,service.createEncoder(),audio);
   var entry=new Playing(donor,receiver,channel,player,audio,active);
   playing.put(projection,entry);
   player.setOnStopped(()->{playing.remove(projection,entry);active.set(false);Arrays.fill(audio,(short)0);});
   player.startPlaying();
  }catch(RuntimeException|LinkageError e){Arrays.fill(audio,(short)0);cancel(projection);}
 }
 @Override public synchronized void move(UUID projection,Vec3 at){
  var p=playing.get(projection);var service=api;
  if(p!=null&&service!=null)p.channel().updateLocation(service.createPosition(at.x,at.y+1.5,at.z));
 }
 @Override public synchronized void cancel(UUID projection){
  var p=playing.remove(projection);if(p==null)return;
  p.live().set(false);p.player().stopPlaying();Arrays.fill(p.pcm(),(short)0);
 }
 @Override public synchronized void clear(){
  for(UUID id:List.copyOf(sessions.keySet()))consent(id,false);
  for(UUID id:List.copyOf(playing.keySet()))cancel(id);
  warned=false;
 }
}
