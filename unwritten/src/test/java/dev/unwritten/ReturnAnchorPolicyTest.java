package dev.unwritten;
import java.io.*;
import java.nio.file.*;
import java.util.*;
public class ReturnAnchorPolicyTest {
 public static void main(String[] args)throws Exception{
  var anchor=new PlayerHistory.ReturnAnchor("minecraft:overworld",123.25,72,-456.75,179.5f,-12.25f);
  var history=new PlayerHistory();
  if(!history.rememberReturnAnchor(anchor)||history.rememberReturnAnchor(new PlayerHistory.ReturnAnchor("minecraft:the_nether",0,64,0,0,0)))throw new AssertionError("first origin must win");
  if(!anchor.equals(history.returnAnchor().orElseThrow()))throw new AssertionError("anchor read");
  if(ReturnAnchorPolicy.evaluate(null,"unwritten:help",true,true)!=ReturnAnchorPolicy.Result.NO_ANCHOR)throw new AssertionError("missing");
  if(ReturnAnchorPolicy.evaluate(anchor,"minecraft:overworld",true,true)!=ReturnAnchorPolicy.Result.SAME_DIMENSION)throw new AssertionError("same dimension");
  if(ReturnAnchorPolicy.evaluate(anchor,"minecraft:overworld",true,false)!=ReturnAnchorPolicy.Result.POSITION_UNSAFE)throw new AssertionError("same dimension unsafe position");
  if(ReturnAnchorPolicy.evaluate(anchor,"minecraft:overworld",false,true)!=ReturnAnchorPolicy.Result.DIMENSION_UNAVAILABLE)throw new AssertionError("same dimension unavailable target");
  if(ReturnAnchorPolicy.evaluate(anchor,"unwritten:help",false,true)!=ReturnAnchorPolicy.Result.DIMENSION_UNAVAILABLE)throw new AssertionError("missing dimension");
  if(ReturnAnchorPolicy.evaluate(anchor,"unwritten:help",true,false)!=ReturnAnchorPolicy.Result.POSITION_UNSAFE)throw new AssertionError("unsafe spawn");
  if(!ReturnAnchorPolicy.shouldContinuePendingReturn(true,true,true))throw new AssertionError("valid pending return");
  if(ReturnAnchorPolicy.shouldContinuePendingReturn(false,true,true))throw new AssertionError("disconnected player request");
  if(ReturnAnchorPolicy.shouldContinuePendingReturn(true,false,true))throw new AssertionError("stale source dimension request");
  if(ReturnAnchorPolicy.shouldContinuePendingReturn(true,true,false))throw new AssertionError("replaced return anchor request");
  var ready=ReturnAnchorPolicy.evaluate(anchor,"unwritten:help",true,true);
  if(ready!=ReturnAnchorPolicy.Result.READY||ReturnAnchorPolicy.shouldClear(ready,false)||ReturnAnchorPolicy.shouldClear(ReturnAnchorPolicy.Result.POSITION_UNSAFE,true)||!ReturnAnchorPolicy.shouldClear(ready,true))throw new AssertionError("consume policy");
  var dir=Files.createTempDirectory("unwritten-return-test");
  try{
   var id=UUID.randomUUID();var otherId=UUID.randomUUID();
   var state=PlayerStateStore.fresh(5);
   var otherState=PlayerStateStore.fresh(6);
   var otherAnchor=new PlayerHistory.ReturnAnchor("minecraft:the_nether",-44.25,32,91.75,-45,15);
   state.history().rememberReturnAnchor(anchor);
   if(!state.history().markReturnRecoveryPending())throw new AssertionError("story death recovery intent must require an anchor");
   otherState.history().rememberReturnAnchor(otherAnchor);
   PlayerStateStore.save(dir,id,state);
   PlayerStateStore.save(dir,otherId,otherState);
   var loaded=PlayerStateStore.load(dir,id,7);
   var otherLoaded=PlayerStateStore.load(dir,otherId,8);
   if(!anchor.equals(loaded.history().returnAnchor().orElseThrow()))throw new AssertionError("state store roundtrip");
   if(!loaded.history().returnRecoveryPending())throw new AssertionError("story-death recovery intent must survive disk persistence");
   if(!otherAnchor.equals(otherLoaded.history().returnAnchor().orElseThrow()))throw new AssertionError("second player's independent return anchor");
   if(anchor.equals(otherLoaded.history().returnAnchor().orElseThrow()))throw new AssertionError("player state leaked across UUIDs");
   if(!anchor.equals(loaded.history().clearReturnAnchor().orElseThrow())||loaded.history().returnAnchor().isPresent()||loaded.history().returnRecoveryPending())throw new AssertionError("successful return clears anchor and recovery intent");
   if(PlayerStateStore.load(dir,otherId,8).history().returnRecoveryPending())throw new AssertionError("recovery intent must not leak between players");
   var legacy=new ByteArrayOutputStream();
   try(var out=new DataOutputStream(legacy)){out.writeInt(2);out.writeInt(0);out.writeBoolean(false);}
   var migrated=PlayerHistory.read(new DataInputStream(new ByteArrayInputStream(legacy.toByteArray())));
   if(migrated.returnAnchor().isPresent())throw new AssertionError("legacy v2 migration");
   var upgraded=new ByteArrayOutputStream();migrated.write(new DataOutputStream(upgraded));
   if(PlayerHistory.read(new DataInputStream(new ByteArrayInputStream(upgraded.toByteArray()))).returnAnchor().isPresent())throw new AssertionError("legacy rewrite");
  }finally{
   try(var files=Files.list(dir)){for(var file:files.toList())Files.delete(file);}
   Files.deleteIfExists(dir);
  }
  invalid(()->new PlayerHistory.ReturnAnchor("Overworld",0,64,0,0,0));
  invalid(()->new PlayerHistory.ReturnAnchor("minecraft:overworld",Double.NaN,64,0,0,0));
  invalid(()->new PlayerHistory.ReturnAnchor("minecraft:overworld",30_000_001,64,0,0,0));
  invalid(()->new PlayerHistory.ReturnAnchor("minecraft:overworld",0,64,0,0,91));
 }
 private static void invalid(Runnable action){try{action.run();throw new AssertionError("accepted invalid anchor");}catch(IllegalArgumentException expected){}}
}
