package dev.unwritten;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Codecs for the two custom procedural landmark feature types. */
final class WorldgenFeatureRegistry {
 private static final DeferredRegister<MapCodec<? extends Feature>> FEATURE_TYPES=DeferredRegister.create(Registries.FEATURE_TYPE,"unwritten");
 static{
  FEATURE_TYPES.register("help_shrine",()->StoryShrineFeatures.Help.CODEC);
  FEATURE_TYPES.register("sacrifice_shrine",()->StoryShrineFeatures.Sacrifice.CODEC);
  FEATURE_TYPES.register("help_memorial",()->StoryShrineFeatures.HelpMemorial.CODEC);
  FEATURE_TYPES.register("sacrifice_gate",()->StoryShrineFeatures.SacrificeGate.CODEC);
 }
 static void register(IEventBus modBus){FEATURE_TYPES.register(modBus);}
 private WorldgenFeatureRegistry(){}
}
