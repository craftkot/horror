package dev.unwritten;
import java.util.Objects;
/** Pure policy for validating a persisted dimension-return request before game-side checks. */
public final class ReturnAnchorPolicy {
 public enum Result { READY, NO_ANCHOR, SAME_DIMENSION, DIMENSION_UNAVAILABLE, POSITION_UNSAFE }
 public static Result evaluate(PlayerHistory.ReturnAnchor anchor,String currentDimension,
                               boolean targetDimensionAvailable,boolean targetPositionSafe){
  if(anchor==null)return Result.NO_ANCHOR;
  Objects.requireNonNull(currentDimension,"currentDimension");
  if(!targetDimensionAvailable)return Result.DIMENSION_UNAVAILABLE;
  if(!targetPositionSafe)return Result.POSITION_UNSAFE;
  if(anchor.dimension().equals(currentDimension))return Result.SAME_DIMENSION;
  return Result.READY;
 }
 /** Never consume the saved origin on a failed or rejected transfer. */
 public static boolean shouldClear(Result result,boolean transferSucceeded){
  return (result==Result.READY||result==Result.SAME_DIMENSION)&&transferSucceeded;
 }
 public static boolean shouldContinuePendingReturn(boolean samePlayer,boolean sameTransferDimension,boolean anchorUnchanged){
  return samePlayer&&sameTransferDimension&&anchorUnchanged;
 }
 public static boolean isOwnedDimension(String id){return id!=null&&id.startsWith("unwritten:");}
 public static boolean shouldCapture(String from,String to){
  return from!=null&&to!=null&&!isOwnedDimension(from)&&isOwnedDimension(to);
 }
 public static boolean shouldClearOnArrival(PlayerHistory.ReturnAnchor anchor,String from,String to){
  return anchor!=null&&isOwnedDimension(from)&&anchor.dimension().equals(to);
 }
 public static boolean shouldRecover(PlayerHistory.ReturnAnchor anchor,String current){
  return shouldRecover(anchor,current,false);
 }
 /** A story death can respawn in vanilla before recovery; dimension alone is not proof of return. */
 public static boolean shouldRecover(PlayerHistory.ReturnAnchor anchor,String current,boolean fromStoryDeath){
  if(anchor==null||current==null)return false;
  if(fromStoryDeath&&!isOwnedDimension(anchor.dimension()))return true;
  return isOwnedDimension(current)&&!anchor.dimension().equals(current);
 }
 private ReturnAnchorPolicy(){}
}
