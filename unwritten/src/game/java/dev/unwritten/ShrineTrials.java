package dev.unwritten;

import java.util.*;
import java.util.function.Function;
import java.util.function.BiConsumer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Optional local story encounters. No world changes, item costs, or forced disconnects. */
final class ShrineTrials {
    private record Trial(ServerPlayer player, ServerLevel level, BlockPos center,
                         ShrineTrialPolicy.Kind kind, int age) {}
    private final Map<UUID, Trial> active = new HashMap<>();
    private final DimensionReturnManager returns;
    private final Function<ServerPlayer,PlayerStateStore.State> state;

    private final BiConsumer<UUID,PlayerStateStore.State> save;
    ShrineTrials(DimensionReturnManager returns, Function<ServerPlayer,PlayerStateStore.State> state,
                 BiConsumer<UUID,PlayerStateStore.State> save) {
        this.returns = returns; this.state = state; this.save=save;
    }
    boolean busy(ServerPlayer player) { return active.containsKey(player.getUUID()); }

    void onInteract(PlayerInteractEvent.RightClickBlock event) {
        if (event.isCanceled() || event.getHand() != InteractionHand.MAIN_HAND
                || !(event.getEntity() instanceof ServerPlayer player)
                || !player.getMainHandItem().isEmpty()) return;
        if (activate(player,event.getPos())) {
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
        }
    }

    boolean activate(ServerPlayer player,BlockPos clicked) {
        var kind = ShrineTrialPolicy.kind(player.level().dimension().identifier().toString());
        if (kind == null || !eligible(player) || player.distanceToSqr(clicked.getX()+.5,clicked.getY()+.5,clicked.getZ()+.5)>36) return false;
        BlockPos center = player.level().getBlockState(clicked).is(Blocks.SOUL_LANTERN) ? clicked.below() : clicked;
        if (!intact(player.level(),center,kind)) return false;
        if (busy(player)) return true;
        if (state.apply(player).history().returnAnchor().isEmpty()) {
            message(player,"event.unwritten.trial.no_anchor");
            return true;
        }
        active.put(player.getUUID(),new Trial(player,player.level(),center,kind,0));
        message(player,key(kind)+".start");
        Apparitions.soundBehind(player,SoundEvents.AMBIENT_CAVE.value(),.7f,.65f);
        return true;
    }

    void tick(List<ServerPlayer> players, Apparitions apparitions, ChaseEncounter chases, MimicEncounter mimics) {
        var it=active.entrySet().iterator();
        while(it.hasNext()) {
            var e=it.next(); var trial=e.getValue(); var player=trial.player();
            if (!players.contains(player)) { it.remove(); continue; }
            boolean valid = eligible(player) && player.level()==trial.level();
            boolean same = player.level()==trial.level();
            double distance=player.distanceToSqr(trial.center().getX()+.5,trial.center().getY()+.5,trial.center().getZ()+.5);
            if (!ShrineTrialPolicy.canRemain(valid,same,same&&intact(trial.level(),trial.center(),trial.kind()),distance)
                    || state.apply(player).history().returnAnchor().isEmpty()) {
                it.remove();
                if(valid) message(player,"event.unwritten.trial.interrupted");
                continue;
            }
            int age=trial.age()+1;
            if (ShrineTrialPolicy.complete(trial.kind(),age)) {
                it.remove();
                var playerState=state.apply(player);
                if(playerState.history().completeTrial(trial.kind()))save.accept(player.getUUID(),playerState);
                message(player,key(trial.kind())+".complete");
                returns.requestReturn(player,true);
                continue;
            }
            int cue=ShrineTrialPolicy.cue(trial.kind(),age);
            if(cue!=0) {
                message(player,key(trial.kind())+"."+cue);
                Apparitions.soundBehind(player,SoundEvents.PLAYER_BREATH,cue==3?.9f:.55f,.65f);
                if(cue>=2&&!chases.hasChase(player)&&!mimics.active(player)&&!apparitions.hasWatcher(player))
                    apparitions.show(player,trial.kind()==ShrineTrialPolicy.Kind.SACRIFICE);
            }
            e.setValue(new Trial(player,trial.level(),trial.center(),trial.kind(),age));
        }
    }

    static boolean intact(ServerLevel level,BlockPos center,ShrineTrialPolicy.Kind kind) {
        // Recognize the existing generated central marker and four characteristic pylons.
        // No chunk loads or vanilla interactions outside the custom dimensions.
        if (!matches(level,center,kind==ShrineTrialPolicy.Kind.HELP?Blocks.CHISELED_DEEPSLATE:Blocks.CRYING_OBSIDIAN)
                || !matches(level,center.above(),Blocks.SOUL_LANTERN)) return false;
        Block pylon=kind==ShrineTrialPolicy.Kind.HELP?Blocks.COBBLED_DEEPSLATE:Blocks.BASALT;
        for(int dx:new int[]{-4,4})for(int dz:new int[]{-4,4})
            if(!matches(level,center.offset(dx,0,dz),pylon)
                    || !matches(level,center.offset(dx,3,dz),Blocks.SOUL_LANTERN))return false;
        return true;
    }
    private static boolean matches(ServerLevel level,BlockPos pos,Block block) {
        return level.hasChunkAt(pos.getX(),pos.getZ()) && !level.isOutsideBuildHeight(pos)
                && level.getBlockState(pos).is(block);
    }
    private static boolean eligible(ServerPlayer p) { return p.isAlive()&&!p.isCreative()&&!p.isSpectator()&&!p.isRemoved(); }
    private static String key(ShrineTrialPolicy.Kind kind) { return kind==ShrineTrialPolicy.Kind.HELP?"event.unwritten.trial.help":"event.unwritten.trial.sacrifice"; }
    private static void message(ServerPlayer p,String key) { p.sendSystemMessage(Component.translatable(key).withStyle(ChatFormatting.GRAY)); }
    void clear() { active.clear(); }
}
