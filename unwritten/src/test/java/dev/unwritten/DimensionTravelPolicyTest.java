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
 }
 private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
}