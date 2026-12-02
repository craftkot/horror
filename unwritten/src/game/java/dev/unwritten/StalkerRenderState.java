package dev.unwritten;

import net.minecraft.client.renderer.entity.state.ZombieRenderState;

/**
 * Uses Minecraft's registered husk render-state contract as a compatibility
 * fallback until a source-mod model can be used with explicit permission.
 */
final class StalkerRenderState extends ZombieRenderState {
}
