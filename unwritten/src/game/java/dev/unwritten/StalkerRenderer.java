package dev.unwritten;

import com.github.alexmodguy.alexscaves.client.render.entity.WatcherRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

/**
 * Thin adapter around Alex's Caves' original Watcher renderer.
 * Geometry, texture, glow layers and animation stay owned by the source mod.
 */
final class StalkerRenderer extends WatcherRenderer {
 StalkerRenderer(EntityRendererProvider.Context context) {
  super(context);
  if (Boolean.getBoolean("unwritten.clientSmoke")) ClientSmoke.rendererReady = true;
 }
}
