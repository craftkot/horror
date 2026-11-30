package dev.unwritten;

import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.resources.Identifier;

/** Original asymmetric silhouette: cracked mask, hunched ribs and jointed long arms. */
final class StalkerModel extends EntityModel<StalkerRenderState> {
 static final ModelLayerLocation LAYER=new ModelLayerLocation(Identifier.fromNamespaceAndPath("unwritten","stalker"),"main");
 private final ModelPart torso,head,rightArm,leftArm,rightForearm,leftForearm,rightLeg,leftLeg,coat;
 StalkerModel(ModelPart root){
  super(root);
  torso=root.getChild("torso");head=torso.getChild("head");
  rightArm=torso.getChild("right_arm");leftArm=torso.getChild("left_arm");
  rightForearm=rightArm.getChild("forearm");leftForearm=leftArm.getChild("forearm");
  rightLeg=root.getChild("right_leg");leftLeg=root.getChild("left_leg");
  coat=torso.getChild("coat");
 }
 static LayerDefinition createLayer(){
  MeshDefinition mesh=new MeshDefinition();
  PartDefinition root=mesh.getRoot();
  PartDefinition torso=root.addOrReplaceChild("torso",CubeListBuilder.create().texOffs(16,16)
    .addBox(-3.5f,0,-2,7,11,4),PartPose.offset(0,0,0));
  PartDefinition head=torso.addOrReplaceChild("head",CubeListBuilder.create().texOffs(0,0)
    .addBox(-4,-8,-4,8,8,8),PartPose.offset(0,.5f,-.5f));
  head.addOrReplaceChild("jaw",CubeListBuilder.create().texOffs(48,0)
    .addBox(-2.5f,0,-2,5,2,4),PartPose.offset(0,-1.5f,-1));
  PartDefinition right=torso.addOrReplaceChild("right_arm",CubeListBuilder.create().texOffs(40,16)
    .addBox(-1.5f,0,-1.5f,3,7,3),PartPose.offset(-4.5f,1,0));
  right.addOrReplaceChild("forearm",CubeListBuilder.create().texOffs(40,27)
    .addBox(-1.25f,0,-1.25f,2.5f,8,2.5f),PartPose.offset(0,7,0));
  PartDefinition left=torso.addOrReplaceChild("left_arm",CubeListBuilder.create().texOffs(32,43)
    .addBox(-1.5f,0,-1.5f,3,7,3),PartPose.offset(4.5f,1,0));
  left.addOrReplaceChild("forearm",CubeListBuilder.create().texOffs(48,43)
    .addBox(-1.25f,0,-1.25f,2.5f,9,2.5f),PartPose.offset(0,7,0));
  root.addOrReplaceChild("right_leg",CubeListBuilder.create().texOffs(0,16)
    .addBox(-1.5f,0,-1.5f,3,13,3),PartPose.offset(-1.8f,11,0));
  root.addOrReplaceChild("left_leg",CubeListBuilder.create().texOffs(16,42)
    .addBox(-1.5f,0,-1.5f,3,13,3),PartPose.offset(1.8f,11,0));
  torso.addOrReplaceChild("coat",CubeListBuilder.create().texOffs(16,32)
    .addBox(-3.5f,0,0,7,8,1),PartPose.offset(0,6,2));
  return LayerDefinition.create(mesh,64,64);
 }
 /** Exercises the same baked parts and animation paths used by the actual renderer. */
 void verifyAnimation(){
  var state=new StalkerRenderState();
  state.ageInTicks=20;
  setupAnim(state);
  float idle=rightArm.xRot;
  state.walkAnimationSpeed=1;state.walkAnimationPos=0;
  setupAnim(state);
  if(!Float.isFinite(rightLeg.xRot)||Math.abs(rightLeg.xRot-leftLeg.xRot)<.5f)
   throw new IllegalStateException("Stalker walking animation did not articulate both legs");
  state.aggressive=true;
  setupAnim(state);
  if(!Float.isFinite(rightForearm.xRot)||rightArm.xRot>=idle-.5f)
   throw new IllegalStateException("Stalker aggressive animation did not articulate arms");
 }
 @Override public void setupAnim(StalkerRenderState state){
  super.setupAnim(state);
  float time=state.ageInTicks;
  float speed=Math.clamp(state.walkAnimationSpeed,0f,1f);
  float stride=(float)Math.cos(state.walkAnimationPos*.75f);
  float breath=(float)Math.sin(time*.12f);
  torso.xRot=.10f+(state.aggressive?.20f:0f)+breath*.015f;
  torso.zRot=(float)Math.sin(time*.08f)*.035f;
  head.yRot=state.yRot*(float)Math.PI/180f;
  head.xRot=state.xRot*(float)Math.PI/180f-torso.xRot;
  head.zRot=.10f+(float)Math.sin(time*.07f)*.08f;
  rightLeg.xRot=stride*.95f*speed;
  leftLeg.xRot=-stride*.95f*speed;
  rightArm.xRot=-stride*.65f*speed-.12f;
  leftArm.xRot=stride*.55f*speed-.22f;
  rightArm.zRot=.10f;leftArm.zRot=-.15f;
  rightForearm.xRot=-.22f+breath*.06f;
  leftForearm.xRot=-.40f-breath*.05f;
  coat.xRot=.10f+speed*.28f+stride*.07f;
  if(state.aggressive){
   rightArm.xRot-=.75f;leftArm.xRot-=.50f;
   rightForearm.xRot-=.32f;leftForearm.xRot-=.22f;
   head.zRot+=.12f;
  }
 }
}
