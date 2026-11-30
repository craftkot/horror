package dev.unwritten;

import java.util.List;

/** Finite, deterministic sound patterns. No repeated camera-relative teleporting sound. */
final class PresenceSequencePolicy {
 enum Kind { KNOCK, FALSE_MINING, BEHIND }
 enum Sound { KNOCK, BREAK, STEP, BREATH, HUSH }
 record Cue(int tick,Sound sound,double along,double sideways,float volume,float pitch){}
 private static final List<Cue> KNOCK=List.of(
  new Cue(0,Sound.KNOCK,0,0,.8f,.8f),new Cue(7,Sound.KNOCK,0,0,.7f,.76f),
  new Cue(35,Sound.KNOCK,0,0,.9f,.65f),new Cue(43,Sound.KNOCK,0,0,.9f,.65f),
  new Cue(51,Sound.KNOCK,0,0,.9f,.65f),new Cue(75,Sound.STEP,-2,0,.55f,.9f));
 private static final List<Cue> MINING=List.of(
  new Cue(0,Sound.KNOCK,0,0,.65f,.9f),new Cue(9,Sound.KNOCK,0,0,.65f,.9f),
  new Cue(18,Sound.BREAK,0,0,.8f,.75f),new Cue(34,Sound.KNOCK,-2,1,.75f,.8f),
  new Cue(43,Sound.KNOCK,-2,1,.75f,.8f),new Cue(52,Sound.BREAK,-2,1,.9f,.7f),
  new Cue(72,Sound.STEP,-4,1,.65f,.8f),new Cue(85,Sound.BREATH,-4,1,.55f,.6f));
 private static final List<Cue> BEHIND=List.of(
  new Cue(0,Sound.STEP,0,0,.5f,.8f),new Cue(14,Sound.STEP,-2,0,.65f,.9f),
  new Cue(28,Sound.STEP,-4,0,.75f,.9f),new Cue(45,Sound.BREATH,-5,0,.8f,.65f));
 static List<Cue> cues(Kind kind){return switch(kind){case KNOCK->KNOCK;case FALSE_MINING->MINING;case BEHIND->BEHIND;};}
 static int duration(Kind kind){return switch(kind){case KNOCK->90;case FALSE_MINING->100;case BEHIND->90;};}
 static boolean ends(Kind kind,int age,boolean eligible,boolean sameWorld,double distanceSquared){
  return !eligible||!sameWorld||age>=duration(kind)||!Double.isFinite(distanceSquared)||distanceSquared>1024;
 }
 static boolean reactsToLook(Kind kind,int age,int seen){return kind==Kind.BEHIND&&age>=14&&seen>=3;}
 static boolean eligible(Kind kind,boolean underground,boolean alone,boolean nullPresent,int stage){
  return alone&&switch(kind){case KNOCK->stage>=2;case FALSE_MINING->underground&&stage>=2;case BEHIND->nullPresent&&stage>=4;};
 }
 private PresenceSequencePolicy(){}
}
