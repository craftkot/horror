package dev.unwritten.client;
import dev.unwritten.SocialPayload;
import dev.unwritten.FriendAliasPayload;
import dev.unwritten.FriendAliasRequestPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;

@EventBusSubscriber(modid="unwritten",value=Dist.CLIENT)
public final class SocialClient {
 @SubscribeEvent
 public static void register(RegisterClientPayloadHandlersEvent event){
  event.register(dev.unwritten.SkinPayload.TYPE,(payload,context)->SkinPresentation.bind(payload.alias(),payload.source()));
  event.register(FriendAliasRequestPayload.TYPE,(payload,context)->{
   var mc=Minecraft.getInstance();var connection=mc.getConnection();
   EssentialFriendBridge.requestAlias(name->mc.execute(()->{
    if(connection!=null&&mc.getConnection()==connection)
     ClientPacketDistributor.sendToServer(new FriendAliasPayload(payload.requestId(),name));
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
