package dev.unwritten.client;
import java.util.*;
import java.util.concurrent.*;
import com.mojang.authlib.GameProfile;
import dev.unwritten.SkinLinks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.world.entity.player.PlayerSkin;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Local skin links for online donors and preloaded public profiles of consenting viewers' Essential friends. */
@EventBusSubscriber(modid="unwritten",value=Dist.CLIENT)
public final class SkinPresentation {
 private static final SkinLinks links=new SkinLinks();
 private static final Map<UUID,PlayerSkin> cached=new HashMap<>();
 private static ClientPacketListener session;
 private static final FriendSkinCache<PlayerSkin> friends=new FriendSkinCache<>();
 private static ClientPacketListener connection(){
  var now=Minecraft.getInstance().getConnection();
  if(now!=session){links.clear();cached.clear();friends.clear();session=now;}
  return now;
 }
 static CompletableFuture<Optional<PlayerSkin>> loadFriend(EssentialFriendBridge.Friend friend){
  var mc=Minecraft.getInstance();
  // Vanilla public-profile lookup runs away from the render thread; the actual
  // skin download is managed by the game's texture cache.
  return CompletableFuture.supplyAsync(()->mc.services().profileResolver().fetchById(friend.id()))
   .thenComposeAsync(profile->{
    if(profile.isEmpty())return CompletableFuture.completedFuture(Optional.<PlayerSkin>empty());
    GameProfile p=profile.get();
    if(!p.id().equals(friend.id())||!p.name().equalsIgnoreCase(friend.name()))return CompletableFuture.completedFuture(Optional.<PlayerSkin>empty());
    return mc.getSkinManager().get(p);
   },mc).completeOnTimeout(Optional.empty(),5500,TimeUnit.MILLISECONDS).exceptionally(error->Optional.empty());
 }
 static boolean prepare(ClientPacketListener expected,UUID alias,String name,PlayerSkin skin){
  if(expected==null||connection()!=expected||skin==null||expected.getPlayerInfo(alias)!=null)return false;
  friends.prepare(alias,name,skin,System.nanoTime());return true;
 }
 static void clearFriends(){friends.clear();}
 public static void bind(UUID alias,UUID source){
  var connection=connection();
  if(connection==null||connection.getPlayerInfo(alias)==null||connection.getPlayerInfo(source)==null)return;
  var local=Minecraft.getInstance().player;
  if(local!=null&&alias.equals(local.getUUID()))return;
  if(links.bind(alias,source))resolve(alias);
 }
 public static PlayerSkin resolve(UUID alias){
  var connection=connection();if(connection==null)return null;
  var info=connection.getPlayerInfo(alias);
  if(info!=null){var skin=friends.resolve(alias,info.getProfile().name(),System.nanoTime());if(skin!=null)return skin;}
  var source=links.source(alias);
  if(source==null)return null;
  var donor=connection.getPlayerInfo(source);
  if(donor!=null){
   var skin=donor.getSkin();
   if(skin!=null)cached.put(alias,skin);
  }
  return cached.get(alias);
 }
 @SubscribeEvent
 public static void tick(ClientTickEvent.Post event){
  var connection=connection();
  if(connection==null)return;
  friends.retain(id->{var info=connection.getPlayerInfo(id);return info==null?null:info.getProfile().name();},System.nanoTime());
  links.retain(id->connection.getPlayerInfo(id)!=null);
  cached.keySet().removeIf(id->links.source(id)==null);
 }
 private SkinPresentation(){}
}
