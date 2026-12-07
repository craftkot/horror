package dev.unwritten;
import java.util.Arrays;
public final class MicrophonePolicyTest {
 public static void main(String[] args){
  short[] pcm=new short[48000];
  check(MicrophonePolicy.dbfs(pcm,pcm.length)<=-80,"silence");
  Arrays.fill(pcm,(short)12000);
  check(MicrophonePolicy.dbfs(pcm,pcm.length)<=-80,"DC offset not speech");
  for(int i=0;i<pcm.length;i++)pcm[i]=(short)(10000*Math.sin(i*2*Math.PI*440/48000));
  double db=MicrophonePolicy.dbfs(pcm,pcm.length);
  check(db>-14&&db<-12,"RMS");
  double threshold=MicrophonePolicy.threshold(-60,50);
  check(MicrophonePolicy.level(-60,threshold)<MicrophonePolicy.LOUD&&MicrophonePolicy.level(db,threshold)>=MicrophonePolicy.LOUD,"calibrated loudness");
  check(MicrophonePolicy.threshold(-60,90)<threshold,"sensitivity");
  check(!MicrophonePolicy.fresh(31,0)&&MicrophonePolicy.fresh(30,0),"stale reports");
  check(MicrophonePolicy.heard(80,324)&&!MicrophonePolicy.heard(80,325)&&!MicrophonePolicy.heard(10,1),"audible radius");
  var silence=MicrophonePolicy.Silence.start();
  for(int i=0;i<60;i++){var step=silence.tick(true,i/5,100);check(step.outcome()==MicrophonePolicy.Outcome.WAIT,"grace");silence=step.state();}
  var step=silence.tick(true,100,100);check(step.outcome()==MicrophonePolicy.Outcome.WARNING,"first loud sample warns");silence=step.state();
  for(int i=0;i<4;i++){step=silence.tick(true,100,100);check(step.outcome()==MicrophonePolicy.Outcome.WAIT,"same sample cannot be counted twice");silence=step.state();}
  silence=silence.tick(true,101,100).state();
  check(silence.tick(true,102,100).outcome()==MicrophonePolicy.Outcome.CAUGHT,"three loud reports");
  check(silence.tick(false,102,0).outcome()==MicrophonePolicy.Outcome.CANCEL,"opt-out cancels");
  silence=MicrophonePolicy.Silence.start();
  for(int i=0;i<459;i++)silence=silence.tick(true,i,0).state();
  check(silence.tick(true,460,0).outcome()==MicrophonePolicy.Outcome.SAFE,"silence survives");
  byte[] coded=MicAudio.encode(pcm);short[] decoded=MicAudio.decode(coded);
  check(coded.length==8004&&decoded.length==16000,"bounded downsampled audio");
  double sum=0,err=0;
  for(int i=100;i<decoded.length;i++){double original=(pcm[i*3]+pcm[i*3+1]+pcm[i*3+2])/3.0;sum+=original*original;err+=Math.pow(decoded[i]-original,2);}
  check(err/sum<.08,"ADPCM quality");
  check(MicAudio.samples(new byte[]{127,0,0,0,0})==0&&MicAudio.decode(new byte[30001]).length==0,"reject malformed audio");
  check(MicAudio.encode(new short[(MicAudio.MAX_SAMPLES+1)*3]).length==0,"reject oversized audio");
  System.out.println("MicrophonePolicyTest OK");
 }
 private static void check(boolean yes,String label){if(!yes)throw new AssertionError(label);}
}
