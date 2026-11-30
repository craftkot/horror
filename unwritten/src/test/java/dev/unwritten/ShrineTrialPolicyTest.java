package dev.unwritten;
public final class ShrineTrialPolicyTest {
 public static void main(String[] args) {
  var help=ShrineTrialPolicy.Kind.HELP; var sacrifice=ShrineTrialPolicy.Kind.SACRIFICE;
  check(ShrineTrialPolicy.kind("minecraft:overworld")==null,"vanilla dimensions untouched");
  check(ShrineTrialPolicy.kind("unwritten:help")==help,"Help shrine");
  check(ShrineTrialPolicy.kind("unwritten:sacrifice")==sacrifice,"Sacrifice shrine");
  check(ShrineTrialPolicy.canRemain(true,true,true,196),"radius inclusive");
  check(!ShrineTrialPolicy.canRemain(true,true,true,197),"leaving ends trial");
  check(!ShrineTrialPolicy.canRemain(false,true,true,0),"dead or disconnected");
  check(!ShrineTrialPolicy.canRemain(true,false,true,0),"dimension change");
  check(!ShrineTrialPolicy.canRemain(true,true,false,0),"broken shrine");
  check(!ShrineTrialPolicy.canRemain(true,true,true,Double.NaN),"invalid position");
  for(var kind:ShrineTrialPolicy.Kind.values()) {
   check(!ShrineTrialPolicy.complete(kind,ShrineTrialPolicy.duration(kind)-1),"not early");
   check(ShrineTrialPolicy.complete(kind,ShrineTrialPolicy.duration(kind)),"bounded trial");
   check(ShrineTrialPolicy.cue(kind,60)==1&&ShrineTrialPolicy.cue(kind,140)==2,"escalation");
  }
  check(ShrineTrialPolicy.cue(help,280)==0&&ShrineTrialPolicy.cue(sacrifice,280)==3,"harder Sacrifice");
 }
 private static void check(boolean b,String msg){if(!b)throw new AssertionError(msg);}
}
