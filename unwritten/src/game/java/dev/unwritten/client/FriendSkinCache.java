package dev.unwritten.client;
import java.util.*;
import java.util.function.Function;

/** Correlates a local preloaded skin with a single server-generated synthetic request ID. */
final class FriendSkinCache<T>{
 private static final long TTL=15_000_000_000L;
 private record Entry<T>(String name,T skin,long created,boolean seen){}
 private final Map<UUID,Entry<T>> entries=new LinkedHashMap<>();
 void prepare(UUID alias,String name,T skin,long now){
  if(entries.size()>=8)entries.remove(entries.keySet().iterator().next());
  entries.put(alias,new Entry<>(name,skin,now,false));
 }
 T resolve(UUID alias,String name,long now){
  var entry=entries.get(alias);if(entry==null)return null;
  if(!entry.name().equals(name)||(!entry.seen()&&now-entry.created()>TTL)){entries.remove(alias);return null;}
  if(!entry.seen())entries.put(alias,new Entry<>(entry.name(),entry.skin(),entry.created(),true));
  return entry.skin();
 }
 void retain(Function<UUID,String> profileName,long now){
  var it=entries.entrySet().iterator();
  while(it.hasNext()){
   var pair=it.next();var entry=pair.getValue();var name=profileName.apply(pair.getKey());
   if(name==null){if(entry.seen()||now-entry.created()>TTL)it.remove();}
   else if(!entry.name().equals(name))it.remove();
   else if(!entry.seen())pair.setValue(new Entry<>(entry.name(),entry.skin(),entry.created(),true));
  }
 }
 void clear(){entries.clear();}
}
