package dev.unwritten;

/** Pure microphone amplitude and silence-event rules. No audio leaves this policy. */
public final class MicrophonePolicy {
 public static final int LOUD=60, REPORT_TICKS=5, STALE_TICKS=30;
 public static final int GRACE_TICKS=60, QUIET_TICKS=400, REQUIRED_LOUD=3;
 public static double dbfs(short[] samples,int count){
  if(count<=0||count>samples.length)return -90;
  double sum=0,squares=0;
  for(int i=0;i<count;i++){double v=samples[i]/32768.0;sum+=v;squares+=v*v;}
  double rms=Math.sqrt(Math.max(0,squares/count-Math.pow(sum/count,2)));
  return Math.max(-90,20*Math.log10(Math.max(rms,0.0000316228)));
 }
 public static double threshold(double ambient,int sensitivity){
  // Sensitivity 50 is normal. Higher sensitivity lowers the noise threshold.
  return Math.max(-58,Math.min(-8,Math.max(-42,ambient+15)-(Math.max(1,Math.min(100,sensitivity))-50)*.3));
 }
 public static int level(double db,double threshold){
  if(!Double.isFinite(db)||!Double.isFinite(threshold))return 0;
  return (int)Math.round(Math.max(0,Math.min(100,LOUD+2.5*(db-threshold))));
 }
 public static boolean fresh(long tick,long last){return tick>=last&&tick-last<=STALE_TICKS;}
 public static boolean heard(int level,double distanceSquared){
  return level>=LOUD&&Double.isFinite(distanceSquared)&&distanceSquared>=0&&distanceSquared<=18*18;
 }
 public enum Outcome { WAIT, WARNING, CAUGHT, SAFE, CANCEL }
 public record Silence(int age,int loudCount,long lastSample){
  public static Silence start(){return new Silence(0,0,-1);}
  public Step tick(boolean available,long sample,int level){
   if(!available)return new Step(this,Outcome.CANCEL);
   int nextAge=age+1,count=loudCount;long last=lastSample;
   if(nextAge<=GRACE_TICKS)return new Step(new Silence(nextAge,0,sample),Outcome.WAIT);
   if(sample!=last){
    last=sample;
    count=level>=LOUD?Math.min(REQUIRED_LOUD,count+1):Math.max(0,count-1);
    if(count>=REQUIRED_LOUD)return new Step(new Silence(nextAge,count,last),Outcome.CAUGHT);
    if(count==1&&level>=LOUD&&loudCount==0)return new Step(new Silence(nextAge,count,last),Outcome.WARNING);
   }
   return new Step(new Silence(nextAge,count,last),nextAge>=GRACE_TICKS+QUIET_TICKS?Outcome.SAFE:Outcome.WAIT);
  }
 }
 public record Step(Silence state,Outcome outcome){}
 private MicrophonePolicy(){}
}
