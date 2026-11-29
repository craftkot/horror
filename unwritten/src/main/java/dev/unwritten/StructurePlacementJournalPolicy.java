package dev.unwritten;

/** Pure safety rules for recovering an interrupted structure transaction. */
public final class StructurePlacementJournalPolicy {
 public static boolean shouldRollback(String actualBlockId,String expectedBlockId){
  return actualBlockId!=null&&expectedBlockId!=null&&!expectedBlockId.equals("minecraft:air")&&expectedBlockId.equals(actualBlockId);
 }
 private StructurePlacementJournalPolicy(){}
}
