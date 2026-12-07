package dev.unwritten;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Noise reports contain one scalar, not microphone audio. Audio packets carry only requested phrases. */
public final class MicPackets {
 private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> id(String path){
  return new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("unwritten",path));
 }
 public record State(int level,boolean words) implements CustomPacketPayload{
  public static final Type<State> TYPE=id("mic_state");
  public static final StreamCodec<RegistryFriendlyByteBuf,State> CODEC=StreamCodec.of(
   (b,v)->{b.writeByte(v.level());b.writeBoolean(v.words());},
   b->new State(b.readByte(),b.readBoolean()));
  public Type<State> type(){return TYPE;}
 }
 public record Request(UUID request,int context) implements CustomPacketPayload{
  public static final Type<Request> TYPE=id("mic_phrase_request");
  public static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.of(
   (b,v)->{b.writeUUID(v.request());b.writeByte(v.context());},
   b->new Request(b.readUUID(),b.readUnsignedByte()));
  public Type<Request> type(){return TYPE;}
 }
 public record Phrase(UUID request,byte[] audio) implements CustomPacketPayload{
  public static final Type<Phrase> TYPE=id("mic_phrase");
  public static final StreamCodec<RegistryFriendlyByteBuf,Phrase> CODEC=StreamCodec.of(
   (b,v)->{b.writeUUID(v.request());b.writeByteArray(v.audio());},
   b->new Phrase(b.readUUID(),b.readByteArray(MicAudio.MAX_BYTES)));
  public Type<Phrase> type(){return TYPE;}
 }
 public record Playback(UUID projection,byte[] audio) implements CustomPacketPayload{
  public static final Type<Playback> TYPE=id("mic_playback");
  public static final StreamCodec<RegistryFriendlyByteBuf,Playback> CODEC=StreamCodec.of(
   (b,v)->{b.writeUUID(v.projection());b.writeByteArray(v.audio());},
   b->new Playback(b.readUUID(),b.readByteArray(MicAudio.MAX_BYTES)));
  public Type<Playback> type(){return TYPE;}
 }
 static void register(RegisterPayloadHandlersEvent event){
  event.registrar("1").playToServer(State.TYPE,State.CODEC,(p,c)->{
   if(c.player() instanceof ServerPlayer player)c.enqueueWork(()->MicServer.report(player,p.level(),p.words()));
  }).playToServer(Phrase.TYPE,Phrase.CODEC,(p,c)->{
   if(c.player() instanceof ServerPlayer player)c.enqueueWork(()->MicServer.response(player,p.request(),p.audio()));
  }).playToClient(Request.TYPE,Request.CODEC).playToClient(Playback.TYPE,Playback.CODEC);
 }
 private MicPackets(){}
}
