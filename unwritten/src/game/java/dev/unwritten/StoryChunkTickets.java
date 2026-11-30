package dev.unwritten;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

/** Shared by entry and return managers so one player cannot unload another's target. */
final class StoryChunkTickets {
    private record Key(ServerLevel level, ChunkPos chunk) {}
    private final TicketLeaseCounter<Key> leases = new TicketLeaseCounter<>(
            key -> key.level().getChunkSource().addTicketWithRadius(TicketType.PORTAL, key.chunk(), 1),
            key -> key.level().getChunkSource().removeTicketWithRadius(TicketType.PORTAL, key.chunk(), 1));

    void acquire(ServerLevel level, ChunkPos chunk) { leases.acquire(new Key(level, chunk)); }
    void release(ServerLevel level, ChunkPos chunk) { leases.release(new Key(level, chunk)); }
}
