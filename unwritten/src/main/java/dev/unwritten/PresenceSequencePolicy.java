package dev.unwritten;

import java.util.List;

/** Finite, deterministic sound patterns. No repeated camera-relative teleporting sound. */
final class PresenceSequencePolicy {
 enum Kind { KNOCK, FALSE_MINING, BEHIND, HELP_CALL, SACRIFICE_PROCESSION, NULL_ECHO }
 enum Sound { KNOCK, BREAK, STEP, BREATH, HUSH, CHIME, ASH_STEP }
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
 private static final List<Cue> HELP=List.of(
  new Cue(0,Sound.CHIME,0,0,.65f,.7f),new Cue(24,Sound.CHIME,2,1,.6f,.8f),
  new Cue(52,Sound.CHIME,4,0,.55f,.65f),new Cue(88,Sound.BREATH,4,0,.4f,.8f));
 private static final List<Cue> PROCESSION=List.of(
  new Cue(0,Sound.ASH_STEP,0,-4,.6f,.85f),new Cue(12,Sound.ASH_STEP,0,-3,.65f,.8f),
  new Cue(24,Sound.ASH_STEP,0,-2,.7f,.75f),new Cue(36,Sound.ASH_STEP,0,-1,.75f,.8f),
  new Cue(48,Sound.ASH_STEP,0,0,.8f,.75f),new Cue(60,Sound.ASH_STEP,0,1,.8f,.8f),
  new Cue(72,Sound.ASH_STEP,0,2,.75f,.85f),new Cue(84,Sound.ASH_STEP,0,3,.7f,.8f),
  new Cue(96,Sound.HUSH,0,4,.65f,.7f));
 private static final List<Cue> NULL=List.of(
  new Cue(0,Sound.BREATH,0,0,.5f,.65f),new Cue(16,Sound.HUSH,0,0,.45f,.8f),
  new Cue(40,Sound.BREATH,-18,0,.7f,.6f),new Cue(65,Sound.STEP,-12,1,.65f,.65f));
 static List<Cue> cues(Kind kind){return switch(kind){case KNOCK->KNOCK;case FALSE_MINING->MINING;case BEHIND->BEHIND;case HELP_CALL->HELP;case SACRIFICE_PROCESSION->PROCESSION;case NULL_ECHO->NULL;};}
 static int duration(Kind kind){return switch(kind){case KNOCK->90;case FALSE_MINING->100;case BEHIND->90;case HELP_CALL->120;case SACRIFICE_PROCESSION->120;case NULL_ECHO->100;};}
 static boolean ends(Kind kind,int age,boolean eligible,boolean sameWorld,double distanceSquared){
  return !eligible||!sameWorld||age>=duration(kind)||!Double.isFinite(distanceSquared)||distanceSquared>1024;
 }
 static boolean reactsToLook(Kind kind,int age,int seen){return switch(kind){case BEHIND->age>=14&&seen>=3;case HELP_CALL->age>=24&&seen>=6;case NULL_ECHO->age>=16&&seen>=3;default->false;};}
 static boolean eligible(Kind kind,boolean underground,boolean alone,boolean nullPresent,int stage){
  return eligible(kind,underground,alone,nullPresent,stage,HorrorDirector.Environment.OVERWORLD);
 }
 static boolean eligible(Kind kind,boolean underground,boolean alone,boolean nullPresent,int stage,HorrorDirector.Environment env){
  return alone&&switch(kind){
   case KNOCK->stage>=2;
   case FALSE_MINING->underground&&stage>=2;
   case BEHIND,NULL_ECHO->nullPresent&&stage>=4;
   case HELP_CALL->env==HorrorDirector.Environment.HELP&&stage>=2;
   case SACRIFICE_PROCESSION->env==HorrorDirector.Environment.SACRIFICE&&stage>=3;
  };
 }
 static boolean validWorld(Kind kind,String dimension){
  return switch(kind){
   case HELP_CALL->dimension.equals("unwritten:help");
   case SACRIFICE_PROCESSION->dimension.equals("unwritten:sacrifice");
   default->true;
  };
 }
 static final int COOP_DURATION=140,COOP_COOLDOWN=2400;
 static boolean coopDue(boolean witnessed,int seconds){return seconds>=(witnessed?300:150);}
 static boolean coopDistance(double squared){return Double.isFinite(squared)&&squared>=0&&squared<=576;}
 static boolean coopEligible(boolean alone,boolean nullPresent,int stage){return !alone&&nullPresent&&stage>=3;}
 private PresenceSequencePolicy(){}
}
