package dev.unwritten.mixin;

import net.neoforged.fml.config.ModConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Alex's Caves Continued 1.1.3 still references ModConfig.Type.COMMON.
 * NeoForge 26.3 renamed that non-synced shared config type to LOCAL.
 * Redirect only that stale field read; do not modify or redistribute the dependency.
 */
@Mixin(targets = "com.github.alexmodguy.alexscaves.AlexsCaves")
abstract class AlexsCavesConfigCompatMixin {
 @Redirect(
     method = "<init>",
     at = @At(
         value = "FIELD",
         target = "Lnet/neoforged/fml/config/ModConfig$Type;COMMON:Lnet/neoforged/fml/config/ModConfig$Type;"
     )
 )
 private ModConfig.Type unwritten$useLocalConfigType() {
  return ModConfig.Type.LOCAL;
 }
}
