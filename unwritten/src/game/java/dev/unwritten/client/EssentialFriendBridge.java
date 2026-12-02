package dev.unwritten.client;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Predicate;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;

/** Optional, reflection-only bridge: Unwritten never links against Essential classes. */
final class EssentialFriendBridge {
 static void requestAlias(Consumer<String> completion){
  if(completion==null)return;
  try{
   Class<?> essentialClass=Class.forName("gg.essential.Essential",false,EssentialFriendBridge.class.getClassLoader());
   Object essential=essentialClass.getMethod("getInstance").invoke(null);
   var mc=Minecraft.getInstance();
   var connection=mc.getConnection();
   requestAlias(essential,id->connection!=null&&connection.getPlayerInfo(id)!=null,completion);
  }catch(ReflectiveOperationException|LinkageError|RuntimeException ex){
   LogUtils.getLogger().debug("Unwritten: Essential friend alias unavailable; using built-in social identities ({})",ex.toString());
   completion.accept("");
  }
 }

 static void requestAlias(Object essential,Predicate<UUID> connected,Consumer<String> completion){
  if(completion==null)return;
  var finished=new AtomicBoolean();
  Consumer<String> finish=name->{if(finished.compareAndSet(false,true))completion.accept(name==null?"":name);};
  try{
   Object manager=essential.getClass().getMethod("getConnectionManager").invoke(essential);
   Object relationships=manager.getClass().getMethod("getRelationshipManager").invoke(manager);
   Object value=relationships.getClass().getMethod("getFriends").invoke(relationships);
   if(!(value instanceof Map<?,?> friends)||friends.isEmpty()){finish.accept("");return;}
   var candidates=new ArrayList<UUID>();
   for(Object key:friends.keySet())if(key instanceof UUID id&&!connected.test(id))candidates.add(id);
   if(candidates.isEmpty()){finish.accept("");return;}
   Collections.shuffle(candidates,ThreadLocalRandom.current());
   Object api=essential.getClass().getMethod("getMojangAPI").invoke(essential);
   Object result=api.getClass().getMethod("getName",UUID.class).invoke(api,candidates.getFirst());
   if(!(result instanceof CompletableFuture<?> future)){finish.accept("");return;}
   future.whenComplete((name,error)->finish.accept(error==null&&name instanceof String?(String)name:""));
  }catch(ReflectiveOperationException|LinkageError|RuntimeException ex){
   finish.accept("");
  }
 }
 private EssentialFriendBridge(){}
}
