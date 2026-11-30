package dev.unwritten;
import java.util.random.RandomGenerator;
public final class MimicPolicy {
 public record Pattern(int offset,boolean xAxis,int duration){
  public Pattern{if(Math.abs((long)offset)<3||Math.abs((long)offset)>5||duration<300||duration>400)throw new IllegalArgumentException("Invalid mimic pattern");}
  public double x(double base){return base+(xAxis?offset:0);}
  public double z(double base){return base+(xAxis?0:offset);}
 }
 public static Pattern choose(RandomGenerator rng){
  int offset=3+rng.nextInt(3);
  return new Pattern(rng.nextBoolean()?offset:-offset,rng.nextBoolean(),300+rng.nextInt(101));
 }
 public enum Phase { OBSERVE, APPROACH, MIRROR }
 public static final int OBSERVE_TICKS=60, APPROACH_LIMIT=180, MAX_BLOCKED=40;
 public static final double APPROACH_STEP=.30;
 public static boolean visibleRange(Phase phase,double distanceSquared){
  if(!Double.isFinite(distanceSquared)||distanceSquared<0)return false;
  return phase==Phase.MIRROR?inRange(distanceSquared):distanceSquared<=24*24;
 }
 public static Phase advance(Phase phase,int age,boolean reached){
  if(phase==Phase.OBSERVE&&age>=OBSERVE_TICKS)return Phase.APPROACH;
  if(phase==Phase.APPROACH&&reached)return Phase.MIRROR;
  return phase;
 }
 public static boolean abandoned(Phase phase,int age,int blocked){
  return phase==Phase.APPROACH&&(age>=APPROACH_LIMIT||blocked>=MAX_BLOCKED);
 }
 public static boolean reveal(Phase phase,int age,int duration){
  return phase==Phase.MIRROR&&age>=duration;
 }
 public static float yaw(float yaw){return (yaw+180f)%360f;}
 public static float pitch(float pitch){return -pitch;}
 public static boolean inRange(double distanceSquared){return distanceSquared>=0&&distanceSquared<=32;}
 private MimicPolicy(){}
}
