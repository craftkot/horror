package dev.unwritten;
public final class DimensionTravelPolicyTest {
 public static void main(String[] args){
  check(DimensionTravelPolicy.dimensionId("help").orElseThrow().equals("unwritten:help"),"help id");
  check(DimensionTravelPolicy.dimensionId("sacrifice").orElseThrow().equals("unwritten:sacrifice"),"sacrifice id");
  check(DimensionTravelPolicy.dimensionId("overworld").isEmpty(),"no arbitrary dimension access");
  check(DimensionTravelPolicy.dimensionId("../help").isEmpty(),"no path traversal");
  check(DimensionTravelPolicy.canEnter("minecraft:overworld","unwritten:help"),"enter help from overworld");
  check(DimensionTravelPolicy.canEnter("unwritten:help","unwritten:sacrifice"),"enter sacrifice from help");
  check(!DimensionTravelPolicy.canEnter("unwritten:help","unwritten:help"),"same dimension is a no-op");
  check(!DimensionTravelPolicy.canEnter("minecraft:overworld","minecraft:the_nether"),"vanilla travel is not managed here");
  check(DimensionTravelPolicy.isOwnedDimension("unwritten:help")&&DimensionTravelPolicy.isOwnedDimension("unwritten:sacrifice"),"both dimensions are mod-owned");
  check(ReturnAnchorPolicy.shouldCapture("minecraft:overworld",DimensionTravelPolicy.HELP_ID),"first entry captures origin");
  check(!ReturnAnchorPolicy.shouldCapture(DimensionTravelPolicy.HELP_ID,DimensionTravelPolicy.SACRIFICE_ID),"story transition preserves first origin");
  check(DimensionTravelPolicy.canFollow("minecraft:overworld","minecraft:overworld",DimensionTravelPolicy.HELP_ID,256,1799),"nearby companion can opt in");
  check(!DimensionTravelPolicy.canFollow("minecraft:overworld","minecraft:overworld",DimensionTravelPolicy.HELP_ID,257,0),"outside departure radius");
  check(!DimensionTravelPolicy.canFollow("minecraft:overworld","minecraft:overworld",DimensionTravelPolicy.HELP_ID,0,1800),"expired invitation");
  check(!DimensionTravelPolicy.canFollow("minecraft:the_nether","minecraft:overworld",DimensionTravelPolicy.HELP_ID,0,0),"wrong source dimension");
  check(!DimensionTravelPolicy.canFollow("minecraft:overworld","minecraft:overworld","minecraft:the_end",0,0),"cannot follow into arbitrary dimensions");
  check(DimensionTravelPolicy.canFollow(DimensionTravelPolicy.HELP_ID,DimensionTravelPolicy.HELP_ID,DimensionTravelPolicy.SACRIFICE_ID,0,0),"follow between story dimensions");
  check(!DimensionTravelPolicy.canFollow("minecraft:overworld","minecraft:overworld",DimensionTravelPolicy.HELP_ID,Double.NaN,0),"nonfinite distance");

  var adds=new java.util.ArrayList<String>();
  var removes=new java.util.ArrayList<String>();
  var tickets=new TicketLeaseCounter<String>(adds::add,removes::add);
  tickets.acquire("help:0:0");
  tickets.acquire("help:0:0");
  tickets.acquire("sacrifice:0:0");
  check(tickets.count("help:0:0")==2,"two players share one destination");
  check(adds.size()==3,"every acquisition refreshes the underlying timed ticket");
  tickets.release("help:0:0");
  check(removes.isEmpty(),"first player cannot release the second player's ticket");
  tickets.release("sacrifice:0:0");
  check(removes.equals(java.util.List.of("sacrifice:0:0")),"different dimensions are independent");
  tickets.release("help:0:0");
  check(removes.equals(java.util.List.of("sacrifice:0:0","help:0:0")),"last player releases destination");
  check(tickets.count("help:0:0")==0,"all references released");
  tickets.release("help:0:0");
  check(removes.size()==2,"duplicate release does not remove another ticket");
 }
 private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
}