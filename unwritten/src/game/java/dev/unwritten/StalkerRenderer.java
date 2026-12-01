package dev.unwritten;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** Client-only renderer with a deterministic, hand-authored pixel texture. */
final class StalkerRenderer extends MobRenderer<UnwrittenStalker,StalkerRenderState,StalkerModel> {
 private static final Identifier TEXTURE=Identifier.fromNamespaceAndPath("unwritten","textures/entity/stalker");
 private static boolean textureRegistered;

 StalkerRenderer(EntityRendererProvider.Context context){
  super(context,bakeModel(context),.35f);
  registerTexture();
  if(Boolean.getBoolean("unwritten.clientSmoke"))ClientSmoke.rendererReady=true;
 }

 private static StalkerModel bakeModel(EntityRendererProvider.Context context){
  var model=new StalkerModel(context.bakeLayer(StalkerModel.LAYER));
  if(Boolean.getBoolean("unwritten.clientSmoke"))model.verifyAnimation();
  return model;
 }
 @Override public Identifier getTextureLocation(StalkerRenderState state){ClientSmoke.rendered();return TEXTURE;}
 @Override public StalkerRenderState createRenderState(){return new StalkerRenderState();}
 @Override public void extractRenderState(UnwrittenStalker mob,StalkerRenderState state,float partialTick){
  super.extractRenderState(mob,state,partialTick);
  state.aggressive=mob.isAggressive();
 }

 private static void registerTexture(){
  if(textureRegistered)return;
  NativeImage image=new NativeImage(64,64,false);
  image.fillRect(0,0,64,64,0xFF17171C);
  // Head: cracked ash mask and two recessed ember eyes.
  image.fillRect(8,8,8,8,0xFF77736D);
  image.fillRect(9,9,6,2,0xFF9B9387);
  image.fillRect(9,11,2,1,0xFF9E2630);
  image.fillRect(13,11,2,1,0xFF9E2630);
  image.fillRect(10,12,1,1,0xFF2A1014);
  image.fillRect(14,12,1,1,0xFF2A1014);
  image.fillRect(11,13,2,1,0xFF37353A);
  image.fillRect(9,14,1,1,0xFF4A4644);
  image.fillRect(14,14,1,1,0xFF4A4644);
  // Torso: soot-dark coat, pale seam and a faded red ritual mark.
  image.fillRect(20,20,8,12,0xFF29282D);
  image.fillRect(20,20,1,12,0xFF55515A);
  image.fillRect(27,20,1,12,0xFF111116);
  image.fillRect(23,21,1,10,0xFF77716B);
  image.fillRect(22,24,3,1,0xFF8A3036);
  image.fillRect(23,23,1,3,0xFF8A3036);
  image.fillRect(24,27,2,1,0xFF6C252C);
  image.fillRect(21,29,2,1,0xFF45434A);
  image.fillRect(25,30,2,1,0xFF45434A);
  // Sleeves and forearms: ragged grey wrappings over dark limbs.
  image.fillRect(44,20,4,12,0xFF35343A);
  image.fillRect(44,22,4,2,0xFF68636A);
  image.fillRect(45,26,2,1,0xFF8A3036);
  image.fillRect(36,52,4,12,0xFF302F35);
  image.fillRect(36,54,4,2,0xFF68636A);
  image.fillRect(37,59,2,1,0xFF8A3036);
  // Trousers: mismatched, ash-stained strips.
  image.fillRect(4,20,4,12,0xFF222228);
  image.fillRect(5,22,2,2,0xFF514D55);
  image.fillRect(20,52,4,12,0xFF29282F);
  image.fillRect(21,54,2,2,0xFF5C565E);
  // Geometry-specific UV accents for the articulated forearms, jaw and coat.
  image.fillRect(43,19,3,7,0xFF403E45);
  image.fillRect(43,21,3,2,0xFF706A69);
  image.fillRect(42,29,3,8,0xFF514D53);
  image.fillRect(43,34,1,3,0xFF9A8B83);
  image.fillRect(35,46,3,7,0xFF37353D);
  image.fillRect(50,45,3,9,0xFF45414A);
  image.fillRect(51,50,1,4,0xFF8A3036);
  image.fillRect(52,4,5,2,0xFF302D31);
  image.fillRect(53,4,1,1,0xFF8A3036);
  image.fillRect(17,33,7,8,0xFF222127);
  image.fillRect(17,35,1,5,0xFF615D60);
  // Outer-layer tears, exposed seams and asymmetrical stains.
  image.fillRect(40,8,8,8,0xFF242329);
  image.fillRect(42,10,2,1,0xFF77716B);
  image.fillRect(45,13,1,2,0xFF8A3036);
  image.fillRect(20,36,8,4,0xFF222127);
  image.fillRect(22,37,1,2,0xFF625C64);
  image.fillRect(26,38,1,1,0xFF8A3036);
  DynamicTexture texture=new DynamicTexture(() -> "The Unwritten Stalker",image);
  Minecraft.getInstance().getTextureManager().register(TEXTURE,texture);
  textureRegistered=true;
 }
}
