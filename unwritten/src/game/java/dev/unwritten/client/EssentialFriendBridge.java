package dev.unwritten.client;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import dev.unwritten.FriendAliasPolicy;
import net.minecraft.client.Minecraft;

/** Read-only optional Essential integration, with no account/session-token access. */
public final class EssentialFriendBridge {
 /** Checks the loaded real Essential API without opening accounts or accessing friend data. */
 public static boolean apiShape(){
  try{
   Class<?> t=Class.forName("gg.essential.Essential",false,EssentialFriendBridge.class.getClassLoader());
   t.getMethod("getInstance");
   var relationships=t.getMethod("getConnectionManager").getReturnType().getMethod("getRelationshipManager").getReturnType();
   if(!Map.class.isAssignableFrom(relationships.getMethod("getFriends").getReturnType()))return false;
   java.lang.reflect.Method method;
   try{method=t.getMethod("mojangAPI");}catch(NoSuchMethodException e){method=t.getMethod("getMojangAPI");}
   return CompletableFuture.class.isAssignableFrom(method.getReturnType().getMethod("getName",UUID.class).getReturnType());
  }catch(ReflectiveOperationException|LinkageError|RuntimeException e){return false;}
 }
 record Friend(UUID id,String name){}
 static void requestFriend(Consumer<Friend> completion){
  try{
   Class<?> type=Class.forName("gg.essential.Essential",false,EssentialFriendBridge.class.getClassLoader());
   Object essential=type.getMethod("getInstance").invoke(null);
   var mc=Minecraft.getInstance();var connection=mc.getConnection();
   UUID self=mc.getGameProfile().id();
   requestFriend(essential,id->id.equals(self)||(connection!=null&&connection.getPlayerInfo(id)!=null),completion);
  }catch(ReflectiveOperationException|LinkageError|RuntimeException ex){completion.accept(null);}
 }
 static void requestAlias(Object essential,Predicate<UUID> connected,Consumer<String> completion){
  if(completion!=null)requestFriend(essential,connected,friend->completion.accept(friend==null?"":friend.name()));
 }
 static void requestFriend(Object essential,Predicate<UUID> connected,Consumer<Friend> completion){
  if(completion==null)return;
  CompletableFuture<Friend> answer=new CompletableFuture<>();
  answer.completeOnTimeout(null,3500,TimeUnit.MILLISECONDS).whenComplete((friend,error)->completion.accept(error==null?friend:null));
  try{
   Object manager=essential.getClass().getMethod("getConnectionManager").invoke(essential);
   Object relationships=manager.getClass().getMethod("getRelationshipManager").invoke(manager);
   Object value=relationships.getClass().getMethod("getFriends").invoke(relationships);
   if(!(value instanceof Map<?,?> friends)||friends.isEmpty()){answer.complete(null);return;}
   var candidates=new ArrayList<UUID>();
   for(Object key:friends.keySet())if(key instanceof UUID id&&!connected.test(id))candidates.add(id);
   Collections.shuffle(candidates,ThreadLocalRandom.current());
   if(candidates.isEmpty()){answer.complete(null);return;}
   Object api;
   try{api=essential.getClass().getMethod("mojangAPI").invoke(essential);}
   catch(NoSuchMethodException legacy){api=essential.getClass().getMethod("getMojangAPI").invoke(essential);}
   resolve(api,candidates,0,answer);
  }catch(ReflectiveOperationException|LinkageError|RuntimeException ex){answer.complete(null);}
 }
 private static void resolve(Object api,List<UUID> candidates,int index,CompletableFuture<Friend> answer){
  if(answer.isDone())return;
  if(index>=Math.min(candidates.size(),3)){answer.complete(null);return;}
  UUID id=candidates.get(index);
  try{
   Object result=api.getClass().getMethod("getName",UUID.class).invoke(api,id);
   if(!(result instanceof CompletableFuture<?> future)){resolve(api,candidates,index+1,answer);return;}
   future.whenComplete((name,error)->{
    if(error==null&&name instanceof String s&&FriendAliasPolicy.valid(s))answer.complete(new Friend(id,s));
    else resolve(api,candidates,index+1,answer);
   });
  }catch(ReflectiveOperationException|LinkageError|RuntimeException ex){resolve(api,candidates,index+1,answer);}
 }
 private EssentialFriendBridge(){}
}
