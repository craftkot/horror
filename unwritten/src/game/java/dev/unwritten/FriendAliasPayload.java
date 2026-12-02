package dev.unwritten;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Sends at most one chosen username, never a UUID or a copy of the Essential friend list. */
public record FriendAliasPayload(UUID requestId,String name) implements CustomPacketPayload {
 public static final Type<FriendAliasPayload> TYPE=new Type<>(Identifier.fromNamespaceAndPath("unwritten","friend_alias"));
 public static final StreamCodec<RegistryFriendlyByteBuf,FriendAliasPayload> CODEC=StreamCodec.of(
  (buf,value)->{buf.writeUUID(value.requestId());buf.writeUtf(value.name(),16);},
  buf->new FriendAliasPayload(buf.readUUID(),buf.readUtf(16)));
 public Type<FriendAliasPayload> type(){return TYPE;}
}
