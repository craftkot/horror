package dev.unwritten;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.client.gui.screens.TitleScreen;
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
 static void tick(ClientTickEvent.Post event){
  if(reported||!Boolean.getBoolean("unwritten.clientSmoke")||Boolean.getBoolean("unwritten.clientWorldSmoke"))return;
  var mc=Minecraft.getInstance();
  if(!rendererReady||mc.gui.overlay()!=null||!(mc.gui.screen() instanceof TitleScreen))return;
  reported=true;
  LogUtils.getLogger().info("UNWRITTEN_CLIENT_SMOKE_OK: title screen, baked Stalker geometry and animation");
 }
 private ClientSmoke(){}
}
