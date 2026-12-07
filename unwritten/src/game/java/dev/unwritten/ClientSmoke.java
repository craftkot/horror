package dev.unwritten;

import com.mojang.logging.LogUtils;
import dev.unwritten.client.TabPresentation;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;

/** Only active in the opt-in development client smoke run. */
@EventBusSubscriber(modid="unwritten",value=Dist.CLIENT)
final class ClientSmoke {
 private static boolean essentialApiReported;
 private static int micTicks,micScenes;
 private static boolean micLoud,micOptedOut;
 @SubscribeEvent static void essentialApiSmoke(net.neoforged.neoforge.client.event.ClientTickEvent.Post event){
  if(essentialApiReported||!Boolean.getBoolean("unwritten.essentialApiSmoke"))return;
  if(dev.unwritten.client.EssentialFriendBridge.apiShape()){
   essentialApiReported=true;com.mojang.logging.LogUtils.getLogger().info("UNWRITTEN_ESSENTIAL_REAL_API_OK");
  }
 }
 static boolean rendererReady;
 private static boolean reported;
 private static int submitted;
 private static boolean coopReported;
 private static boolean worldConnectRequested;
 private static int worldConnectTicks;
 private static UUID ghostId,copyId,pairedCopyId,offlineFriendId;
 private static boolean offlineFriendSeen,offlineFriendCleared;
 private static boolean pairedCopySeen,pairedCopyCleared,localeReported,attackAnimationReported;
 private static boolean ghostSeen,ghostCleared,hiddenSeen,copySeen,hideCleared,leakReported,friendFallbackReported;
 @SubscribeEvent
 static void socialWorldSmoke(ClientTickEvent.Post event){
  if(!Boolean.getBoolean("unwritten.clientWorldSmoke"))return;
  var mc=Minecraft.getInstance();var connection=mc.getConnection();
  if(mc.level==null||mc.player==null||connection==null)return;
  // Controlled volume samples exercise real packets, without opening a device
  // or recording anything in CI.
  if(!net.neoforged.fml.loading.FMLEnvironment.isProduction()&&mc.player.getGameProfile().name().equals("UnwrittenCI")
      &&++micTicks%MicrophonePolicy.REPORT_TICKS==0){
   net.neoforged.neoforge.client.network.ClientPacketDistributor.sendToServer(new MicPackets.State(micOptedOut?-1:micLoud?90:0,false));
  }
  var stalkers=mc.level.getEntitiesOfClass(UnwrittenStalker.class,mc.player.getBoundingBox().inflate(64));
  if(!stalkers.isEmpty())rendered();
  if(!attackAnimationReported&&stalkers.stream().anyMatch(s->s.getAnimation()==UnwrittenStalker.ANIMATION_ATTACK_0||s.getAnimation()==UnwrittenStalker.ANIMATION_ATTACK_1)){
   attackAnimationReported=true;
   LogUtils.getLogger().info("UNWRITTEN_CI_ATTACK_ANIMATION_OK");
  }
  if(!localeReported){
   boolean first=mc.player.getGameProfile().name().equals("UnwrittenCI");
   String expected=first?"Вас ведь только двое?":"There are only two of you. Right?";
   String translated=net.minecraft.network.chat.Component.translatable("event.unwritten.coop.end").getString();
   if(expected.equals(translated)){
    localeReported=true;
    LogUtils.getLogger().info("UNWRITTEN_CI_LOCALE_OK: {}",first?"ru_ru":"en_us");
   }
  }
  var listed=new ArrayList<>(connection.getListedOnlinePlayers());
  var visible=TabPresentation.filter(listed);
  var ghost=listed.stream().filter(info->SocialPolicy.isFictionalName(info.getProfile().name())).findFirst().orElse(null);
  if(mc.player.getGameProfile().name().equals("UnwrittenCI2")){
   boolean leaked=ghost!=null||listed.stream().anyMatch(info->info.getProfile().name().equals("FriendAlias"))||visible.size()!=listed.size()
       ||mc.level.players().stream().anyMatch(p->connection.getPlayerInfo(p.getUUID())!=null
           &&(SocialPolicy.isFictionalName(p.getGameProfile().name())||p.getGameProfile().name().equals("FriendAlias")
              ||p!=mc.player&&p.getGameProfile().name().equals("UnwrittenCI2")));
   if(leaked&&!leakReported){leakReported=true;LogUtils.getLogger().error("UNWRITTEN_CI_SOCIAL_LEAK");}
   return;
  }
  var peer=listed.stream().filter(info->info.getProfile().name().equals("UnwrittenCI2")).findFirst().orElse(null);
  if(peer==null)return;
  if(!ghostSeen&&ghost!=null){
   var id=ghost.getProfile().id();
   var projection=mc.level.players().stream().filter(p->p.getUUID().equals(id)).findFirst().orElse(null);
   if(projection!=null&&ghost.getSkin().equals(peer.getSkin())){
    ghostId=id;ghostSeen=true;
    LogUtils.getLogger().info("UNWRITTEN_CI_GHOST_OK: listed identity, live projection and donor skin");
    if(SocialPolicy.isFictionalName(ghost.getProfile().name())&&!friendFallbackReported){
     friendFallbackReported=true;
     LogUtils.getLogger().info("UNWRITTEN_CI_FRIEND_FALLBACK_OK: no Essential friend data, built-in alias used");
    }
   }
  }
  if(ghostSeen&&!ghostCleared&&connection.getPlayerInfo(ghostId)==null
      &&mc.level.players().stream().noneMatch(p->p.getUUID().equals(ghostId))){
   ghostCleared=true;LogUtils.getLogger().info("UNWRITTEN_CI_GHOST_CLEAN_OK");
  }
  if(!ghostCleared)return;
  if(!offlineFriendSeen){
   var friend=listed.stream().filter(info->info.getProfile().name().equals("FriendAlias")).findFirst().orElse(null);
   var own=connection.getPlayerInfo(mc.player.getUUID());
   if(friend!=null&&own!=null){
    var id=friend.getProfile().id();
    var projection=mc.level.players().stream().filter(p->p.getUUID().equals(id)).findFirst().orElse(null);
    if(projection!=null&&friend.getSkin().equals(own.getSkin())
        &&projection.getEntityData().get(net.minecraft.world.entity.Avatar.DATA_PLAYER_MODE_CUSTOMISATION)==(byte)0x7F
        &&java.util.Arrays.stream(net.minecraft.world.entity.EquipmentSlot.values()).allMatch(slot->projection.getItemBySlot(slot).isEmpty())){
     offlineFriendId=id;offlineFriendSeen=true;
     LogUtils.getLogger().info("UNWRITTEN_CI_OFFLINE_FRIEND_OK: correlated client skin, both skin layers, no borrowed equipment");
    }
   }
  }
  if(offlineFriendSeen&&!offlineFriendCleared&&connection.getPlayerInfo(offlineFriendId)==null
      &&mc.level.players().stream().noneMatch(p->p.getUUID().equals(offlineFriendId))){
   offlineFriendCleared=true;LogUtils.getLogger().info("UNWRITTEN_CI_OFFLINE_FRIEND_CLEAN_OK");
  }
  boolean peerHidden=visible.stream().noneMatch(info->info.getProfile().id().equals(peer.getProfile().id()));
  if(hideCleared&&!peerHidden&&!pairedCopySeen){
   boolean realPresent=mc.level.players().stream().anyMatch(p->p.getUUID().equals(peer.getProfile().id()));
   var doublePlayer=mc.level.players().stream().filter(p->!p.getUUID().equals(peer.getProfile().id())
       &&p.getGameProfile().name().equals(peer.getProfile().name())).findFirst().orElse(null);
   if(realPresent&&doublePlayer!=null){
    var info=connection.getPlayerInfo(doublePlayer.getUUID());
    if(info!=null&&info.getSkin().equals(peer.getSkin())
        &&listed.stream().noneMatch(row->row.getProfile().id().equals(doublePlayer.getUUID()))){
     pairedCopyId=doublePlayer.getUUID();pairedCopySeen=true;
     LogUtils.getLogger().info("UNWRITTEN_CI_PAIR_DOUBLE_OK: real partner and private double coexist with matching skins");
    }
   }
  }
  if(pairedCopySeen&&!pairedCopyCleared&&connection.getPlayerInfo(pairedCopyId)==null
      &&mc.level.players().stream().noneMatch(p->p.getUUID().equals(pairedCopyId))){
   pairedCopyCleared=true;LogUtils.getLogger().info("UNWRITTEN_CI_PAIR_DOUBLE_CLEAN_OK");
  }
  if(peerHidden&&!hiddenSeen){
   hiddenSeen=true;LogUtils.getLogger().info("UNWRITTEN_CI_HIDE_OK: real profile retained, presentation hidden");
  }
  if(hiddenSeen&&peerHidden&&!copySeen){
   var copy=mc.level.players().stream().filter(p->!p.getUUID().equals(peer.getProfile().id())
       &&p.getGameProfile().name().equals(peer.getProfile().name())).findFirst().orElse(null);
   if(copy!=null){
    var info=connection.getPlayerInfo(copy.getUUID());
    if(info!=null&&info.getSkin().equals(peer.getSkin())
        &&listed.stream().noneMatch(row->row.getProfile().id().equals(copy.getUUID()))){
     copyId=copy.getUUID();copySeen=true;
     LogUtils.getLogger().info("UNWRITTEN_CI_COPY_OK: unlisted synthetic copy with donor skin");
    }
   }
  }
  if(copySeen&&!hideCleared&&!peerHidden&&connection.getPlayerInfo(copyId)==null
      &&mc.level.players().stream().noneMatch(p->p.getUUID().equals(copyId))){
   hideCleared=true;LogUtils.getLogger().info("UNWRITTEN_CI_HIDE_CLEAN_OK: real row restored, copy removed");
  }
 }
 static void rendered(){
  if(!Boolean.getBoolean("unwritten.clientWorldSmoke"))return;
  var mc=Minecraft.getInstance();
  if(mc.level!=null&&mc.player!=null&&mc.gui.overlay()==null&&++submitted>=20&&!reported){
   reported=true;
   LogUtils.getLogger().info("UNWRITTEN_CLIENT_WORLD_OK: live connection and original Alex's Caves Watcher entity loaded near the player");
  }
 }
 @SubscribeEvent
 static void systemChat(ClientChatReceivedEvent.System event){
  if(!Boolean.getBoolean("unwritten.clientWorldSmoke"))return;
  var mc=Minecraft.getInstance();
  if(!net.neoforged.fml.loading.FMLEnvironment.isProduction()
      &&mc.player!=null&&event.getMessage().getContents() instanceof TranslatableContents mic
      &&mic.getKey().startsWith("event.unwritten.mic.quiet_")){
   if(!mc.player.getGameProfile().name().equals("UnwrittenCI"))LogUtils.getLogger().error("UNWRITTEN_CI_MIC_LEAK");
   else switch(mic.getKey()){
    case "event.unwritten.mic.quiet_start"->{micScenes++;micLoud=micScenes==2;micOptedOut=micScenes==3;LogUtils.getLogger().info("UNWRITTEN_CI_MIC_START {}",micScenes);}
    case "event.unwritten.mic.quiet_warning"->LogUtils.getLogger().info("UNWRITTEN_CI_MIC_WARNING");
    case "event.unwritten.mic.quiet_safe"->LogUtils.getLogger().info("UNWRITTEN_CI_MIC_SAFE");
    case "event.unwritten.mic.quiet_caught"->{micLoud=false;LogUtils.getLogger().info("UNWRITTEN_CI_MIC_CAUGHT");}
    case "event.unwritten.mic.quiet_cancel"->{micOptedOut=false;LogUtils.getLogger().info("UNWRITTEN_CI_MIC_CANCEL");}
   }
  }
  if(mc.player!=null){
   String actual=event.getMessage().getString();
   for(int i=0;i<5;i++){
    String phrase=net.minecraft.network.chat.Component.translatable("event.unwritten.coop.double."+i).getString();
    if(actual.contains(phrase)){
     if(mc.player.getGameProfile().name().equals("UnwrittenCI"))LogUtils.getLogger().info("UNWRITTEN_CI_PAIR_WHISPER_OK");
     else LogUtils.getLogger().error("UNWRITTEN_CI_PAIR_WHISPER_LEAK");
     break;
    }
   }
  }
  if(coopReported)return;
  if(event.getMessage().getContents() instanceof TranslatableContents contents
      &&(contents.getKey().equals("event.unwritten.coop.footsteps")
         ||contents.getKey().equals("event.unwritten.coop.breath"))){
   coopReported=true;
   LogUtils.getLogger().info("UNWRITTEN_COOP_CLIENT_OK: received personalized cue {}",contents.getKey());
  }
 }
 @SubscribeEvent
 static void connectWorldSmokeClient(ClientTickEvent.Post event){
  if(!Boolean.getBoolean("unwritten.clientWorldSmoke")||worldConnectRequested)return;
  var mc=Minecraft.getInstance();
  if(mc.level!=null||mc.player!=null||mc.getConnection()!=null)return;
  if(mc.gui.screen() instanceof ConnectScreen){worldConnectRequested=true;return;}
  if(++worldConnectTicks<60)return;
  var address=ServerAddress.parseString("127.0.0.1:25565");
  var data=new ServerData("EHTID CI","127.0.0.1:25565",ServerData.Type.OTHER);
  var parent=mc.gui.screen();
  if(parent==null)parent=new TitleScreen();
  worldConnectRequested=true;
  LogUtils.getLogger().info("UNWRITTEN_CI_CONNECT_REQUESTED: opening local two-client test server (screen={})",parent.getClass().getSimpleName());
  ConnectScreen.startConnecting(parent,mc,address,data,false,null);
 }
 @SubscribeEvent
 static void tick(ClientTickEvent.Post event){
  if(reported||!Boolean.getBoolean("unwritten.clientSmoke")||Boolean.getBoolean("unwritten.clientWorldSmoke"))return;
  var mc=Minecraft.getInstance();
  if(!rendererReady||mc.gui.overlay()!=null||!(mc.gui.screen() instanceof TitleScreen))return;
  reported=true;
  LogUtils.getLogger().info("UNWRITTEN_CLIENT_SMOKE_OK: title screen and original Watcher renderer");
 }
 private ClientSmoke(){}
}
