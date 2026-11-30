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
 }
 private static void check(boolean b,String label){if(!b)throw new AssertionError(label);}
}
