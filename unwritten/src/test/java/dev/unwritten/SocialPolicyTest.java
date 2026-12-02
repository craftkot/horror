package dev.unwritten;
import java.util.*;
public class SocialPolicyTest {
 public static void main(String[] args){
  var r=new Random(1);
  if(!SocialPolicy.isFictionalName("nUlL")||SocialPolicy.isFictionalName("UnwrittenCI")||SocialPolicy.isFictionalName(null))throw new AssertionError("fictional identity classification");
  for(int i=0;i<100;i++){
   var name=SocialPolicy.choose(List.of("nUlL","NobodyHere"),r).orElseThrow();
   if(name.equalsIgnoreCase("Null")||name.equalsIgnoreCase("NobodyHere")||!name.matches("[A-Za-z0-9_]{1,16}"))throw new AssertionError("name");
  }
  if(SocialPolicy.choose(List.of("Null","Absent_","Player_404","NobodyHere","Unknown_"),r).isPresent())throw new AssertionError("collision");
  if(SocialPolicy.canHide(true,false,0)||SocialPolicy.canHide(false,true,1024)||!SocialPolicy.canHide(false,true,1025)||!SocialPolicy.canHide(false,false,0)||SocialPolicy.canHide(false,true,Double.NaN))throw new AssertionError("real candidate");
  if(!SocialPolicy.shouldReveal(120)||SocialPolicy.shouldReveal(119)||SocialPolicy.shouldReveal(121)||SocialPolicy.HIDE_TICKS!=600)throw new AssertionError("sequence");
  if(SocialPolicy.copyOpportunity(119)||!SocialPolicy.copyOpportunity(120)||!SocialPolicy.copyOpportunity(200)||SocialPolicy.copyOpportunity(201)||SocialPolicy.copyOpportunity(121))throw new AssertionError("retry interval");
  if(SocialPolicy.endHidden(200,false,false)||!SocialPolicy.endHidden(201,false,false)||SocialPolicy.endHidden(599,true,true)||!SocialPolicy.endHidden(600,true,true)||!SocialPolicy.endHidden(300,true,false))throw new AssertionError("linked lifetime");
  if(SocialPolicy.CLIENT_HIDE_LIMIT<=SocialPolicy.HIDE_TICKS)throw new AssertionError("client fallback");
  if(SocialPolicy.expired(599)||!SocialPolicy.expired(600))throw new AssertionError("expiry");
  if(SocialPolicy.ghostCue(39)!=0||SocialPolicy.ghostCue(40)!=1||SocialPolicy.ghostCue(100)!=2||SocialPolicy.ghostCue(101)!=0)throw new AssertionError("ghost dialogue timing");
  if(!SocialPolicy.departureCue(60)||SocialPolicy.departureCue(59)||SocialPolicy.departureCue(61))throw new AssertionError("departure cue");
  if(!SocialPolicy.ghostRevealOpportunity(120,false)||!SocialPolicy.ghostRevealOpportunity(200,false)
     ||SocialPolicy.ghostRevealOpportunity(120,true)||SocialPolicy.ghostRevealOpportunity(201,false))throw new AssertionError("one reveal with bounded retries");
 }
}
