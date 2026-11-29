package dev.unwritten;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Custom procedural landmarks used by the Help and Sacrifice biome feature lists. */
final class WorldgenFeatureRegistry {
 private static final DeferredRegister<Feature<?>> FEATURES=DeferredRegister.create(Registries.FEATURE,"unwritten");
 static{
  FEATURES.register("help_shrine",StoryShrineFeatures.Help::new);
  FEATURES.register("sacrifice_shrine",StoryShrineFeatures.Sacrifice::new);
 }
 static void register(IEventBus modBus){FEATURES.register(modBus);}
 private WorldgenFeatureRegistry(){}
}
