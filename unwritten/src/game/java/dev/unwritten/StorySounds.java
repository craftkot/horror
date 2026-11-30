package dev.unwritten;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Original sound assets, bundled in the normal mod jar. */
final class StorySounds {
 private static final DeferredRegister<SoundEvent> SOUNDS=DeferredRegister.create(BuiltInRegistries.SOUND_EVENT,"unwritten");
 static final DeferredHolder<SoundEvent,SoundEvent> REVEAL=SOUNDS.register("stalker.reveal",
  ()->SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("unwritten","stalker.reveal")));
 static void register(IEventBus modBus){SOUNDS.register(modBus);}
 private StorySounds(){}
}
