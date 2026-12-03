package dev.unwritten;
public final class PresenceSequencePolicyTest {
 public static void main(String[] args){
  for(var kind:PresenceSequencePolicy.Kind.values()){
   int last=-1;
   for(var cue:PresenceSequencePolicy.cues(kind)){
    check(cue.tick()>last&&cue.tick()<PresenceSequencePolicy.duration(kind),"ordered bounded cues");
    check(cue.volume()>0&&cue.volume()<=1,"bounded volume");last=cue.tick();
   }
   check(!PresenceSequencePolicy.ends(kind,0,true,true,64),"valid sequence");
   check(PresenceSequencePolicy.ends(kind,PresenceSequencePolicy.duration(kind),true,true,64),"expiry");
   check(PresenceSequencePolicy.ends(kind,0,true,false,64),"world change");
   check(PresenceSequencePolicy.ends(kind,0,true,true,1025),"range");
   check(PresenceSequencePolicy.ends(kind,0,false,true,0),"invalid player");
  }
  check(PresenceSequencePolicy.eligible(PresenceSequencePolicy.Kind.FALSE_MINING,true,true,false,2),"underground");
  check(!PresenceSequencePolicy.eligible(PresenceSequencePolicy.Kind.FALSE_MINING,false,true,true,5),"not above ground");
  check(!PresenceSequencePolicy.eligible(PresenceSequencePolicy.Kind.BEHIND,true,true,false,5),"Null prerequisite");
  check(!PresenceSequencePolicy.eligible(PresenceSequencePolicy.Kind.KNOCK,true,false,true,5),"alone prerequisite");
  check(!PresenceSequencePolicy.reactsToLook(PresenceSequencePolicy.Kind.BEHIND,13,3)
    &&PresenceSequencePolicy.reactsToLook(PresenceSequencePolicy.Kind.BEHIND,14,3),"gaze reaction");
  var help=HorrorDirector.Environment.HELP;var sacrifice=HorrorDirector.Environment.SACRIFICE;
  check(PresenceSequencePolicy.eligible(PresenceSequencePolicy.Kind.HELP_CALL,false,true,false,2,help),"Help-only call");
  check(!PresenceSequencePolicy.eligible(PresenceSequencePolicy.Kind.HELP_CALL,false,true,true,5,sacrifice),"no Help call in Sacrifice");
  check(PresenceSequencePolicy.eligible(PresenceSequencePolicy.Kind.SACRIFICE_PROCESSION,false,true,false,3,sacrifice),"Sacrifice procession");
  check(!PresenceSequencePolicy.eligible(PresenceSequencePolicy.Kind.SACRIFICE_PROCESSION,false,true,true,5,help),"no procession in Help");
  check(!PresenceSequencePolicy.eligible(PresenceSequencePolicy.Kind.NULL_ECHO,false,true,false,5,help),"Null echo requires Null");
  check(PresenceSequencePolicy.eligible(PresenceSequencePolicy.Kind.NULL_ECHO,false,true,true,4,help),"Null echo enabled");
  check(!PresenceSequencePolicy.reactsToLook(PresenceSequencePolicy.Kind.HELP_CALL,24,5)&&PresenceSequencePolicy.reactsToLook(PresenceSequencePolicy.Kind.HELP_CALL,24,6),"Help gaze threshold");
  check(!PresenceSequencePolicy.validWorld(PresenceSequencePolicy.Kind.HELP_CALL,"minecraft:overworld"),"wrong world rejected");
  check(PresenceSequencePolicy.coopEligible(false,true,3)&&!PresenceSequencePolicy.coopEligible(true,true,5)&&!PresenceSequencePolicy.coopEligible(false,false,5),"co-op event gating");
  check(!PresenceSequencePolicy.coopDue(false,149)&&PresenceSequencePolicy.coopDue(false,150),"first paired cue timing");
  check(!PresenceSequencePolicy.coopDue(true,299)&&PresenceSequencePolicy.coopDue(true,300),"repeat paired cue timing");
  check(PresenceSequencePolicy.coopDistance(576)&&!PresenceSequencePolicy.coopDistance(577)&&!PresenceSequencePolicy.coopDistance(Double.NaN),"co-op range");
 }
 private static void check(boolean b,String label){if(!b)throw new AssertionError(label);}
}
