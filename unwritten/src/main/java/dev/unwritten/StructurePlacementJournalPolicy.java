package dev.unwritten;

public final class StructurePlacementJournalPolicy {
 public static boolean shouldRollback(String actualBlockId,String expectedBlockId){
  return actualBlockId!=null&&expectedBlockId!=null&&!expectedBlockId.equals("minecraft:air")&&expectedBlockId.equals(actualBlockId);
 }
 public static boolean shouldRollback(String actualBlockId,String actualState,String expectedBlockId,String expectedState){
  return shouldRollback(actualBlockId,expectedBlockId)&&actualState!=null&&expectedState!=null&&actualState.equals(expectedState);
 }
 private StructurePlacementJournalPolicy(){}
}
