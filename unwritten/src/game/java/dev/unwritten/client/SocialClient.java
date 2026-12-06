package dev.unwritten.client;
import dev.unwritten.SocialPayload;
import dev.unwritten.FriendAliasPayload;
import dev.unwritten.FriendAliasRequestPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.commands.Commands;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;

@EventBusSubscriber(modid="unwritten",value=Dist.CLIENT)
public final class SocialClient {
 private static ClientPacketListener consentConnection;
 private static boolean allowed;
 private static long consentEpoch;
 private static int ciFriendRequests;
 private static void reply(java.util.UUID request,String name){ClientPacketDistributor.sendToServer(new FriendAliasPayload(request,name));}
 private static boolean permitted(ClientPacketListener connection){return allowed&&connection!=null&&connection==consentConnection&&Minecraft.getInstance().getConnection()==connection;}
 @SubscribeEvent public static void tick(ClientTickEvent.Post event){
  if(consentConnection!=Minecraft.getInstance().getConnection()){allowed=false;consentConnection=null;consentEpoch++;}
 }
 @SubscribeEvent public static void commands(RegisterClientCommandsEvent event){
  event.getDispatcher().register(Commands.literal("unwrittenfriends")
   .then(Commands.literal("on").executes(c->{
    consentEpoch++;consentConnection=Minecraft.getInstance().getConnection();allowed=consentConnection!=null;
    c.getSource().sendSuccess(()->Component.translatable(allowed?"event.unwritten.friends.on":"event.unwritten.friends.off"),false);return allowed?1:0;
   }))
   .then(Commands.literal("off").executes(c->{consentEpoch++;allowed=false;consentConnection=null;SkinPresentation.clearFriends();c.getSource().sendSuccess(()->Component.translatable("event.unwritten.friends.off"),false);return 1;}))
   .then(Commands.literal("status").executes(c->{c.getSource().sendSuccess(()->Component.translatable(permitted(Minecraft.getInstance().getConnection())?"event.unwritten.friends.on":"event.unwritten.friends.off"),false);return 1;})));
 }
 @SubscribeEvent
 public static void register(RegisterClientPayloadHandlersEvent event){
  event.register(dev.unwritten.SkinPayload.TYPE,(payload,context)->SkinPresentation.bind(payload.alias(),payload.source()));
  event.register(FriendAliasRequestPayload.TYPE,(payload,context)->{
   var mc=Minecraft.getInstance();var connection=mc.getConnection();
   // In the disposable two-client CI only, exercise the accepted friend skin
   // path with a known local skin, without contacting real accounts.
   if(Boolean.getBoolean("unwritten.clientWorldSmoke")&&mc.player!=null&&connection!=null
       &&mc.player.getGameProfile().name().equals("UnwrittenCI")&&++ciFriendRequests==2){
    var own=connection.getPlayerInfo(mc.player.getUUID());
    if(own!=null&&SkinPresentation.prepare(connection,payload.requestId(),"FriendAlias",own.getSkin())){
     reply(payload.requestId(),"FriendAlias");return;
    }
   }
   if(!permitted(connection)){if(connection!=null)reply(payload.requestId(),"");return;}
   long epoch=consentEpoch;
   EssentialFriendBridge.requestFriend(friend->mc.execute(()->{
    if(mc.getConnection()!=connection)return;
    if(friend==null||epoch!=consentEpoch||!permitted(connection)){reply(payload.requestId(),"");return;}
    SkinPresentation.loadFriend(friend).whenComplete((skin,error)->mc.execute(()->{
     if(mc.getConnection()!=connection)return;
     // Send a real nickname only when the matching skin is ready locally.
     if(error==null&&skin!=null&&skin.isPresent()&&epoch==consentEpoch&&permitted(connection)&&connection.getPlayerInfo(friend.id())==null
        &&SkinPresentation.prepare(connection,payload.requestId(),friend.name(),skin.get()))reply(payload.requestId(),friend.name());
     else reply(payload.requestId(),"");
    }));
   }));
  });
  event.register(dev.unwritten.TabPayload.TYPE,(payload,context)->{if(payload.begin())TabPresentation.begin(payload.target());else TabPresentation.end(payload.target(),payload.announce());});
  event.register(SocialPayload.TYPE,(payload,context)->{
   var mc=Minecraft.getInstance();
   if(mc.player==null||mc.level==null||mc.gui.screen()!=null||mc.gui.overlay()!=null)return;
   mc.gui.setScreen(new AlertScreen(()->mc.gui.setScreen(null),
       Component.translatable("disconnect.disconnected"),
       Component.translatable("event.unwritten.fakekick.reason"),
       Component.translatable("gui.back"),true));
  });
 }
 private SocialClient(){}
}
