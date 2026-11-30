package dev.unwritten;

import net.minecraft.commands.Commands;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.testframework.conf.FrameworkConfiguration;

/** Loaded only when the optional development test-framework mod is present. */
final class GameTestBootstrap {
    static void init(IEventBus modBus, ModContainer container) {
        var framework = FrameworkConfiguration.builder(Identifier.fromNamespaceAndPath("unwritten", "tests")).build().create();
        framework.init(modBus, container);
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> {
            var node = Commands.literal("unwritten_tests");
            framework.registerCommands(node);
            event.getDispatcher().register(node);
        });
    }

    private GameTestBootstrap() {}
}
