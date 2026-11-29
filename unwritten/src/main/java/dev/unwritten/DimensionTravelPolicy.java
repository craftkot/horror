package dev.unwritten;
import java.util.Optional;
/** Stable allow-list for the two story dimensions shipped by The Unwritten. */
public final class DimensionTravelPolicy {
 public static final String HELP_ID="unwritten:help";
 public static final String SACRIFICE_ID="unwritten:sacrifice";
 public static Optional<String> dimensionId(String destination){
  if(destination==null)return Optional.empty();
  return switch(destination){case "help"->Optional.of(HELP_ID);case "sacrifice"->Optional.of(SACRIFICE_ID);default->Optional.empty();};
 }
 public static boolean canEnter(String current,String target){return target!=null&&!target.isBlank()&&isOwnedDimension(target)&&!target.equals(current);}
 public static boolean isOwnedDimension(String id){return HELP_ID.equals(id)||SACRIFICE_ID.equals(id);}
 private DimensionTravelPolicy(){}
}