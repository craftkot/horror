package dev.unwritten;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.monster.Husk;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Dedicated registered mob identity for The Unwritten's bounded chase encounter. */
final class StalkerEntityRegistry {
 private static final String MOD_ID="unwritten";
 private static final DeferredRegister<EntityType<?>> TYPES=DeferredRegister.create(BuiltInRegistries.ENTITY_TYPE,MOD_ID);
 static final DeferredHolder<EntityType<?>,EntityType<UnwrittenStalker>> STALKER=TYPES.register("stalker",()->EntityType.Builder.of(UnwrittenStalker::new,MobCategory.MONSTER).sized(.6f,1.95f).clientTrackingRange(8).build(ResourceKey.create(Registries.ENTITY_TYPE,Identifier.fromNamespaceAndPath(MOD_ID,"stalker"))));
 static void register(IEventBus modBus){
  TYPES.register(modBus);
  modBus.addListener(StalkerEntityRegistry::attributes);
 }
 private static void attributes(EntityAttributeCreationEvent event){
  event.put(STALKER.get(),Husk.createAttributes().build());
 }
 @EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
 private static final class ClientEvents {
  @SubscribeEvent
  static void renderers(EntityRenderersEvent.RegisterRenderers event){
   event.registerEntityRenderer(STALKER.get(),net.minecraft.client.renderer.entity.HuskRenderer::new);
  }
 }
 private StalkerEntityRegistry(){}
}
