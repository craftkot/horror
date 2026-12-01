package dev.unwritten;

import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Optional, persistent discoveries tying the two dimensions together. */
final class LandmarkLore {
 private final Function<ServerPlayer,PlayerStateStore.State> state;
 private final BiConsumer<UUID,PlayerStateStore.State> save;
 LandmarkLore(Function<ServerPlayer,PlayerStateStore.State> state,BiConsumer<UUID,PlayerStateStore.State> save){
  this.state=state;this.save=save;
 }
 void onInteract(PlayerInteractEvent.RightClickBlock event){
  if(event.isCanceled()||event.getHand()!=InteractionHand.MAIN_HAND
      ||!(event.getEntity() instanceof ServerPlayer p)||!p.getMainHandItem().isEmpty())return;
  if(discover(p,event.getPos())){
   event.setCancellationResult(InteractionResult.SUCCESS);
   event.setCanceled(true);
  }
 }
 boolean discover(ServerPlayer p,BlockPos clicked){
  if(!p.isAlive()||p.isCreative()||p.isSpectator()||p.isRemoved()
    ||p.distanceToSqr(clicked.getX()+.5,clicked.getY()+.5,clicked.getZ()+.5)>36)return false;
  String dim=p.level().dimension().identifier().toString();
  var kind=switch(dim){
   case "unwritten:help"->PlayerHistory.Landmark.MEMORIAL;
   case "unwritten:sacrifice"->PlayerHistory.Landmark.GATE;
   default->null;
  };
  if(kind==null)return false;
  var pos=matches(p.level(),clicked,Blocks.SOUL_LANTERN)?clicked.below():clicked;
  boolean archive=recognizesArchive(p.level(),clicked,kind);
  if(!archive&&!recognizes(p.level(),pos,kind))return false;
  var s=state.apply(p);
  if(!s.history().discover(kind))return true;
  save.accept(p.getUUID(),s);
  message(p,archive?(kind==PlayerHistory.Landmark.MEMORIAL?"event.unwritten.lore.archive":"event.unwritten.lore.crypt")
   :(kind==PlayerHistory.Landmark.MEMORIAL?"event.unwritten.lore.memorial":"event.unwritten.lore.gate"));
  Apparitions.soundBehind(p,SoundEvents.AMBIENT_CAVE.value(),.55f,.65f);
  if(s.history().allLandmarks())message(p,"event.unwritten.lore.connection");
  return true;
 }
 static boolean recognizes(ServerLevel l,BlockPos p,PlayerHistory.Landmark kind){
  if(!matches(l,p.above(),Blocks.SOUL_LANTERN))return false;
  if(kind==PlayerHistory.Landmark.MEMORIAL){
   if(!matches(l,p,Blocks.CHISELED_STONE_BRICKS)||!matches(l,p.below(),Blocks.MOSSY_COBBLESTONE))return false;
   for(boolean rotate:new boolean[]{false,true}){
    boolean valid=true;
    for(int side:new int[]{-2,2}){
     BlockPos lamp=p.offset(rotate?0:side,0,rotate?side:0);
     if(!matches(l,lamp,Blocks.STONE_BRICKS)||!matches(l,lamp.above(),Blocks.SOUL_LANTERN))valid=false;
    }
    if(valid)return true;
   }
   return false;
  }
  if(!matches(l,p,Blocks.CHISELED_POLISHED_BLACKSTONE)||!matches(l,p.below(),Blocks.BLACKSTONE))return false;
  for(boolean rotate:new boolean[]{false,true}){
   BlockPos center=p.offset(rotate?-2:0,0,rotate?0:-2);
   if(!matches(l,center.above(3),Blocks.CRYING_OBSIDIAN))continue;
   boolean valid=true;
   for(int side:new int[]{-2,2}){
    BlockPos pillar=center.offset(rotate?0:side,0,rotate?side:0);
    if(!matches(l,pillar,Blocks.BASALT)||!matches(l,pillar.above(3),Blocks.BASALT))valid=false;
   }
   if(valid)return true;
  }
  return false;
 }
 /** A clue is in the annex, and only a connected two-room layout qualifies. */
 static boolean recognizesArchive(ServerLevel l,BlockPos annex,PlayerHistory.Landmark kind){
  boolean help=kind==PlayerHistory.Landmark.MEMORIAL;
  if(!l.dimension().identifier().toString().equals(help?"unwritten:help":"unwritten:sacrifice"))return false;
  Block end=help?Blocks.LODESTONE:Blocks.CHISELED_NETHER_BRICKS;
  Block start=help?Blocks.CHISELED_QUARTZ_BLOCK:Blocks.GILDED_BLACKSTONE;
  Block floor=help?Blocks.POLISHED_DEEPSLATE:Blocks.POLISHED_BLACKSTONE_BRICKS;
  if(!matches(l,annex,end)||!matches(l,annex.below(),floor))return false;
  for(int[] axis:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}){
   BlockPos main=annex.offset(axis[0]*7,0,axis[1]*7);
   if(!matches(l,main,start)||!matches(l,main.below(),floor))continue;
   boolean connected=true;
   for(int step=1;step<=6;step++){
    BlockPos door=annex.offset(axis[0]*step,0,axis[1]*step);
    if(!matches(l,door,Blocks.AIR)||!matches(l,door.above(),Blocks.AIR)
     ||l.isOutsideBuildHeight(door.below())||!l.hasChunkAt(door.getX(),door.getZ())
     ||!l.getBlockState(door.below()).isSolidRender()){connected=false;break;}
   }
   if(connected)return true;
  }
  return false;
 }
 private static boolean matches(ServerLevel level,BlockPos pos,Block block){
  return !level.isOutsideBuildHeight(pos)&&level.hasChunkAt(pos.getX(),pos.getZ())&&level.getBlockState(pos).is(block);
 }
 private static void message(ServerPlayer p,String key){p.sendSystemMessage(Component.translatable(key).withStyle(ChatFormatting.GRAY,ChatFormatting.ITALIC));}
}
