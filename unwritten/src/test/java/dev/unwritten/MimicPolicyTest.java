package dev.unwritten;
import java.util.Random;
public class MimicPolicyTest {
 public static void main(String[] args){
  var rng=new Random(24);boolean x=false,z=false,min=false,max=false;
  for(int i=0;i<10000;i++){
   var p=MimicPolicy.choose(rng);
   double dx=p.x(10)-10,dz=p.z(-8)+8;
   if(p.xAxis()){x=true;if(dz!=0||dx!=p.offset())throw new AssertionError("x offset");}
   else{z=true;if(dx!=0||dz!=p.offset())throw new AssertionError("z offset");}
   min|=p.duration()==300;max|=p.duration()==400;
   if(!MimicPolicy.inRange(dx*dx+dz*dz))throw new AssertionError("range");
  }
  if(!x||!z||!min||!max||MimicPolicy.inRange(32.01)||!MimicPolicy.inRange(32)||MimicPolicy.inRange(Double.NaN))throw new AssertionError("bounds");
  if(MimicPolicy.yaw(270)!=90||MimicPolicy.pitch(-45)!=45)throw new AssertionError("mirror");
  var observe=MimicPolicy.Phase.OBSERVE;var approach=MimicPolicy.Phase.APPROACH;var mirror=MimicPolicy.Phase.MIRROR;
  if(MimicPolicy.advance(observe,59,false)!=observe||MimicPolicy.advance(observe,60,false)!=approach
     ||MimicPolicy.advance(approach,100,false)!=approach||MimicPolicy.advance(approach,100,true)!=mirror)throw new AssertionError("phases");
  if(!MimicPolicy.visibleRange(observe,576)||MimicPolicy.visibleRange(approach,577)||MimicPolicy.visibleRange(mirror,33)
     ||MimicPolicy.visibleRange(observe,Double.NaN))throw new AssertionError("phase range");
  if(MimicPolicy.abandoned(approach,179,39)||!MimicPolicy.abandoned(approach,180,0)
     ||!MimicPolicy.abandoned(approach,80,40)||MimicPolicy.abandoned(mirror,300,40))throw new AssertionError("bounded approach");
  if(MimicPolicy.reveal(observe,400,300)||MimicPolicy.reveal(approach,400,300)
     ||MimicPolicy.reveal(mirror,299,300)||!MimicPolicy.reveal(mirror,300,300))throw new AssertionError("only completed mimic reveals");
  var d=new HorrorDirector(42);
  var o=new HorrorDirector.Observation(true,true,true,false,0);
  for(int i=0;i<10000;i++)if(d.tick(o,false).isPresent())throw new AssertionError("busy encounter");
  if(d.nullPresent()||d.pressure()!=1000)throw new AssertionError("busy progression");
 }
}
