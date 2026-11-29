package dev.unwritten;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import com.mojang.serialization.MapCodec;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;

/** Small, chunk-local landmarks. They never carve terrain or overwrite existing blocks. */
final class StoryShrineFeatures {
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
   if(!level.getBlockState(p.pos()).isAir()||!p.state().canSurvive(level,p.pos())||!level.setBlock(p.pos(),p.state(),2)){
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
 private static void add(List<Placement> plan,BlockPos site,int x,int y,int z,BlockState state){plan.add(new Placement(site.offset(x,y,z),state));}
 static final class Help implements Feature{
  static final MapCodec<Help> CODEC=MapCodec.unit(new Help());
  @Override public MapCodec<? extends Feature> codec(){return CODEC;}
  @Override public boolean place(WorldGenLevel level,ChunkGenerator generator,RandomSource random,BlockPos origin){
   BlockPos site=findFlatSite(level,origin,4);if(site==null)return false;
   var plan=new ArrayList<Placement>();
   int variant=random.nextInt(3);
   BlockState floor=variant==0?Blocks.POLISHED_DEEPSLATE.defaultBlockState():variant==1?Blocks.DEEPSLATE_BRICKS.defaultBlockState():Blocks.COBBLED_DEEPSLATE.defaultBlockState();
   BlockState wall=variant==2?Blocks.POLISHED_DEEPSLATE.defaultBlockState():Blocks.DEEPSLATE_BRICKS.defaultBlockState();
   // A compact three-chamber shrine: one nave, two side rooms and four open entrances.
   for(int x=-4;x<=4;x++)for(int z=-4;z<=4;z++){
    boolean edge=Math.abs(x)==4||Math.abs(z)==4;
    add(plan,site,x,0,z,edge?Blocks.COBBLED_DEEPSLATE.defaultBlockState():floor);
   }
   for(int y=1;y<=2;y++){
    for(int x=-4;x<=4;x++)for(int z:new int[]{-4,4}){
     if(x==0)continue;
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
   // Four corner pillars and two smaller inner supports frame the connected rooms.
   for(int x:new int[]{-4,4})for(int z:new int[]{-4,4}){
    for(int y=1;y<=3;y++)add(plan,site,x,y,z,Blocks.COBBLED_DEEPSLATE.defaultBlockState());
    add(plan,site,x,4,z,Blocks.SOUL_LANTERN.defaultBlockState());
   }
   for(int x:new int[]{-1,1})for(int z:new int[]{-3,3}){
    add(plan,site,x,1,z,wall);
    add(plan,site,x,2,z,Blocks.CHISELED_DEEPSLATE.defaultBlockState());
   }
   // The central marker and side-room relics are deterministic in shape, seeded in material.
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
 static final class Sacrifice implements Feature{
  static final MapCodec<Sacrifice> CODEC=MapCodec.unit(new Sacrifice());
  @Override public MapCodec<? extends Feature> codec(){return CODEC;}
  @Override public boolean place(WorldGenLevel level,ChunkGenerator generator,RandomSource random,BlockPos origin){
   BlockPos site=findFlatSite(level,origin);if(site==null)return false;
   var plan=new ArrayList<Placement>();
   int variant=random.nextInt(3);
   for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++){
    BlockState base=(Math.abs(x)==2||Math.abs(z)==2)?Blocks.BLACKSTONE.defaultBlockState():Blocks.SOUL_SOIL.defaultBlockState();
    if(x==0&&z==0)base=variant==0?Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState():variant==1?Blocks.CRYING_OBSIDIAN.defaultBlockState():Blocks.BASALT.defaultBlockState();
    if(Math.abs(x)==1&&Math.abs(z)==1)base=Blocks.MAGMA_BLOCK.defaultBlockState();
    add(plan,site,x,0,z,base);
   }
   for(int x:new int[]{-2,2})for(int z:new int[]{-2,2}){
    add(plan,site,x,1,z,Blocks.BASALT.defaultBlockState());
    add(plan,site,x,2,z,Blocks.POLISHED_BASALT.defaultBlockState());
    add(plan,site,x,3,z,Blocks.SOUL_LANTERN.defaultBlockState());
   }
   add(plan,site,0,1,0,variant==2?Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState():Blocks.CRYING_OBSIDIAN.defaultBlockState());
   add(plan,site,0,2,0,Blocks.SOUL_LANTERN.defaultBlockState());
   if(variant>0){
    add(plan,site,0,1,2,Blocks.SOUL_LANTERN.defaultBlockState());
    add(plan,site,0,1,-2,Blocks.SOUL_LANTERN.defaultBlockState());
   }
   return placePlan(level,plan);
  }
 }
 static final class Sacrifice implements Feature{
  static final MapCodec<Sacrifice> CODEC=MapCodec.unit(new Sacrifice());
  @Override public MapCodec<? extends Feature> codec(){return CODEC;}
  @Override public boolean place(WorldGenLevel level,ChunkGenerator generator,RandomSource random,BlockPos origin){
   BlockPos site=findFlatSite(level,origin,4);if(site==null)return false;
   var plan=new ArrayList<Placement>();
   int variant=random.nextInt(3);
   // A ritual court built from a central altar, two side cells and a broken basalt perimeter.
   for(int x=-4;x<=4;x++)for(int z=-4;z<=4;z++){
    boolean edge=Math.abs(x)==4||Math.abs(z)==4;
    BlockState base=edge?Blocks.BLACKSTONE.defaultBlockState():Blocks.SOUL_SOIL.defaultBlockState();
    if((Math.abs(x)==1&&Math.abs(z)==1)|| (x==0&&Math.abs(z)==2) || (z==0&&Math.abs(x)==2))base=Blocks.MAGMA_BLOCK.defaultBlockState();
    if(x==0&&z==0)base=variant==0?Blocks.CRYING_OBSIDIAN.defaultBlockState():variant==1?Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState():Blocks.BASALT.defaultBlockState();
    add(plan,site,x,0,z,base);
   }
   for(int y=1;y<=2;y++){
    for(int x=-4;x<=4;x++)for(int z:new int[]{-4,4})if(x!=0)add(plan,site,x,y,z,Blocks.BLACKSTONE.defaultBlockState());
    for(int z=-3;z<=3;z++)for(int x:new int[]{-4,4})if(z!=0)add(plan,site,x,y,z,Blocks.BLACKSTONE.defaultBlockState());
   }
   for(int x:new int[]{-4,4})for(int z:new int[]{-4,4}){
    for(int y=1;y<=3;y++)add(plan,site,x,y,z,Blocks.BASALT.defaultBlockState());
    add(plan,site,x,4,z,Blocks.SOUL_LANTERN.defaultBlockState());
   }
   for(int x:new int[]{-1,1})for(int z:new int[]{-3,3}){
    add(plan,site,x,1,z,Blocks.POLISHED_BASALT.defaultBlockState());
    add(plan,site,x,2,z,Blocks.CHAIN.defaultBlockState());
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
 private StoryShrineFeatures(){}
}
