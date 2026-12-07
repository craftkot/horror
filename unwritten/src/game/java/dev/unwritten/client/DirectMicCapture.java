package dev.unwritten.client;

import dev.unwritten.*;
import javax.sound.sampled.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Opt-in local capture. Neither background audio nor raw speech is streamed to the server. */
final class DirectMicCapture implements AutoCloseable {
 private static final int FRAME=960, CALIBRATION=100;
 private final boolean words;
 private final VoiceWordBank bank=new VoiceWordBank();
 private final AtomicBoolean live=new AtomicBoolean(true);
 private final ThreadPoolExecutor recognizer=new ThreadPoolExecutor(1,1,20,TimeUnit.SECONDS,
  new ArrayBlockingQueue<>(1),r->{Thread t=new Thread(r,"Unwritten-voice-recognition");t.setDaemon(true);return t;});
 private final Consumer<Boolean> result;
 private volatile TargetDataLine line;
 private volatile Process process;
 private volatile long lastFrame;
 private volatile boolean calibrated;
 private volatile int level;
 private volatile long sampleSequence;
 private volatile int sensitivity;
 private volatile double threshold=-42;
 private final Thread reader;
 DirectMicCapture(boolean words,int sensitivity,Consumer<Boolean> result){
  this.words=words;this.sensitivity=sensitivity;this.result=result;
  recognizer.allowCoreThreadTimeOut(true);
  reader=new Thread(this::read,"Unwritten-microphone");reader.setDaemon(true);reader.start();
 }
 boolean running(){return live.get();}
 boolean available(){return running()&&calibrated&&System.nanoTime()-lastFrame<1_000_000_000L;}
 boolean words(){return words;}
 int level(){return level;}
 long sampleSequence(){return sampleSequence;}
 int wordCount(){return bank.size();}
 void sensitivity(int value){sensitivity=value;}
 byte[] phrase(VoiceWordBank.Context context){
  if(!available()||!words)return new byte[0];
  var phrase=bank.compose(context,ThreadLocalRandom.current());
  if(phrase.isEmpty())return new byte[0];
  short[] pcm=phrase.get().pcm();
  try{return MicAudio.encode(pcm);}finally{Arrays.fill(pcm,(short)0);}
 }
 private void read(){
  byte[] bytes=new byte[FRAME*2];short[] frame=new short[FRAME];
  short[] utterance=words?new short[VoiceWordBank.MAX_UTTERANCE]:null;
  int calibration=0,length=0,silentFrames=0;
  double[] ambient=new double[CALIBRATION];
  double floor=-60,peak=-90;int reportFrames=0;
  try{
   var opened=openDefault();
   int rawCount=(int)opened.getFormat().getSampleRate()/50;
   int rawBytes=rawCount*2;
   if(!live.get())return;
   opened.start();
   while(live.get()){
    int offset=0;
    while(offset<rawBytes&&live.get()){
     int n=opened.read(bytes,offset,rawBytes-offset);
     if(n<=0)throw new IllegalStateException("Microphone stopped");
     offset+=n;
    }
    if(!live.get())break;
    for(int i=0;i<FRAME;i++){
     double index=i*(double)rawCount/FRAME;
     int a=(int)index,b=Math.min(rawCount-1,a+1);
     short first=(short)((bytes[2*a]&255)|(bytes[2*a+1]<<8));
     short second=(short)((bytes[2*b]&255)|(bytes[2*b+1]<<8));
     frame[i]=(short)Math.round(first+(second-first)*(index-a));
    }
    double db=MicrophonePolicy.dbfs(frame,FRAME);lastFrame=System.nanoTime();
    if(calibration<CALIBRATION){
     ambient[calibration++]=db;
     if(calibration==CALIBRATION){
      Arrays.sort(ambient);floor=ambient[CALIBRATION/2];
      threshold=MicrophonePolicy.threshold(floor,sensitivity);calibrated=true;
      result.accept(true);
     }
     continue;
    }
    threshold=MicrophonePolicy.threshold(floor,sensitivity);
    peak=Math.max(peak,db);
    // Aggregate 100 ms so that a single very short transient cannot be counted
    // repeatedly by the game. The server requires three distinct reports.
    if(++reportFrames>=5){level=MicrophonePolicy.level(peak,threshold);sampleSequence++;peak=-90;reportFrames=0;}
    if(!words||utterance==null)continue;
    boolean speech=db>=Math.max(-55,floor+8);
    if(!speech&&length==0)continue;
    if(length+FRAME>utterance.length){submit(Arrays.copyOf(utterance,length));Arrays.fill(utterance,(short)0);length=0;silentFrames=0;}
    System.arraycopy(frame,0,utterance,length,FRAME);length+=FRAME;
    silentFrames=speech?0:silentFrames+1;
    if(silentFrames>=25||length==utterance.length){
     int useful=Math.max(0,length-Math.max(0,silentFrames-5)*FRAME);
     if(useful>=48000/3)submit(Arrays.copyOf(utterance,useful));
     Arrays.fill(utterance,0,length,(short)0);length=0;silentFrames=0;
    }
   }
  }catch(Exception|LinkageError e){
   if(live.get())result.accept(false);
  }finally{
   Arrays.fill(bytes,(byte)0);Arrays.fill(frame,(short)0);
   if(utterance!=null)Arrays.fill(utterance,(short)0);
   close();
  }
 }
 private TargetDataLine openDefault() throws LineUnavailableException {
  for(int rate:new int[]{48000,44100,16000}){
   if(!live.get())throw new LineUnavailableException("Capture cancelled");
   AudioFormat format=new AudioFormat(rate,16,1,true,false);
   TargetDataLine candidate=null;
   try{
    candidate=AudioSystem.getTargetDataLine(format);
    line=candidate;candidate.open(format,rate/50*2*8);
    return candidate;
   }catch(LineUnavailableException|IllegalArgumentException ex){
    if(candidate!=null)candidate.close();
   }
  }
  throw new LineUnavailableException("No compatible default microphone");
 }
 private void submit(short[] pcm){
  if(!live.get()){Arrays.fill(pcm,(short)0);return;}
  var job=new Job(pcm);
  try{recognizer.execute(job);}catch(RejectedExecutionException e){job.wipe();}
 }
 private final class Job implements Runnable{
  private final short[] pcm;
  Job(short[] pcm){this.pcm=pcm;}
  void wipe(){Arrays.fill(pcm,(short)0);}
  public void run(){
   try{
    if(!live.get())return;
    var recognized=LocalVoiceRecognition.recognize(pcm,p->{process=p;if(!live.get())p.destroyForcibly();});
    synchronized(DirectMicCapture.this){if(live.get())bank.learn(pcm,recognized);}
   }catch(Exception|LinkageError ignored){}
   finally{process=null;wipe();}
  }
 }
 @Override public void close(){
  boolean wasLive=live.getAndSet(false);
  calibrated=false;
  var current=line;if(current!=null){try{current.close();}catch(RuntimeException ignored){}}
  if(!wasLive)return;
  var job=process;if(job!=null)job.destroyForcibly();
  for(Runnable r:recognizer.shutdownNow())if(r instanceof Job j)j.wipe();
  synchronized(this){bank.clear();}
 }
}
