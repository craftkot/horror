package dev.unwritten;
public final class StructurePlacementJournalPolicyTest {
 public static void main(String[] args){
  check(StructurePlacementJournalPolicy.shouldRollback("minecraft:cobblestone","minecraft:cobblestone"),"remove exact placed block");
  check(!StructurePlacementJournalPolicy.shouldRollback("minecraft:air","minecraft:cobblestone"),"preserve already empty position");
  check(!StructurePlacementJournalPolicy.shouldRollback("minecraft:stone","minecraft:cobblestone"),"preserve unrelated player edit");
  check(!StructurePlacementJournalPolicy.shouldRollback("minecraft:cobblestone","minecraft:air"),"never treat air as a placed block");
  check(!StructurePlacementJournalPolicy.shouldRollback(null,"minecraft:cobblestone"),"reject missing current state");
  check(!StructurePlacementJournalPolicy.shouldRollback("minecraft:cobblestone",null),"reject missing journal state");
 }
 private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
}