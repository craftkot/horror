package dev.unwritten;

import com.github.alexmodguy.alexscaves.server.entity.living.WatcherEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Dedicated registered mob identity for The Unwritten's bounded chase encounters. */
final class StalkerEntityRegistry {
 private static final String MOD_ID = "unwritten";
 private static final DeferredRegister<EntityType<?>> TYPES =
     DeferredRegister.create(BuiltInRegistries.ENTITY_TYPE, MOD_ID);

 static final DeferredHolder<EntityType<?>, EntityType<UnwrittenStalker>> STALKER =
     TYPES.register("stalker", () -> EntityType.Builder
         .of(UnwrittenStalker::new, MobCategory.MONSTER)
         .sized(.9f, 1.9f)
         .clientTrackingRange(8)
         .build(ResourceKey.create(Registries.ENTITY_TYPE,
             Identifier.fromNamespaceAndPath(MOD_ID, "stalker"))));

 static void register(IEventBus modBus) {
  TYPES.register(modBus);
  modBus.addListener(StalkerEntityRegistry::attributes);
 }

 private static void attributes(EntityAttributeCreationEvent event) {
  event.put(STALKER.get(), WatcherEntity.createAttributes()
      .add(Attributes.MOVEMENT_SPEED, .28)
      .add(Attributes.MAX_HEALTH, 24.0)
      .add(Attributes.ATTACK_DAMAGE, 4.0)
      .add(Attributes.FOLLOW_RANGE, 48.0)
      .build());
 }

 @EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
 private static final class ClientEvents {
  @SubscribeEvent
  static void renderers(EntityRenderersEvent.RegisterRenderers event) {
   event.registerEntityRenderer(STALKER.get(), StalkerRenderer::new);
  }
 }

 private StalkerEntityRegistry() {}
}
