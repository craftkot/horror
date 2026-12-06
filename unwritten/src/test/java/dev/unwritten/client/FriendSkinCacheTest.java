package dev.unwritten.client;
import java.util.*;
public final class FriendSkinCacheTest {
 public static void main(String[] args){
  var cache=new FriendSkinCache<String>();UUID a=UUID.randomUUID(),b=UUID.randomUUID();
  cache.prepare(a,"FriendA","skinA",0);
  cache.retain(id->null,1);
  check(cache.resolve(b,"FriendA",1)==null,"no cross-request skin");
  check(cache.resolve(a,"FriendA",2).equals("skinA"),"skin correlates with accepted alias");
  cache.retain(id->"FriendA",20_000_000_000L);
  check(cache.resolve(a,"FriendA",21_000_000_000L).equals("skinA"),"active skin survives pending timeout");
  cache.retain(id->null,22_000_000_000L);
  check(cache.resolve(a,"FriendA",22_000_000_001L)==null,"profile removed");
  cache.prepare(b,"FriendB","skinB",0);
  check(cache.resolve(b,"FictionalName",1)==null,"rejected real alias cannot leak skin onto fictional ghost");
  cache.prepare(b,"FriendB","skinB",0);
  cache.retain(id->null,16_000_000_000L);
  check(cache.resolve(b,"FriendB",16_000_000_001L)==null,"stale request expired");
  cache.prepare(a,"FriendA","skinA",0);cache.clear();
  check(cache.resolve(a,"FriendA",1)==null,"connection cleared");
  System.out.println("FriendSkinCacheTest OK");
 }
 private static void check(boolean yes,String label){if(!yes)throw new AssertionError(label);}
}
