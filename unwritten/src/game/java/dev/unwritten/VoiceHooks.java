package dev.unwritten;
import java.util.UUID;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** Optional voice integration. This class never links against voice-chat or speech libraries. */
@EventBusSubscriber(modid="unwritten")
public final class VoiceHooks {
 interface Backend {
  boolean ready();
  void consent(UUID id,boolean yes);
  boolean consented(UUID id);
  int words(UUID id);
  void tick();
  void speak(ServerPlayer viewer,UUID donor,UUID projection,Vec3 at,VoiceWordBank.Context context);
  void move(UUID projection,Vec3 at);
  void cancel(UUID projection);
  void clear();
 }
 private static volatile Backend backend;
 static void install(Backend b){backend=b;}
 static void tick(){var b=backend;if(b!=null)b.tick();}
 static void speak(ServerPlayer viewer,ServerPlayer donor,UUID projection,Vec3 at,VoiceWordBank.Context context){
  var b=backend;if(b!=null&&viewer!=donor&&viewer.level()==donor.level())b.speak(viewer,donor.getUUID(),projection,at,context);
 }
 static void move(UUID id,Vec3 at){var b=backend;if(b!=null)b.move(id,at);}
 static void cancel(UUID id){var b=backend;if(b!=null)b.cancel(id);}
 @SubscribeEvent public static void register(RegisterCommandsEvent event){
  event.getDispatcher().register(Commands.literal("unwrittenvoice")
   .then(Commands.literal("on").executes(c->{
    var p=c.getSource().getPlayerOrException();var b=backend;
    if(b==null||!b.ready()){p.sendSystemMessage(Component.translatable("event.unwritten.voice.unavailable"));return 0;}
    b.consent(p.getUUID(),true);
    if(!b.consented(p.getUUID()))return 0;
    p.sendSystemMessage(Component.translatable("event.unwritten.voice.on"));return 1;
   }))
   .then(Commands.literal("off").executes(c->{
    var p=c.getSource().getPlayerOrException();var b=backend;
    if(b!=null)b.consent(p.getUUID(),false);
    p.sendSystemMessage(Component.translatable("event.unwritten.voice.off"));return 1;
   }))
   .then(Commands.literal("status").executes(c->{
    var p=c.getSource().getPlayerOrException();var b=backend;
    if(b==null||!b.ready()){p.sendSystemMessage(Component.translatable("event.unwritten.voice.unavailable"));return 0;}
    p.sendSystemMessage(Component.translatable(b.consented(p.getUUID())?"event.unwritten.voice.status_on":"event.unwritten.voice.status_off",b.words(p.getUUID())));return 1;
   })));
 }
 @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event){
  if(event.getEntity() instanceof ServerPlayer p){var b=backend;if(b!=null)b.consent(p.getUUID(),false);}
 }
 @SubscribeEvent public static void stopped(ServerStoppedEvent event){var b=backend;if(b!=null)b.clear();}
 private VoiceHooks(){}
}
