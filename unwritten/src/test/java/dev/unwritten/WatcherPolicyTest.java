package dev.unwritten;
import static dev.unwritten.WatcherPolicy.Action.*;
public class WatcherPolicyTest {
 public static void main(String[] args){
  check(WAIT,299,400,0,false,false,true);
  check(EXPIRE,300,400,0,false,false,true);
  check(WAIT,100,100,20,false,true,true);
  check(WAIT,100,64,0,false,true,true);
  check(CLOSE,100,64,0,true,true,true);
  check(SPOTTED,100,400,12,true,true,true);
  check(EXPIRE,100,400,12,true,false,true);
  check(EXPIRE,100,400,12,true,true,false);
  check(EXPIRE,100,Double.NaN,0,false,false,true);
  if(!WatcherPolicy.canApproach(true,false,20,144)||WatcherPolicy.canApproach(true,true,20,144)
      ||WatcherPolicy.canApproach(false,false,20,144)||WatcherPolicy.canApproach(true,false,21,144)
      ||WatcherPolicy.canApproach(true,false,20,100))throw new AssertionError("unobserved stalk movement");
  if(!WatcherPolicy.startsFlee(true,SPOTTED)||WatcherPolicy.startsFlee(false,SPOTTED)
      ||WatcherPolicy.startsFlee(true,CLOSE))throw new AssertionError("mine retreat");
  if(WatcherPolicy.fleeEnds(39,4,899)||!WatcherPolicy.fleeEnds(40,0,100)
      ||!WatcherPolicy.fleeEnds(0,5,100)||!WatcherPolicy.fleeEnds(0,0,900))throw new AssertionError("bounded retreat");
 }
 static void check(WatcherPolicy.Action expected,int age,double distance,int seen,boolean visible,boolean stalk,boolean eligible){
  if(WatcherPolicy.decide(age,distance,seen,visible,stalk,eligible)!=expected)throw new AssertionError(expected);
 }
}
