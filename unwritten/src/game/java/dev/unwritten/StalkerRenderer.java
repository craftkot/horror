package dev.unwritten;

import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.monster.zombie.ZombieModel;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.Identifier;

/**
 * Temporary renderer fallback: vanilla Husk geometry and texture.
 *
 * The original horror-mod assets are not copied here: the source projects
 * are ARR and their Minecraft versions do not match this 26.3 port.
 */
final class StalkerRenderer extends MobRenderer<UnwrittenStalker, StalkerRenderState, ZombieModel<StalkerRenderState>> {
 private static final Identifier TEXTURE =
     Identifier.fromNamespaceAndPath("minecraft", "textures/entity/zombie/husk.png");

 StalkerRenderer(EntityRendererProvider.Context context) {
  super(context, new ZombieModel<>(context.bakeLayer(ModelLayers.HUSK)), .5f);
  if (Boolean.getBoolean("unwritten.clientSmoke")) ClientSmoke.rendererReady = true;
 }

 @Override
 public Identifier getTextureLocation(StalkerRenderState state) {
  ClientSmoke.rendered();
  return TEXTURE;
 }

 @Override
 public StalkerRenderState createRenderState() {
  return new StalkerRenderState();
 }

 @Override
 public void extractRenderState(UnwrittenStalker mob, StalkerRenderState state, float partialTick) {
  super.extractRenderState(mob, state, partialTick);
  state.isAggressive = mob.isAggressive();
 }
}
