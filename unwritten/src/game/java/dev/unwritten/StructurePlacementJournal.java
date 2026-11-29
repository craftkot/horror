package dev.unwritten;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/**
 * Write-ahead journal for player-triggered story structures.
 * Every target is journaled and forced to disk before its block is placed.
 * An interrupted transaction is rolled back on the next server start.
 */
final class StructurePlacementJournal {
 private static final String HEADER_V1="unwritten-placement-v1";
 private static final String HEADER="unwritten-placement-v2";
 private final Path file;
 private final FileChannel channel;
 private boolean closed;

 private StructurePlacementJournal(Path file,FileChannel channel){this.file=file;this.channel=channel;}

 static Optional<StructurePlacementJournal> begin(ServerLevel level){
  try{
   Path directory=level.getServer().getWorldPath(LevelResource.ROOT).resolve("unwritten").resolve("placement-journal");
   Files.createDirectories(directory);
   Path file=directory.resolve(UUID.randomUUID()+".journal");
   String header=HEADER+"\n"+level.dimension().identifier()+"\n";
   Files.writeString(file,header,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);
   try(FileChannel force=FileChannel.open(file,StandardOpenOption.WRITE)){force.force(true);}
   FileChannel channel=FileChannel.open(file,StandardOpenOption.WRITE,StandardOpenOption.APPEND);
   return Optional.of(new StructurePlacementJournal(file,channel));
  }catch(IOException ex){
   LogUtils.getLogger().warn("Unwritten: could not begin structure placement journal",ex);
   return Optional.empty();
  }
 }

 boolean record(BlockPos pos,BlockState state){
  if(closed)return false;
  String id=BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
  String line=pos.getX()+","+pos.getY()+","+pos.getZ()+","+id+"|*\n";
  long start=-1;
  try{
   start=channel.size();
   ByteBuffer buffer=StandardCharsets.UTF_8.encode(line);
   while(buffer.hasRemaining())channel.write(buffer);
   channel.force(true);
   return true;
  }catch(IOException ex){
   try{if(start>=0){channel.truncate(start);channel.force(true);}}catch(IOException truncateError){ex.addSuppressed(truncateError);}
   LogUtils.getLogger().warn("Unwritten: could not persist structure placement intent",ex);
   return false;
  }
 }

 boolean confirm(BlockPos pos,BlockState state){
  if(closed)return false;
  String id=BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
  String line=pos.getX()+","+pos.getY()+","+pos.getZ()+","+id+"|"+stateSignature(state)+"\n";
  long start=-1;
  try{
   start=channel.size();
   ByteBuffer buffer=StandardCharsets.UTF_8.encode(line);
   while(buffer.hasRemaining())channel.write(buffer);
   channel.force(true);
   return true;
  }catch(IOException ex){
   try{if(start>=0){channel.truncate(start);channel.force(true);}}catch(IOException truncateError){ex.addSuppressed(truncateError);}
   LogUtils.getLogger().warn("Unwritten: could not persist final structure block state",ex);
   return false;
  }
 }

 boolean commit(ServerLevel level){
  closeChannel();
  try{
   level.getChunkSource().save(true);
   Files.deleteIfExists(file);
   return true;
  }catch(IOException|RuntimeException ex){
   LogUtils.getLogger().warn("Unwritten: structure chunks could not be flushed; rollback journal retained",ex);
   return false;
  }
 }

 void rollback(ServerLevel level){
  closeChannel();
  rollbackFile(level,file);
 }

 private void closeChannel(){
  if(closed)return;
  closed=true;
  try{channel.close();}catch(IOException ex){LogUtils.getLogger().warn("Unwritten: could not close placement journal",ex);}
 }

 static void onServerStarted(ServerStartedEvent event){
  recover(event.getServer());
 }

