package dev.unwritten;
import java.io.*;
import java.util.*;
public final class MemoryTrailTest {
 public static void main(String[] args)throws Exception{
  check(MemoryTrail.visualVariant(3,120,.34),"familiar high-pressure visual echo");
  check(!MemoryTrail.visualVariant(2,120,.1)&&!MemoryTrail.visualVariant(3,119,.1)
        &&!MemoryTrail.visualVariant(3,120,.35)&&!MemoryTrail.visualVariant(3,120,Double.NaN),"visual eligibility");
  check(!MemoryTrail.visualEnds(59,2,true)&&MemoryTrail.visualEnds(60,0,true)
        &&MemoryTrail.visualEnds(37,3,true)&&MemoryTrail.visualEnds(37,0,false),"visual lifetime and gaze");
  var h=new PlayerHistory();var route=h.trail();
  String dim="minecraft:overworld";
  for(int z=-18;z<=-6;z+=6)route.observe(new MemoryTrail.Point(dim,0,64,z));
  for(int i=0;i<4;i++)route.observe(new MemoryTrail.Point(dim,20+i*4,64,10));
  var player=new MemoryTrail.Point(dim,0,64,0);
  check(route.replay(player,0,1).stream().map(MemoryTrail.Point::z).toList().equals(List.of(-18,-12,-6)),"replay old path in recorded order");
  check(route.replay(player,0,-1).isEmpty(),"not in front of player");
  check(route.replay(new MemoryTrail.Point("unwritten:help",0,64,0),0,1).isEmpty(),"never cross dimensions");
  check(route.replay(player,Double.NaN,1).isEmpty(),"invalid orientation rejected");
  int count=route.size();route.observe(new MemoryTrail.Point(dim,32,64,10));
  check(route.size()==count,"same position not duplicated");
  check(!route.ready(),"initial grace period");
  for(int i=0;i<MemoryTrail.INITIAL_QUIET;i++)route.second();
  check(route.ready(),"cooldown ends");
  route.started(260);
  var bytes=new ByteArrayOutputStream();h.write(new DataOutputStream(bytes));
  var restored=PlayerHistory.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))).trail();
  check(restored.cooldown()==260&&restored.size()==count,"route and cooldown survive persistence");
  check(restored.replay(player,0,1).equals(route.replay(player,0,1)),"saved route replays");
  var legacy=new ByteArrayOutputStream();
  try(var out=new DataOutputStream(legacy)){out.writeInt(3);out.writeInt(0);out.writeBoolean(false);out.writeBoolean(false);}
  check(PlayerHistory.read(new DataInputStream(new ByteArrayInputStream(legacy.toByteArray()))).trail().size()==0,"v3 migration starts with empty trail");
  for(int i=0;i<200;i++)route.observe(new MemoryTrail.Point(dim,100+i*4,64,0));
  check(route.size()==MemoryTrail.CAPACITY,"route storage bounded");
  var discontinuous=new MemoryTrail();
  discontinuous.observe(new MemoryTrail.Point(dim,0,64,-6));
  discontinuous.observe(new MemoryTrail.Point(dim,0,64,-24));
  discontinuous.observe(new MemoryTrail.Point(dim,0,64,-12));
  for(int i=0;i<4;i++)discontinuous.observe(new MemoryTrail.Point(dim,20+i*4,64,10));
  check(discontinuous.replay(player,0,1).isEmpty(),"teleport gap cannot form a trail");
  var corrupt=new ByteArrayOutputStream();
  try(var out=new DataOutputStream(corrupt)){out.writeInt(0);out.writeInt(MemoryTrail.CAPACITY+1);}
  try{MemoryTrail.read(new DataInputStream(new ByteArrayInputStream(corrupt.toByteArray())));throw new AssertionError("unbounded input accepted");}catch(IOException expected){}
 }
 private static void check(boolean b,String label){if(!b)throw new AssertionError(label);}
}
