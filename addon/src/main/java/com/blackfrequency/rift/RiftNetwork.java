package com.blackfrequency.rift;

import java.util.Objects;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;

public final class RiftNetwork {
    // The controller throttles finished-but-unrestored state to one packet per 100 ticks.
    // Keep the client timeout slightly beyond that cadence to tolerate tick/network ordering.
    public static final int ACTIVE_STATE_PACKET_INTERVAL_TICKS=10;
    public static final int IDLE_STATE_PACKET_INTERVAL_TICKS=100;
    public static final int CLIENT_STATE_PACKET_TIMEOUT_MARGIN_TICKS=20;
    private static final String VERSION = "4";
    private static final ResourceLocation CHANNEL_ID = Objects.requireNonNull(
        ResourceLocation.tryBuild("blackfrequency", "main"), "Invalid BLACK FREQUENCY channel id");
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
        CHANNEL_ID, () -> VERSION,
        VERSION::equals, VERSION::equals);
    private static boolean registered;

    private RiftNetwork() {}
    public static void register() {
        if (registered) return;
        registered = true;
        CHANNEL.messageBuilder(RiftStatePacket.class, 0, NetworkDirection.PLAY_TO_CLIENT)
            .encoder((p, buf) -> { buf.writeFloat(p.progress); buf.writeBoolean(p.collapse); buf.writeVarInt(p.finaleTicks); buf.writeInt(p.anchorX); buf.writeInt(p.anchorZ); buf.writeLong(p.beaconPos); buf.writeBoolean(p.restorationActive); })
            .decoder(buf -> new RiftStatePacket(buf.readFloat(), buf.readBoolean(), buf.readVarInt(), buf.readInt(), buf.readInt(), buf.readLong(), buf.readBoolean()))
            .consumerMainThread(RiftNetwork::receive)
            .add();
    }
    public static void send(ServerPlayer player, float progress, boolean collapse, int finaleTicks,
            int anchorX, int anchorZ, long beaconPos, boolean restorationActive) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
            new RiftStatePacket(progress, collapse, finaleTicks, anchorX, anchorZ, beaconPos, restorationActive));
    }
    private static void receive(RiftStatePacket packet, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
            com.blackfrequency.rift.client.RiftClientState.update(packet.progress, packet.collapse,
                packet.finaleTicks, packet.anchorX, packet.anchorZ, packet.beaconPos, packet.restorationActive));
        ctx.get().setPacketHandled(true);
    }
    public static final class RiftStatePacket {
        public final float progress;
        public final boolean collapse;
        public final int finaleTicks;
        public final int anchorX;
        public final int anchorZ;
        public final long beaconPos;
        public final boolean restorationActive;
        public RiftStatePacket(float progress, boolean collapse, int finaleTicks, int anchorX, int anchorZ, long beaconPos, boolean restorationActive) {
            this.progress = progress;
            this.collapse = collapse;
            this.finaleTicks = finaleTicks;
            this.anchorX = anchorX;
            this.anchorZ = anchorZ;
            this.beaconPos = beaconPos;
            this.restorationActive = restorationActive;
        }
    }
}
