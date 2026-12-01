package dev.unwritten;

import com.mojang.logging.LogUtils;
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
 static boolean rendererReady;
 private static boolean reported;
 private static int submitted;
 private static boolean coopReported;
 private static boolean worldConnectRequested;
 private static int worldConnectTicks;
 static void rendered(){
  if(!Boolean.getBoolean("unwritten.clientWorldSmoke"))return;
  var mc=Minecraft.getInstance();
  if(mc.level!=null&&mc.player!=null&&mc.gui.overlay()==null&&++submitted>=20&&!reported){
   reported=true;
   LogUtils.getLogger().info("UNWRITTEN_CLIENT_WORLD_OK: live server connection and Stalker render submissions");
  }
 }
 @SubscribeEvent
 static void systemChat(ClientChatReceivedEvent.System event){
  if(coopReported||!Boolean.getBoolean("unwritten.clientWorldSmoke"))return;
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
  LogUtils.getLogger().info("UNWRITTEN_CLIENT_SMOKE_OK: title screen, baked Stalker geometry and animation");
 }
 private ClientSmoke(){}
}
