package dev.unwritten;
/** Bounded adaptation of the original 64-block chase and last-seen tracking. */
public final class ChasePolicy {
 public static final int MAX_AGE=600, LOST_LIMIT=100;
 public enum Mode { PURSUIT, TRACK_SOUND, LAST_KNOWN, SEARCH }
 public record Offset(int x,int z){}
 /** Only movement within the local audible radius reveals an occluded target. */
 public static boolean hears(boolean sneaking,boolean sprinting,double movementSquared,double distanceSquared){
  if(sneaking||!Double.isFinite(movementSquared)||!Double.isFinite(distanceSquared)||distanceSquared<0||movementSquared<.0025)return false;
  return distanceSquared<=(sprinting?144:25);
 }
 public static Mode mode(boolean visible,boolean heard,int lost){
  if(visible)return Mode.PURSUIT;
  if(heard)return Mode.TRACK_SOUND;
  return lost<35?Mode.LAST_KNOWN:Mode.SEARCH;
 }
 public static Offset searchOffset(int lost,int salt){
  if(lost<35)return new Offset(0,0);
  int phase=Math.floorMod((lost-35)/15+salt,4);
  return switch(phase){case 0->new Offset(4,0);case 1->new Offset(0,4);case 2->new Offset(-4,0);default->new Offset(0,-4);};
 }
 public static boolean ends(int age,int lost,double distanceSquared,boolean eligible,boolean sameWorld){
  return !eligible||!sameWorld||age>=MAX_AGE||lost>=LOST_LIMIT||!Double.isFinite(distanceSquared)||distanceSquared>64*64;
 }
 private ChasePolicy(){}
}