 static void recover(MinecraftServer server){
  Path directory=server.getWorldPath(LevelResource.ROOT).resolve("unwritten").resolve("placement-journal");
  if(!Files.isDirectory(directory))return;
  try(var files=Files.list(directory)){
   files.filter(path->path.getFileName().toString().endsWith(".journal")).forEach(path->{
    try{
     List<String> lines=Files.readAllLines(path,StandardCharsets.UTF_8);
     if(lines.size()<2||lines.size()>1026||(!HEADER.equals(lines.get(0))&&!HEADER_V1.equals(lines.get(0))))throw new IOException("Unknown journal format or excessive entry count");
     String[] parts=lines.get(1).split(":",2);
     if(parts.length!=2)throw new IOException("Invalid dimension id");
     Identifier dimension=Identifier.fromNamespaceAndPath(parts[0],parts[1]);
     ServerLevel level=server.getLevel(ResourceKey.create(Registries.DIMENSION,dimension));
     if(level==null){LogUtils.getLogger().warn("Unwritten: retaining placement journal for unavailable dimension {}",dimension);return;}
     rollbackLines(level,lines.subList(2,lines.size()),HEADER_V1.equals(lines.get(0)));
     level.getChunkSource().save(true);
     Files.deleteIfExists(path);
     LogUtils.getLogger().warn("Unwritten: rolled back interrupted structure placement in {}",dimension);
    }catch(Exception ex){LogUtils.getLogger().error("Unwritten: could not recover placement journal {}",path,ex);}
   });
  }catch(IOException ex){LogUtils.getLogger().error("Unwritten: could not scan structure placement journals",ex);}
 }

 private static void rollbackFile(ServerLevel level,Path file){
  try{
   List<String> lines=Files.readAllLines(file,StandardCharsets.UTF_8);
   if(lines.size()<2||(!HEADER.equals(lines.get(0))&&!HEADER_V1.equals(lines.get(0))))throw new IOException("Unknown journal format");
   rollbackLines(level,lines.subList(2,lines.size()),HEADER_V1.equals(lines.get(0)));
   level.getChunkSource().save(true);
   Files.deleteIfExists(file);
  }catch(IOException|RuntimeException ex){LogUtils.getLogger().error("Unwritten: structure rollback deferred to next startup",ex);}
 }

 private static void rollbackLines(ServerLevel level,List<String> lines,boolean legacy){
  var processed=new HashSet<BlockPos>();
  for(int i=lines.size()-1;i>=0;i--){
   try{
    String[] fields=lines.get(i).split(",",4);
    if(fields.length!=4)continue;
    int x=Integer.parseInt(fields[0]),y=Integer.parseInt(fields[1]),z=Integer.parseInt(fields[2]);
    if(Math.abs((long)x)>29_999_984L||Math.abs((long)z)>29_999_984L||level.isOutsideBuildHeight(y))continue;
    String expectedId=fields[3],expectedSignature="";
    if(!legacy){
     int separator=fields[3].indexOf('|');
     if(separator<=0)continue;
     expectedId=fields[3].substring(0,separator);
     expectedSignature=fields[3].substring(separator+1);
    }
    String[] idParts=expectedId.split(":",2);
    if(idParts.length!=2)continue;
    Identifier id=Identifier.fromNamespaceAndPath(idParts[0],idParts[1]);
    var expected=BuiltInRegistries.BLOCK.getValue(id);
    if(expected==null||expected==Blocks.AIR)continue;
    BlockPos pos=new BlockPos(x,y,z);
    if(!processed.add(pos))continue;
    level.getChunkSource().getChunk(x>>4,z>>4,ChunkStatus.FULL,true);
    BlockState actualState=level.getBlockState(pos);
    String actualId=BuiltInRegistries.BLOCK.getKey(actualState.getBlock()).toString();
    boolean matches=legacy||expectedSignature.equals("*")
     ? StructurePlacementJournalPolicy.shouldRollback(actualId,expectedId)
     : StructurePlacementJournalPolicy.shouldRollback(actualId,stateSignature(actualState),expectedId,expectedSignature);
    if(matches)level.setBlock(pos,Blocks.AIR.defaultBlockState(),2);
   }catch(RuntimeException ex){
    LogUtils.getLogger().warn("Unwritten: skipping malformed placement journal entry",ex);
   }
  }
 }

 private static String stateSignature(BlockState state){
  var values=new StringJoiner(",");
  for(Property<?> property:state.getBlock().getStateDefinition().getProperties())
   values.add(property.getName()+"="+propertyValue(property,state));
  return values.toString();
 }
 private static <T extends Comparable<T>> String propertyValue(Property<T> property,BlockState state){
  return property.getName(state.getValue(property));
 }
 private StructurePlacementJournal(){throw new AssertionError();}
}
