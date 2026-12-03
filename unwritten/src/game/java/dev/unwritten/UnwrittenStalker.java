package dev.unwritten;

import com.github.alexmodguy.alexscaves.server.entity.living.WatcherEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.level.Level;

/**
 * Uses Alex's Caves' original Watcher entity/model/animation contract.
 * Possession is explicitly disabled; chase ownership stays in ChaseEncounter.
 */
final class UnwrittenStalker extends WatcherEntity {
 UnwrittenStalker(EntityType<? extends WatcherEntity> type, Level level) {
  super(type, level);
  setCanPickUpLoot(false);
 }

 @Override
 protected void registerGoals() {
  // ChaseEncounter owns target selection. Restore actual contact attacks.
  this.goalSelector.addGoal(1,new MeleeAttackGoal(this,1.2,false));
 }

 @Override
 public boolean canPossessTargetEntity(Entity entity) {
  return false;
 }

 @Override
 public boolean attemptPossession(LivingEntity living) {
  return false;
 }

 @Override
 public boolean shouldBeSaved() {
  return false;
 }
}
