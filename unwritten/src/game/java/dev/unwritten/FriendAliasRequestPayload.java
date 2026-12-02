package dev.unwritten;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** One-shot request for a client-local social alias; contains no friend-list data. */
public record FriendAliasRequestPayload(UUID requestId) implements CustomPacketPayload {
 public static final Type<FriendAliasRequestPayload> TYPE=new Type<>(Identifier.fromNamespaceAndPath("unwritten","friend_alias_request"));
 public static final StreamCodec<RegistryFriendlyByteBuf,FriendAliasRequestPayload> CODEC=StreamCodec.of(
  (buf,value)->buf.writeUUID(value.requestId()),buf->new FriendAliasRequestPayload(buf.readUUID()));
 public Type<FriendAliasRequestPayload> type(){return TYPE;}
 static void register(RegisterPayloadHandlersEvent event){event.registrar("1").playToClient(TYPE,CODEC);}
}
