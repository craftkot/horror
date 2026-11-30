package dev.unwritten;
public class ChasePolicyTest {
 public static void main(String[] args){
  if(ChasePolicy.ends(599,99,4096,true,true))throw new AssertionError("early expiry");
  if(!ChasePolicy.ends(600,0,100,true,true)||!ChasePolicy.ends(10,100,100,true,true)||!ChasePolicy.ends(10,0,4097,true,true)||!ChasePolicy.ends(10,0,100,false,true)||!ChasePolicy.ends(10,0,100,true,false)||!ChasePolicy.ends(10,0,Double.NaN,true,true))throw new AssertionError("expiry");
  if(!ChasePolicy.hears(false,true,.1,144)||ChasePolicy.hears(false,true,.1,145))throw new AssertionError("sprint hearing radius");
  if(!ChasePolicy.hears(false,false,.05,25)||ChasePolicy.hears(false,false,.05,26))throw new AssertionError("walking hearing radius");
  if(ChasePolicy.hears(true,true,.5,1)||ChasePolicy.hears(false,false,0,1)||ChasePolicy.hears(false,true,Double.NaN,1))throw new AssertionError("silence");
  if(ChasePolicy.mode(true,false,0)!=ChasePolicy.Mode.PURSUIT
    ||ChasePolicy.mode(false,true,10)!=ChasePolicy.Mode.TRACK_SOUND
    ||ChasePolicy.mode(false,false,34)!=ChasePolicy.Mode.LAST_KNOWN
    ||ChasePolicy.mode(false,false,35)!=ChasePolicy.Mode.SEARCH)throw new AssertionError("chase modes");
  var offsets=new java.util.HashSet<ChasePolicy.Offset>();
  for(int lost=35;lost<95;lost+=15)offsets.add(ChasePolicy.searchOffset(lost,-7));
  if(offsets.size()!=4||offsets.stream().anyMatch(o->Math.abs(o.x())+Math.abs(o.z())!=4))throw new AssertionError("bounded search pattern");
 }
}
