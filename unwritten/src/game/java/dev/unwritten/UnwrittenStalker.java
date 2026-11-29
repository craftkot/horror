package dev.unwritten;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.level.Level;

/** Non-persistent story mob. Its chase lifetime is controlled by ChaseEncounter. */
final class UnwrittenStalker extends Husk {
 UnwrittenStalker(EntityType<? extends Husk> type,Level level){
  super(type,level);
  setCanPickUpLoot(false);
 }
 @Override public boolean shouldBeSaved(){return false;}
}
