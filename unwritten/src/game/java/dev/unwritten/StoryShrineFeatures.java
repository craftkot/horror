package dev.unwritten;

import java.util.ArrayList;
import java.util.List;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;

/** Chunk-local multi-room landmarks. They never carve terrain or overwrite existing blocks. */
final class StoryShrineFeatures {
 private static final Logger LOGGER=LogUtils.getLogger();
 private record Placement(BlockPos pos,BlockState state){}
 private static BlockPos findFlatSite(WorldGenLevel level,BlockPos origin,int radius){
  int chunkX=origin.getX()>>4,chunkZ=origin.getZ()>>4;
  int minX=(chunkX<<4)+6,minZ=(chunkZ<<4)+6;
  for(int x=minX;x<=minX+4;x++)for(int z=minZ;z<=minZ+4;z++){
   int surfaceY=level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,new BlockPos(x,level.getMinY(),z)).getY();
   if(level.isOutsideBuildHeight(surfaceY)||level.isOutsideBuildHeight(surfaceY+4))continue;
   boolean flat=true;
   for(int dx=-radius;dx<=radius&&flat;dx++)for(int dz=-radius;dz<=radius;dz++){
    BlockPos floor=new BlockPos(x+dx,surfaceY-1,z+dz);
    if(level.isOutsideBuildHeight(floor)||!level.getBlockState(floor).isSolidRender()||!level.getFluidState(floor).isEmpty()){flat=false;break;}
    for(int dy=0;dy<=4;dy++){
     BlockPos clear=floor.above(dy+1);
     if(!level.getBlockState(clear).isAir()||!level.getFluidState(clear).isEmpty()){flat=false;break;}
    }
    if(!flat)break;
    int otherY=level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,new BlockPos(x+dx,level.getMinY(),z+dz)).getY();
    if(otherY!=surfaceY){flat=false;break;}
   }
   if(flat)return new BlockPos(x,surfaceY,z);
  }
  return null;
 }
 private static boolean placePlan(WorldGenLevel level,List<Placement> plan){
  var placed=new ArrayList<Placement>();
  for(Placement p:plan){
   var existing=level.getBlockState(p.pos());
   String rejection=null;
   if(!existing.isAir())rejection="occupied by "+existing;
   else if(!p.state().canSurvive(level,p.pos()))rejection="state cannot survive";
   else if(!level.setBlock(p.pos(),p.state(),2))rejection="setBlock rejected the placement";
   if(rejection!=null){
    LOGGER.warn("Unwritten shrine placement rejected {} at {}: {}",p.state(),p.pos(),rejection);
    for(int i=placed.size()-1;i>=0;i--){
     Placement old=placed.get(i);
     if(level.getBlockState(old.pos()).equals(old.state()))level.setBlock(old.pos(),Blocks.AIR.defaultBlockState(),2);
    }
    return false;
   }
   placed.add(p);
  }
  return true;
 }
 private static void add(List<Placement> plan,BlockPos site,int x,int y,int z,BlockState state){
  plan.add(new Placement(site.offset(x,y,z),state));
 }

 static final class Help implements Feature {
  static final MapCodec<Help> CODEC=MapCodec.unit(new Help());
  @Override public MapCodec<? extends Feature> codec(){return CODEC;}
  @Override public boolean place(WorldGenLevel level,ChunkGenerator generator,RandomSource random,BlockPos origin){
   BlockPos site=findFlatSite(level,origin,4);
   if(site==null)return false;
   var plan=new ArrayList<Placement>();
   int variant=random.nextInt(3);
   BlockState floor=variant==0?Blocks.POLISHED_DEEPSLATE.defaultBlockState():variant==1?Blocks.DEEPSLATE_BRICKS.defaultBlockState():Blocks.COBBLED_DEEPSLATE.defaultBlockState();
   BlockState wall=variant==2?Blocks.POLISHED_DEEPSLATE.defaultBlockState():Blocks.DEEPSLATE_BRICKS.defaultBlockState();

   // One nave and two side chambers, connected by open doorways.
   for(int x=-4;x<=4;x++)for(int z=-4;z<=4;z++){
    boolean edge=Math.abs(x)==4||Math.abs(z)==4;
    add(plan,site,x,0,z,edge?Blocks.COBBLED_DEEPSLATE.defaultBlockState():floor);
   }
   for(int y=1;y<=2;y++){
    for(int x=-4;x<=4;x++)for(int z:new int[]{-4,4}){
     if(x==0||Math.abs(x)==4)continue;
     add(plan,site,x,y,z,wall);
    }
    for(int z=-3;z<=3;z++)for(int x:new int[]{-4,4}){
     if(z==0)continue;
     add(plan,site,x,y,z,wall);
    }
    for(int z=-3;z<=3;z++)for(int x:new int[]{-1,1}){
     if(z==0)continue;
     add(plan,site,x,y,z,Blocks.COBBLED_DEEPSLATE.defaultBlockState());
    }
   }
   for(int x:new int[]{-4,4})for(int z:new int[]{-4,4}){
    for(int y=1;y<=3;y++)add(plan,site,x,y,z,Blocks.COBBLED_DEEPSLATE.defaultBlockState());
    add(plan,site,x,4,z,Blocks.SOUL_LANTERN.defaultBlockState());
   }
   add(plan,site,0,1,0,Blocks.CHISELED_DEEPSLATE.defaultBlockState());
   add(plan,site,0,2,0,Blocks.SOUL_LANTERN.defaultBlockState());
   add(plan,site,-3,1,0,variant==0?Blocks.CRYING_OBSIDIAN.defaultBlockState():Blocks.POLISHED_DEEPSLATE.defaultBlockState());
   add(plan,site,3,1,0,variant==1?Blocks.CRYING_OBSIDIAN.defaultBlockState():Blocks.POLISHED_DEEPSLATE.defaultBlockState());
   add(plan,site,-3,2,0,Blocks.SOUL_LANTERN.defaultBlockState());
   add(plan,site,3,2,0,Blocks.SOUL_LANTERN.defaultBlockState());
   add(plan,site,-2,1,-2,Blocks.COBWEB.defaultBlockState());
   add(plan,site,2,1,2,Blocks.COBWEB.defaultBlockState());
   add(plan,site,-2,1,2,Blocks.REDSTONE_TORCH.defaultBlockState());
   add(plan,site,2,1,-2,Blocks.REDSTONE_TORCH.defaultBlockState());
   return placePlan(level,plan);
  }
 }

 static final class Sacrifice implements Feature {
  static final MapCodec<Sacrifice> CODEC=MapCodec.unit(new Sacrifice());
  @Override public MapCodec<? extends Feature> codec(){return CODEC;}
  @Override public boolean place(WorldGenLevel level,ChunkGenerator generator,RandomSource random,BlockPos origin){
   BlockPos site=findFlatSite(level,origin,4);
   if(site==null)return false;
   var plan=new ArrayList<Placement>();
   int variant=random.nextInt(3);

   // A ritual court: broken blackstone perimeter, ash floor, four basalt pylons and side altars.
   for(int x=-4;x<=4;x++)for(int z=-4;z<=4;z++){
    boolean edge=Math.abs(x)==4||Math.abs(z)==4;
    BlockState base=edge?Blocks.BLACKSTONE.defaultBlockState():Blocks.SOUL_SOIL.defaultBlockState();
    if((Math.abs(x)==1&&Math.abs(z)==1)||(x==0&&Math.abs(z)==2)||(z==0&&Math.abs(x)==2))base=Blocks.MAGMA_BLOCK.defaultBlockState();
    if(x==0&&z==0)base=variant==0?Blocks.CRYING_OBSIDIAN.defaultBlockState():variant==1?Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState():Blocks.BASALT.defaultBlockState();
    add(plan,site,x,0,z,base);
   }
   for(int y=1;y<=2;y++){
    for(int x=-4;x<=4;x++)for(int z:new int[]{-4,4})if(x!=0&&Math.abs(x)!=4)add(plan,site,x,y,z,Blocks.BLACKSTONE.defaultBlockState());
    for(int z=-3;z<=3;z++)for(int x:new int[]{-4,4})if(z!=0)add(plan,site,x,y,z,Blocks.BLACKSTONE.defaultBlockState());
   }
   for(int x:new int[]{-4,4})for(int z:new int[]{-4,4}){
    for(int y=1;y<=3;y++)add(plan,site,x,y,z,Blocks.BASALT.defaultBlockState());
    add(plan,site,x,4,z,Blocks.SOUL_LANTERN.defaultBlockState());
   }
   for(int x:new int[]{-1,1})for(int z:new int[]{-3,3}){
    add(plan,site,x,1,z,Blocks.POLISHED_BASALT.defaultBlockState());
    add(plan,site,x,2,z,Blocks.SOUL_LANTERN.defaultBlockState());
   }
   add(plan,site,0,1,0,Blocks.CRYING_OBSIDIAN.defaultBlockState());
   add(plan,site,0,2,0,Blocks.SOUL_LANTERN.defaultBlockState());
   add(plan,site,-3,1,0,Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
   add(plan,site,3,1,0,Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
   add(plan,site,-3,2,0,Blocks.SOUL_LANTERN.defaultBlockState());
   add(plan,site,3,2,0,Blocks.SOUL_LANTERN.defaultBlockState());
   add(plan,site,0,1,-3,variant==0?Blocks.MAGMA_BLOCK.defaultBlockState():Blocks.BASALT.defaultBlockState());
   add(plan,site,0,1,3,variant==1?Blocks.MAGMA_BLOCK.defaultBlockState():Blocks.BASALT.defaultBlockState());
   return placePlan(level,plan);
  }
 }
 /** Smaller landmarks deliberately fit more natural sites than the main shrines. */
 static final class HelpMemorial implements Feature {
  static final MapCodec<HelpMemorial> CODEC=MapCodec.unit(new HelpMemorial());
  @Override public MapCodec<? extends Feature> codec(){return CODEC;}
  @Override public boolean place(WorldGenLevel level,ChunkGenerator generator,RandomSource random,BlockPos origin){
   BlockPos site=findFlatSite(level,origin,2);
   if(site==null)return false;
   var plan=new ArrayList<Placement>();
   boolean rotate=random.nextBoolean();
   for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)
    add(plan,site,x,0,z,Math.abs(x)==2||Math.abs(z)==2?Blocks.COBBLED_DEEPSLATE.defaultBlockState():Blocks.MOSSY_COBBLESTONE.defaultBlockState());
   // A sealed memorial stone and two lamps, with a broken shelter on one side.
   add(plan,site,0,1,0,Blocks.CHISELED_STONE_BRICKS.defaultBlockState());
   add(plan,site,0,2,0,Blocks.SOUL_LANTERN.defaultBlockState());
   for(int side:new int[]{-2,2}){
    add(plan,site,rotate?0:side,1,rotate?side:0,Blocks.STONE_BRICKS.defaultBlockState());
    add(plan,site,rotate?0:side,2,rotate?side:0,Blocks.SOUL_LANTERN.defaultBlockState());
   }
   for(int side:new int[]{-2,-1,1,2})for(int y=1;y<=(Math.abs(side)==2?3:2);y++)
    add(plan,site,rotate?-2:side,y,rotate?side:-2,Blocks.MOSSY_STONE_BRICKS.defaultBlockState());
   return placePlan(level,plan);
  }
 }
 static final class SacrificeGate implements Feature {
  static final MapCodec<SacrificeGate> CODEC=MapCodec.unit(new SacrificeGate());
  @Override public MapCodec<? extends Feature> codec(){return CODEC;}
  @Override public boolean place(WorldGenLevel level,ChunkGenerator generator,RandomSource random,BlockPos origin){
   BlockPos site=findFlatSite(level,origin,2);
   if(site==null)return false;
   var plan=new ArrayList<Placement>();
   boolean rotate=random.nextBoolean();
   for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)
    add(plan,site,x,0,z,Math.abs(x)==2||Math.abs(z)==2?Blocks.BLACKSTONE.defaultBlockState():Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
   for(int side:new int[]{-2,2})for(int y=1;y<=4;y++)
    add(plan,site,rotate?0:side,y,rotate?side:0,Blocks.BASALT.defaultBlockState());
   for(int side:new int[]{-1,0,1})
    add(plan,site,rotate?0:side,4,rotate?side:0,Blocks.CRYING_OBSIDIAN.defaultBlockState());
   // This is a ruined gate, not a functional portal. The center stays traversable.
   add(plan,site,rotate?2:0,1,rotate?0:2,Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState());
   add(plan,site,rotate?2:0,2,rotate?0:2,Blocks.SOUL_LANTERN.defaultBlockState());
   add(plan,site,rotate?-2:0,1,rotate?0:-2,Blocks.CRYING_OBSIDIAN.defaultBlockState());
   add(plan,site,rotate?-2:0,2,rotate?0:-2,Blocks.SOUL_LANTERN.defaultBlockState());
   return placePlan(level,plan);
  }
 }
 private StoryShrineFeatures(){}
}
