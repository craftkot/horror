package dev.unwritten;
import java.util.Objects;
/** Pure policy for validating a persisted dimension-return request before game-side checks. */
public final class ReturnAnchorPolicy {
 public enum Result { READY, NO_ANCHOR, SAME_DIMENSION, DIMENSION_UNAVAILABLE, POSITION_UNSAFE }
 public static Result evaluate(PlayerHistory.ReturnAnchor anchor,String currentDimension,
                               boolean targetDimensionAvailable,boolean targetPositionSafe){
  if(anchor==null)return Result.NO_ANCHOR;
  Objects.requireNonNull(currentDimension,"currentDimension");
  if(anchor.dimension().equals(currentDimension))return Result.SAME_DIMENSION;
  if(!targetDimensionAvailable)return Result.DIMENSION_UNAVAILABLE;
  if(!targetPositionSafe)return Result.POSITION_UNSAFE;
  return Result.READY;
 }
 /** Never consume the saved origin on a failed or rejected transfer. */
 public static boolean shouldClear(Result result,boolean transferSucceeded){
  return result==Result.READY&&transferSucceeded;
 }
 private ReturnAnchorPolicy(){}
}
