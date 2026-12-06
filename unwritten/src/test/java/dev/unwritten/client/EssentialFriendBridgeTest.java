package dev.unwritten.client;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
public final class EssentialFriendBridgeTest {
 public static void main(String[] args){
  UUID online=UUID.randomUUID(),offline=UUID.randomUUID();
  var friends=new LinkedHashMap<UUID,Object>();friends.put(online,new Object());friends.put(offline,new Object());
  var api=new FakeMojangAPI(Map.of(offline,"FriendAlias"));
  var essential=new FakeEssential(new FakeConnectionManager(new FakeRelationshipManager(friends)),api);
  var resolved=new AtomicReference<String>();
  EssentialFriendBridge.requestAlias(essential,id->id.equals(online),resolved::set);
  check("FriendAlias".equals(resolved.get()),"one offline friend username resolved");
  check(offline.equals(api.requested),"connected friend is excluded before Mojang lookup");
  var selected=new AtomicReference<EssentialFriendBridge.Friend>();
  EssentialFriendBridge.requestFriend(essential,id->id.equals(online),selected::set);
  check(selected.get().id().equals(offline)&&selected.get().name().equals("FriendAlias"),"same identity retained for skin lookup");

  resolved.set(null);
  EssentialFriendBridge.requestAlias(new FakeEssential(new FakeConnectionManager(new FakeRelationshipManager(Map.of())),api),id->false,resolved::set);
  check("".equals(resolved.get()),"empty friend list falls back");

  resolved.set(null);
  EssentialFriendBridge.requestAlias(new Object(),id->false,resolved::set);
  check("".equals(resolved.get()),"API mismatch fails closed");

  var failed=new FakeMojangAPI(Map.of());
  resolved.set(null);
  EssentialFriendBridge.requestAlias(new FakeEssential(new FakeConnectionManager(new FakeRelationshipManager(Map.of(offline,new Object()))),failed),id->false,resolved::set);
  check("".equals(resolved.get()),"Mojang lookup failure falls back");
  System.out.println("EssentialFriendBridgeTest OK");
 }
 public static final class FakeEssential {
  private final FakeConnectionManager manager;private final FakeMojangAPI api;
  public FakeEssential(FakeConnectionManager manager,FakeMojangAPI api){this.manager=manager;this.api=api;}
  public FakeConnectionManager getConnectionManager(){return manager;}
  public FakeMojangAPI mojangAPI(){return api;}
 }
 public static final class FakeConnectionManager {
  private final FakeRelationshipManager relationships;
  public FakeConnectionManager(FakeRelationshipManager relationships){this.relationships=relationships;}
  public FakeRelationshipManager getRelationshipManager(){return relationships;}
 }
 public static final class FakeRelationshipManager {
  private final Map<UUID,Object> friends;
  public FakeRelationshipManager(Map<UUID,Object> friends){this.friends=friends;}
  public Map<UUID,Object> getFriends(){return friends;}
 }
 public static final class FakeMojangAPI {
  private final Map<UUID,String> names;UUID requested;
  public FakeMojangAPI(Map<UUID,String> names){this.names=names;}
  public CompletableFuture<String> getName(UUID id){requested=id;String name=names.get(id);return name==null?CompletableFuture.failedFuture(new IllegalStateException("unknown friend")):CompletableFuture.completedFuture(name);}
 }
 private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
}
