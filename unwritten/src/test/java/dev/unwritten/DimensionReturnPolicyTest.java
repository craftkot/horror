package dev.unwritten;
public final class DimensionReturnPolicyTest {
 public static void main(String[] args){
  var origin=new PlayerHistory.ReturnAnchor("minecraft:overworld",12.5,70,-8.5,90,0);
  check(ReturnAnchorPolicy.shouldCapture("minecraft:overworld","unwritten:help"),"first trip captures");
  check(!ReturnAnchorPolicy.shouldCapture("unwritten:help","unwritten:sacrifice"),"nested trip preserves first origin");
  check(!ReturnAnchorPolicy.shouldCapture("minecraft:the_nether","minecraft:overworld"),"vanilla travel ignored");
  check(ReturnAnchorPolicy.shouldClearOnArrival(origin,"unwritten:help","minecraft:overworld"),"return arrival clears");
  check(!ReturnAnchorPolicy.shouldClearOnArrival(origin,"unwritten:sacrifice","minecraft:the_nether"),"wrong destination keeps anchor");
  check(!ReturnAnchorPolicy.shouldClearOnArrival(origin,"minecraft:the_nether","minecraft:overworld"),"vanilla portal cannot clear anchor");
  check(ReturnAnchorPolicy.shouldClear(ReturnAnchorPolicy.Result.SAME_DIMENSION,true),"same-dimension return consumes only after success");
  check(!ReturnAnchorPolicy.shouldClear(ReturnAnchorPolicy.Result.SAME_DIMENSION,false),"failed same-dimension return preserves anchor");
  check(ReturnAnchorPolicy.shouldRecover(origin,"unwritten:help"),"recover from mod dimension");
  check(!ReturnAnchorPolicy.shouldRecover(origin,"minecraft:overworld"),"ordinary vanilla login does not teleport");
  check(ReturnAnchorPolicy.shouldRecover(origin,"minecraft:overworld",true),"story death restores exact origin even after vanilla respawn");
  check(ReturnAnchorPolicy.shouldRecover(origin,"minecraft:the_nether",true),"story death restores origin from another vanilla dimension");
  check(!ReturnAnchorPolicy.shouldRecover(null,"unwritten:help",true),"missing anchor is not recovered");
  check(!ReturnAnchorPolicy.shouldRecover(origin,null,true),"invalid current dimension is not recovered");
  var local=new PlayerHistory.ReturnAnchor("unwritten:help",0,64,0,0,0);
  check(!ReturnAnchorPolicy.shouldRecover(local,"unwritten:help"),"do not loop in saved dimension");

  // Player-scoped anchors must never bleed between simultaneous players.
  var alice=new PlayerHistory();
  var bob=new PlayerHistory();
  var aliceOrigin=new PlayerHistory.ReturnAnchor("minecraft:overworld",12.5,70,-8.5,90,0);
  var bobOrigin=new PlayerHistory.ReturnAnchor("minecraft:the_nether",-44.25,32,91.75,-45,15);
  check(alice.rememberReturnAnchor(aliceOrigin),"alice captures her own origin");
  check(bob.rememberReturnAnchor(bobOrigin),"bob captures his own origin");
  check(alice.returnAnchor().orElseThrow().equals(aliceOrigin),"alice anchor remains isolated");
  check(bob.returnAnchor().orElseThrow().equals(bobOrigin),"bob anchor remains isolated");
  check(!alice.rememberReturnAnchor(bobOrigin),"alice nested trip cannot overwrite first origin");
  check(!bob.rememberReturnAnchor(aliceOrigin),"bob nested trip cannot overwrite first origin");
  check(alice.returnAnchor().orElseThrow().equals(aliceOrigin),"alice anchor unchanged after bob update");
  check(bob.returnAnchor().orElseThrow().equals(bobOrigin),"bob anchor unchanged after alice update");

  // Failed transfers must retain the origin; successful return consumes only that player's anchor.
  check(!ReturnAnchorPolicy.shouldClear(ReturnAnchorPolicy.Result.READY,false),"failed transfer retains anchor");
  check(alice.returnAnchor().isPresent()&&bob.returnAnchor().isPresent(),"failed transfer leaves both histories intact");
  alice.clearReturnAnchor();
  check(alice.returnAnchor().isEmpty(),"successful alice return consumes alice anchor");
  check(bob.returnAnchor().orElseThrow().equals(bobOrigin),"alice return does not consume bob anchor");
  check(ReturnAnchorPolicy.shouldClear(ReturnAnchorPolicy.Result.SAME_DIMENSION,true),"same-dimension return consumes only after success");
  check(!ReturnAnchorPolicy.shouldClear(ReturnAnchorPolicy.Result.SAME_DIMENSION,false),"failed same-dimension return preserves anchor");
 }
 private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
}
