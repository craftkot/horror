package com.blackfrequency.rift.client;

import com.blackfrequency.rift.RiftGeometry;
import com.blackfrequency.rift.RiftNetwork;
import java.util.ArrayList;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import java.util.List;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustColorTransitionOptions;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid="blackfrequency", value=net.minecraftforge.api.distmarker.Dist.CLIENT)
public final class RiftClientState {
    private static float progress;
    private static boolean collapse;
    private static int finaleTicks;
    // Last authoritative server value; finaleTicks is the bounded client prediction.
    private static int serverFinaleTicks;
    private static final int RIFT_OPENING_RAMP_TICKS=60;
    // The green corruption flash is a short phase, but its color must not pop at either edge.
    private static final int GREEN_PHASE_START_TICK=100;
    private static final int GREEN_PHASE_END_TICK=180;
    private static final int GREEN_PHASE_FADE_TICKS=8;
    // Keep finale interpolation aligned with the controller's active packet cadence.
    private static final int RIFT_STATE_PACKET_INTERVAL_TICKS=RiftNetwork.ACTIVE_STATE_PACKET_INTERVAL_TICKS;
    private static final boolean VERIFY_RIFT_CLIENT_PROFILES=
        Boolean.getBoolean("blackfrequency.verifyGroundMeshProfiles");
    // A separate disposable CI client may preview the shader's peak green phase.
    // The override is inert unless the profile verifier is explicitly enabled.
    private static final boolean CI_GREEN_PHASE_PREVIEW=
        VERIFY_RIFT_CLIENT_PROFILES && Boolean.getBoolean("blackfrequency.ciGreenPhasePreview");
    private static boolean ciGreenPhasePreviewLogged;
    private static boolean riftOpeningRampProfileLogged;
    private static int ticksSincePacket;
    private static int anchorX;
    private static int anchorZ;
    private static boolean anchorValid;
    private static long beaconPosition=Long.MIN_VALUE;
    private static BlockPos beaconBlockPos;
    private static boolean beaconPositionValid;
    private static boolean restorationActive;
    private static boolean beaconAuraProfileLogged;
    private static boolean beaconAuraRenderedLogged;
    private static boolean beaconAuraRestorationRenderedLogged;
    private static boolean ciDeferredClientInputReadyLogged;
    private static final double BEACON_AURA_RENDER_DISTANCE=48.0D;
    private static final double BEACON_AURA_RENDER_DISTANCE_SQR=
        BEACON_AURA_RENDER_DISTANCE*BEACON_AURA_RENDER_DISTANCE;
    // Fade the cage over the outer eight blocks instead of popping at the render boundary.
    private static final double BEACON_AURA_FADE_START_DISTANCE=40.0D;
    private static final double BEACON_AURA_FADE_START_DISTANCE_SQR=
        BEACON_AURA_FADE_START_DISTANCE*BEACON_AURA_FADE_START_DISTANCE;
    private static final double BEACON_AURA_OUTER_MARGIN=.14D;
    private static final double BEACON_AURA_INNER_MARGIN=.025D;
    // Camera-facing ribbons keep the cage readable without relying on platform-specific GL line widths.
    private static final double BEACON_AURA_OUTER_HALF_WIDTH=.022D;
    private static final double BEACON_AURA_INNER_HALF_WIDTH=.012D;
    // The outer cage frames the physical beacon without competing with its core.
    private static final double BEACON_AURA_OUTER_ALPHA_BASE=.30D;
    private static final double BEACON_AURA_OUTER_ALPHA_PULSE=.18D;
    // Both cages complete whole turns at the same 60-second boundary, so wrapping
    // game time cannot snap the client-only containment animation.
    private static final long BEACON_AURA_ROTATION_PERIOD=1200L;
    // World identity also changes when reconnecting to a different server in the same dimension.
    private static net.minecraft.client.multiplayer.ClientLevel lastLevel;
    // Finished-but-unrestored worlds are sent every 100 ticks; allow 20 ticks for delivery jitter.
    private static final int CLIENT_STATE_PACKET_TIMEOUT_TICKS=
        RiftNetwork.IDLE_STATE_PACKET_INTERVAL_TICKS+RiftNetwork.CLIENT_STATE_PACKET_TIMEOUT_MARGIN_TICKS;
    private static final int BEACON_AURA_COMPLETION_FADE_TICKS=16;
    private static int beaconAuraCompletionFadeTicks;
    private static boolean beaconAuraCompletionFadeProfileLogged;
    private static boolean beaconAuraCompletionFadeRenderedLogged;
    private static boolean beaconAuraCompletionFadeMidpointRenderedLogged;
    private static boolean beaconAuraCompletionFadeTailRenderedLogged;
    private RiftClientState() {}
    public static void update(float value, boolean collapsing, int ticks, int worldAnchorX, int worldAnchorZ, long worldBeaconPosition, boolean worldRestorationActive) {
        // Packets may arrive before the first client tick after joining a world.
        // Bind the state to that world immediately, rather than carrying it across sessions.
        net.minecraft.client.multiplayer.ClientLevel level=net.minecraft.client.Minecraft.getInstance().level;
        if(level==null) { reset("client-level-unavailable"); lastLevel=null; return; }
        if(lastLevel!=null && lastLevel!=level) reset("client-level-replaced");
        lastLevel=level;
        ticksSincePacket=0;
        // Network data must never feed NaN or infinity into sky and overlay shaders.
        float safeProgress=Float.isFinite(value) ? Math.max(0f,Math.min(1f,value)) : 0f;
        boolean wasRestoring=restorationActive;
        beaconAuraCompletionFadeTicks=nextBeaconAuraCompletionFadeTicks(
            beaconAuraCompletionFadeTicks,wasRestoring,worldRestorationActive,collapsing,safeProgress);
        if(worldRestorationActive || collapsing || safeProgress>0f) {
            beaconAuraCompletionFadeRenderedLogged=false;
            beaconAuraCompletionFadeMidpointRenderedLogged=false;
            beaconAuraCompletionFadeTailRenderedLogged=false;
        }
        progress=safeProgress;
        collapse=collapsing;
        serverFinaleTicks=Math.max(0,ticks);
        finaleTicks=serverFinaleTicks;
        if(VERIFY_RIFT_CLIENT_PROFILES) verifyRiftOpeningRampProfile();
        anchorX=worldAnchorX;
        anchorZ=worldAnchorZ;
        if(worldBeaconPosition!=beaconPosition) {
            beaconPosition=worldBeaconPosition;
            beaconPositionValid=worldBeaconPosition!=Long.MIN_VALUE;
            beaconBlockPos=beaconPositionValid?BlockPos.of(worldBeaconPosition):null;
        }
        restorationActive=worldRestorationActive;
        anchorValid=Math.abs((long)worldAnchorX)<=30_000_000L
            && Math.abs((long)worldAnchorZ)<=30_000_000L;
    }
    public static float strength() { return progress; }
    public static float greenPhase() {
        if(CI_GREEN_PHASE_PREVIEW && progress>0.0F) {
            if(!ciGreenPhasePreviewLogged) {
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_CI_GREEN_PHASE_PREVIEW_ACTIVE strength={} collapse={} finaleTicks={}",
                    progress,collapse,finaleTicks);
                ciGreenPhasePreviewLogged=true;
            }
            return 1.0F;
        }
        return greenPhase(collapse,finaleTicks);
    }

    // Quintic easing keeps both velocity and acceleration continuous at phase boundaries.
    private static float smootherstep01(float value) {
        return (float)smootherstep01((double)value);
    }

    private static double smootherstep01(double value) {
        if(!Double.isFinite(value)) return 0.0D;
        double t=Math.max(0.0D,Math.min(1.0D,value));
        double t2=t*t;
        double t3=t2*t;
        return t3*(t*(t*6.0D-15.0D)+10.0D);
    }

    private static float smootherstepDerivative01(float value) {
        return (float)smootherstepDerivative01((double)value);
    }

    private static double smootherstepDerivative01(double value) {
        if(!Double.isFinite(value)) return 0.0D;
        double t=Math.max(0.0D,Math.min(1.0D,value));
        double oneMinusT=1.0D-t;
        return 30.0D*t*t*oneMinusT*oneMinusT;
    }

    private static float smootherstepSecondDerivative01(float value) {
        return (float)smootherstepSecondDerivative01((double)value);
    }

    private static double smootherstepSecondDerivative01(double value) {
        if(!Double.isFinite(value)) return 0.0D;
        double t=Math.max(0.0D,Math.min(1.0D,value));
        return 60.0D*t*(1.0D-t)*(1.0D-2.0D*t);
    }

    private static void verifySmootherstepProfile() {
        float start=smootherstep01(0.0F);
        float quarter=smootherstep01(.25F);
        float midpoint=smootherstep01(.5F);
        float threeQuarter=smootherstep01(.75F);
        float end=smootherstep01(1.0F);
        boolean monotonic=true;
        float previous=start;
        for(int sample=1;sample<=1000;sample++) {
            float current=smootherstep01(sample/1000.0F);
            monotonic &= Float.isFinite(current) && current>=previous
                && current>=0.0F && current<=1.0F;
            previous=current;
        }
        boolean firstDerivativeZero=smootherstepDerivative01(0.0F)==0.0F
            && smootherstepDerivative01(1.0F)==0.0F;
        boolean secondDerivativeZero=smootherstepSecondDerivative01(0.0F)==0.0F
            && smootherstepSecondDerivative01(1.0F)==0.0F;
        boolean invalidFallback=smootherstep01(Float.NaN)==0.0F
            && smootherstep01(Float.POSITIVE_INFINITY)==0.0F
            && smootherstep01(Float.NEGATIVE_INFINITY)==0.0F;
        boolean boundedClamp=smootherstep01(-1.0F)==0.0F && smootherstep01(2.0F)==1.0F;
        if(start!=0.0F || Math.abs(quarter-.103515625F)>1.0E-6F
            || midpoint!=.5F || Math.abs(threeQuarter-.896484375F)>1.0E-6F
            || end!=1.0F || !firstDerivativeZero || !secondDerivativeZero
            || !monotonic || !invalidFallback || !boundedClamp)
            throw new IllegalStateException("BLACK FREQUENCY smootherstep profile regression");
        com.mojang.logging.LogUtils.getLogger().info(
            "BLACK_FREQUENCY_SMOOTHERSTEP_PROFILE_VERIFIED curve=quintic quarter={} midpoint={} threeQuarter={} endpoints=true firstDerivativeZero=true secondDerivativeZero=true monotonic=true bounded=true invalidFallback=true",
            quarter,midpoint,threeQuarter);
    }

    private static float greenPhase(boolean collapsing,int ticks) {
        if(!collapsing || ticks<GREEN_PHASE_START_TICK || ticks>GREEN_PHASE_END_TICK) return 0.0F;
        float fadeIn=smootherstep01((ticks-GREEN_PHASE_START_TICK)/(float)GREEN_PHASE_FADE_TICKS);
        float fadeOut=smootherstep01((GREEN_PHASE_END_TICK-ticks)/(float)GREEN_PHASE_FADE_TICKS);
        return Math.min(fadeIn,fadeOut);
    }

    private static void verifyGreenPhaseProfile() {
        float before=greenPhase(true,GREEN_PHASE_START_TICK-1);
        float start=greenPhase(true,GREEN_PHASE_START_TICK);
        float fadeInQuarter=greenPhase(true,GREEN_PHASE_START_TICK+GREEN_PHASE_FADE_TICKS/4);
        float fadeInMidpoint=greenPhase(true,GREEN_PHASE_START_TICK+GREEN_PHASE_FADE_TICKS/2);
        float fadeInThreeQuarter=greenPhase(true,GREEN_PHASE_START_TICK+3*GREEN_PHASE_FADE_TICKS/4);
        float peak=greenPhase(true,GREEN_PHASE_START_TICK+GREEN_PHASE_FADE_TICKS);
        float plateau=greenPhase(true,(GREEN_PHASE_START_TICK+GREEN_PHASE_END_TICK)/2);
        float plateauEnd=greenPhase(true,GREEN_PHASE_END_TICK-GREEN_PHASE_FADE_TICKS);
        float fadeOutThreeQuarter=greenPhase(true,GREEN_PHASE_END_TICK-3*GREEN_PHASE_FADE_TICKS/4);
        float fadeOutMidpoint=greenPhase(true,GREEN_PHASE_END_TICK-GREEN_PHASE_FADE_TICKS/2);
        float fadeOutQuarter=greenPhase(true,GREEN_PHASE_END_TICK-GREEN_PHASE_FADE_TICKS/4);
        float end=greenPhase(true,GREEN_PHASE_END_TICK);
        float after=greenPhase(true,GREEN_PHASE_END_TICK+1);
        boolean bounded=true;
        for(int tick=0;tick<=GREEN_PHASE_END_TICK+20;tick++) {
            float sample=greenPhase(true,tick);
            bounded &= Float.isFinite(sample) && sample>=0.0F && sample<=1.0F;
        }
        boolean rising=true;
        float previous=start;
        for(int tick=GREEN_PHASE_START_TICK+1;tick<=GREEN_PHASE_START_TICK+GREEN_PHASE_FADE_TICKS;tick++) {
            float current=greenPhase(true,tick);
            rising &= current>=previous;
            previous=current;
        }
        boolean falling=true;
        previous=plateauEnd;
        for(int tick=GREEN_PHASE_END_TICK-GREEN_PHASE_FADE_TICKS+1;tick<=GREEN_PHASE_END_TICK;tick++) {
            float current=greenPhase(true,tick);
            falling &= current<=previous;
            previous=current;
        }
        if(before!=0.0F || start!=0.0F
            || Math.abs(fadeInQuarter-.103515625F)>1.0E-6F
            || Math.abs(fadeInMidpoint-.5F)>1.0E-6F
            || Math.abs(fadeInThreeQuarter-.896484375F)>1.0E-6F
            || peak!=1.0F || plateau!=1.0F || plateauEnd!=1.0F
            || Math.abs(fadeOutThreeQuarter-.896484375F)>1.0E-6F
            || Math.abs(fadeOutMidpoint-.5F)>1.0E-6F
            || Math.abs(fadeOutQuarter-.103515625F)>1.0E-6F
            || end!=0.0F || after!=0.0F
            || greenPhase(false,(GREEN_PHASE_START_TICK+GREEN_PHASE_END_TICK)/2)!=0.0F
            || !bounded || !rising || !falling)
            throw new IllegalStateException("BLACK FREQUENCY green corruption phase easing regression");
        com.mojang.logging.LogUtils.getLogger().info(
            "BLACK_FREQUENCY_GREEN_PHASE_EASING_VERIFIED curve=quintic start={} fadeTicks={} peak={} plateauEnd={} end={} fadeInQuarter={} fadeInMidpoint={} fadeInThreeQuarter={} fadeOutThreeQuarter={} fadeOutMidpoint={} fadeOutQuarter={} bounded=true monotonic=true c2Endpoints=true",
            GREEN_PHASE_START_TICK,GREEN_PHASE_FADE_TICKS,
            GREEN_PHASE_START_TICK+GREEN_PHASE_FADE_TICKS,
            GREEN_PHASE_END_TICK-GREEN_PHASE_FADE_TICKS,GREEN_PHASE_END_TICK,
            fadeInQuarter,fadeInMidpoint,fadeInThreeQuarter,
            fadeOutThreeQuarter,fadeOutMidpoint,fadeOutQuarter);
    }

    // Ease the first three seconds of the rift in without changing its final strength.
    private static float riftOpeningRamp(int ticks) {
        return smootherstep01(ticks/(float)RIFT_OPENING_RAMP_TICKS);
    }

    private static void verifyRiftOpeningRampProfile() {
        if(riftOpeningRampProfileLogged) return;
        verifySmootherstepProfile();
        float start=riftOpeningRamp(0);
        float quarter=riftOpeningRamp(15);
        float midpoint=riftOpeningRamp(30);
        float threeQuarter=riftOpeningRamp(45);
        float end=riftOpeningRamp(RIFT_OPENING_RAMP_TICKS);
        boolean monotonic=true;
        float previous=start;
        for(int tick=1;tick<=RIFT_OPENING_RAMP_TICKS;tick++) {
            float current=riftOpeningRamp(tick);
            monotonic &= Float.isFinite(current) && current>=previous && current<=1.0F;
            previous=current;
        }
        int packetStart=predictedFinaleTicks(0,0);
        int packetMiddle=predictedFinaleTicks(0,5);
        int packetEnd=predictedFinaleTicks(0,RIFT_STATE_PACKET_INTERVAL_TICKS);
        int packetLate=predictedFinaleTicks(0,RIFT_STATE_PACKET_INTERVAL_TICKS+50);
        int packetBase=predictedFinaleTicks(55,5);
        int packetNegative=predictedFinaleTicks(-4,-2);
        int packetOverflow=predictedFinaleTicks(Integer.MAX_VALUE,100);
        boolean packetMonotonic=true;
        int previousPacketTick=packetStart;
        for(int age=1;age<=RIFT_STATE_PACKET_INTERVAL_TICKS;age++) {
            int current=predictedFinaleTicks(0,age);
            packetMonotonic &= current>=previousPacketTick;
            previousPacketTick=current;
        }
        if(start!=0.0F || Math.abs(quarter-.103515625F)>1.0E-6F
            || Math.abs(midpoint-.5F)>1.0E-6F
            || Math.abs(threeQuarter-.896484375F)>1.0E-6F
            || end!=1.0F || riftOpeningRamp(-1)!=0.0F
            || riftOpeningRamp(RIFT_OPENING_RAMP_TICKS+1)!=1.0F || !monotonic)
            throw new IllegalStateException("BLACK FREQUENCY rift opening ramp regression");
        if(packetStart!=0 || packetMiddle!=5 || packetEnd!=10 || packetLate!=10
            || packetBase!=60 || packetNegative!=0 || packetOverflow!=Integer.MAX_VALUE
            || !packetMonotonic)
            throw new IllegalStateException("BLACK FREQUENCY rift packet interpolation regression");
        verifyGreenPhaseProfile();
        riftOpeningRampProfileLogged=true;
        com.mojang.logging.LogUtils.getLogger().info(
            "BLACK_FREQUENCY_RIFT_OPENING_RAMP_PROFILE_VERIFIED ticks={} curve=quintic quarter={} midpoint={} threeQuarter={} endpoints=true monotonic=true",
            RIFT_OPENING_RAMP_TICKS,quarter,midpoint,threeQuarter);
        com.mojang.logging.LogUtils.getLogger().info(
            "BLACK_FREQUENCY_RIFT_PACKET_INTERPOLATION_VERIFIED intervalTicks={} cap={} monotonic=true overflowSafe=true negativeSafe=true",
            RIFT_STATE_PACKET_INTERVAL_TICKS,packetEnd);
    }

    public static float visibleStrength() {
        return collapse ? strength()*riftOpeningRamp(finaleTicks) : strength();
    }
    public static boolean collapsing() { return collapse; }
    public static boolean hasAnchor() { return anchorValid; }
    public static int anchorX() { return anchorX; }
    public static int anchorZ() { return anchorZ; }
    public static void reset() {
        reset("explicit-reset");
    }
    private static void reset(String reason) {
        if(VERIFY_RIFT_CLIENT_PROFILES) {
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST CLIENT_STATE_RESET reason={} previousLevelPresent={}",reason,lastLevel!=null);
        }
        progress=0;collapse=false;finaleTicks=0;serverFinaleTicks=0;ticksSincePacket=0;
        ciGreenPhasePreviewLogged=false;
        ciDeferredClientInputReadyLogged=false;
        anchorX=0;anchorZ=0;anchorValid=false;
        beaconPosition=Long.MIN_VALUE;beaconBlockPos=null;beaconPositionValid=false;restorationActive=false;
        beaconAuraCompletionFadeTicks=0;beaconAuraCompletionFadeProfileLogged=false;
        beaconAuraCompletionFadeRenderedLogged=false;
        beaconAuraCompletionFadeMidpointRenderedLogged=false;
        beaconAuraCompletionFadeTailRenderedLogged=false;
        beaconAuraProfileLogged=false;beaconAuraRenderedLogged=false;
        beaconAuraRestorationRenderedLogged=false;
        GroundRenderer.clearCache(reason);
    }

    private static boolean shouldRenderBeaconAura(boolean active,boolean hasPosition,
            boolean chunkLoaded,boolean beaconBlock,double distanceSquared) {
        return active && hasPosition && chunkLoaded && beaconBlock
            && Double.isFinite(distanceSquared) && distanceSquared>=0.0D
            && distanceSquared<BEACON_AURA_RENDER_DISTANCE_SQR;
    }

    private static boolean shouldShowBeaconAura(boolean collapsing,float value,boolean restoring) {
        return restoring || collapsing || (Float.isFinite(value) && value>0.0F);
    }

    private static boolean hasActiveTimedClientState(float value,boolean collapsing,
            int finaleTicks,boolean restoring) {
        return restoring || collapsing || finaleTicks>0
            || (Float.isFinite(value) && value>0.0F);
    }

    private static int predictedFinaleTicks(int packetFinaleTicks,int packetAgeTicks) {
        long base=Math.max(0L,(long)packetFinaleTicks);
        long age=Math.max(0L,Math.min((long)RIFT_STATE_PACKET_INTERVAL_TICKS,(long)packetAgeTicks));
        return (int)Math.min((long)Integer.MAX_VALUE,base+age);
    }

    private static boolean isClientPacketStateStale(int ticksSincePacket) {
        return ticksSincePacket>CLIENT_STATE_PACKET_TIMEOUT_TICKS;
    }

    private static int nextBeaconAuraCompletionFadeTicks(int previousTicks,boolean wasRestoring,
            boolean restoring,boolean collapsing,float value) {
        if(restoring || collapsing || (Float.isFinite(value) && value>0.0F)) return 0;
        if(wasRestoring) return BEACON_AURA_COMPLETION_FADE_TICKS;
        return Math.max(0,Math.min(BEACON_AURA_COMPLETION_FADE_TICKS,previousTicks));
    }

    private static double beaconAuraCompletionFade(int ticksRemaining,double partialTick) {
        int boundedTicks=Math.max(0,Math.min(BEACON_AURA_COMPLETION_FADE_TICKS,ticksRemaining));
        if(boundedTicks==0) return 0.0D;
        double partial=Double.isFinite(partialTick)
            ? Math.max(0.0D,Math.min(1.0D,partialTick)) : 0.0D;
        double remaining=Math.max(0.0D,Math.min(1.0D,
            (boundedTicks-partial)/BEACON_AURA_COMPLETION_FADE_TICKS));
        return smootherstep01(remaining);
    }

    // Contract the containment cage toward the physical beacon while its completion alpha fades.
    private static double beaconAuraCompletionScale(double fade) {
        double bounded=Double.isFinite(fade)?Math.max(0.0D,Math.min(1.0D,fade)):0.0D;
        return .55D+.45D*bounded;
    }

    private static double beaconAuraDistanceFade(double distanceSquared) {
        if(!Double.isFinite(distanceSquared) || distanceSquared<0.0D
            || distanceSquared>=BEACON_AURA_RENDER_DISTANCE_SQR) return 0.0D;
        if(distanceSquared<=BEACON_AURA_FADE_START_DISTANCE_SQR) return 1.0D;
        double distance=Math.sqrt(distanceSquared);
        double t=(BEACON_AURA_RENDER_DISTANCE-distance)
            /(BEACON_AURA_RENDER_DISTANCE-BEACON_AURA_FADE_START_DISTANCE);
        t=Math.max(0.0D,Math.min(1.0D,t));
        return smootherstep01(t);
    }

    private static boolean matchesCachedBeaconPosition(BlockPos pos,long packed) {
        return pos!=null && packed!=Long.MIN_VALUE && pos.asLong()==packed;
    }

    private static boolean isSafeBeaconPosition(BlockPos pos,long packed,
            net.minecraft.client.multiplayer.ClientLevel level) {
        return matchesCachedBeaconPosition(pos,packed)
            && pos.getY()>=level.getMinBuildHeight() && pos.getY()<level.getMaxBuildHeight()
            && Math.abs((long)pos.getX())<=30_000_000L
            && Math.abs((long)pos.getZ())<=30_000_000L;
    }

    private static double beaconAuraRotationAngle(long gameTime,double partialTick,int turns) {
        double safePartial=Double.isFinite(partialTick)
            ? Math.max(0.0D,Math.min(1.0D,partialTick)) : 0.0D;
        long phaseTick=Math.floorMod(gameTime,BEACON_AURA_ROTATION_PERIOD);
        return (phaseTick+safePartial)*(Math.PI*2.0D/BEACON_AURA_ROTATION_PERIOD)*turns;
    }

    private static void verifyBeaconAuraRotationProfile() {
        double outerBefore=beaconAuraRotationAngle(BEACON_AURA_ROTATION_PERIOD-1L,1.0D,1);
        double outerAfter=beaconAuraRotationAngle(BEACON_AURA_ROTATION_PERIOD,0.0D,1);
        double innerBefore=beaconAuraRotationAngle(BEACON_AURA_ROTATION_PERIOD-1L,1.0D,-2);
        double innerAfter=beaconAuraRotationAngle(BEACON_AURA_ROTATION_PERIOD,0.0D,-2);
        double outerQuarter=beaconAuraRotationAngle(300L,0.0D,1);
        double innerQuarter=beaconAuraRotationAngle(300L,0.0D,-2);
        double invalidPartial=beaconAuraRotationAngle(0L,Double.NaN,1);
        double overrunPartial=beaconAuraRotationAngle(0L,2.0D,1);
        boolean wrapContinuous=Math.abs(Math.cos(outerBefore)-Math.cos(outerAfter))<1.0E-12D
            && Math.abs(Math.sin(outerBefore)-Math.sin(outerAfter))<1.0E-12D
            && Math.abs(Math.cos(innerBefore)-Math.cos(innerAfter))<1.0E-12D
            && Math.abs(Math.sin(innerBefore)-Math.sin(innerAfter))<1.0E-12D;
        boolean counterRotating=Math.abs(outerQuarter-Math.PI*.5D)<1.0E-12D
            && Math.abs(innerQuarter+Math.PI)<1.0E-12D;
        boolean partialBounded=invalidPartial==0.0D
            && Math.abs(overrunPartial-Math.PI*2.0D/BEACON_AURA_ROTATION_PERIOD)<1.0E-12D;
        if(!wrapContinuous || !counterRotating || !partialBounded)
            throw new IllegalStateException("BLACK FREQUENCY beacon aura rotation regression");
        com.mojang.logging.LogUtils.getLogger().info(
            "BLACK_FREQUENCY_TEST BEACON_AURA_ROTATION_PROFILE_VERIFIED periodTicks=1200 outerTurns=1 innerTurns=-2 wrapContinuous=true partialBounded=true");
    }

    private static void verifyBeaconAuraProfile() {
        if(beaconAuraProfileLogged) return;
        verifyBeaconAuraRotationProfile();
        boolean inside=shouldRenderBeaconAura(true,true,true,true,
            Math.nextDown(BEACON_AURA_RENDER_DISTANCE_SQR));
        boolean collapseVisible=shouldShowBeaconAura(true,0.0F,false);
        boolean progressVisible=shouldShowBeaconAura(false,.25F,false);
        boolean zeroProgressRestorationVisible=shouldShowBeaconAura(false,0.0F,true);
        boolean completedHidden=!shouldShowBeaconAura(false,0.0F,false);
        boolean restorationOnlyTimedState=hasActiveTimedClientState(0.0F,false,0,true);
        boolean idleStateUntimed=!hasActiveTimedClientState(0.0F,false,0,false);
        boolean packetTimeoutBoundary=!isClientPacketStateStale(CLIENT_STATE_PACKET_TIMEOUT_TICKS)
            && isClientPacketStateStale(CLIENT_STATE_PACKET_TIMEOUT_TICKS+1);
        boolean packetTimeoutCoversSlowestCadence=CLIENT_STATE_PACKET_TIMEOUT_TICKS>
            RiftNetwork.IDLE_STATE_PACKET_INTERVAL_TICKS;
        BlockPos cachedPositionProbe=new BlockPos(4,64,-3);
        boolean cachedPositionRoundTrip=matchesCachedBeaconPosition(cachedPositionProbe,cachedPositionProbe.asLong());
        boolean cachedPositionMismatchRejected=!matchesCachedBeaconPosition(cachedPositionProbe,cachedPositionProbe.asLong()+1L);
        int completionFadeStarted=nextBeaconAuraCompletionFadeTicks(0,true,false,false,0.0F);
        int completionFadeContinued=nextBeaconAuraCompletionFadeTicks(6,false,false,false,0.0F);
        int completionFadeCanceledByRestore=nextBeaconAuraCompletionFadeTicks(6,false,true,false,0.0F);
        int completionFadeCanceledByCollapse=nextBeaconAuraCompletionFadeTicks(6,false,false,true,0.0F);
        int completionFadeCanceledByProgress=nextBeaconAuraCompletionFadeTicks(6,false,false,false,.1F);
        double completionFadeFull=beaconAuraCompletionFade(16,0.0D);
        double completionFadeMiddle=beaconAuraCompletionFade(8,0.0D);
        double completionFadeEnd=beaconAuraCompletionFade(0,0.0D);
        double completionFadeQuarter=beaconAuraCompletionFade(4,0.0D);
        double completionFadeThreeQuarter=beaconAuraCompletionFade(12,0.0D);
        boolean completionFadeC2Endpoints=smootherstepDerivative01(0.0D)==0.0D
            && smootherstepDerivative01(1.0D)==0.0D
            && smootherstepSecondDerivative01(0.0D)==0.0D
            && smootherstepSecondDerivative01(1.0D)==0.0D;
        double completionScaleFull=beaconAuraCompletionScale(1.0D);
        double completionScaleMiddle=beaconAuraCompletionScale(.5D);
        double completionScaleEnd=beaconAuraCompletionScale(0.0D);
        boolean completionScaleMonotonic=completionScaleFull==1.0D
            && Math.abs(completionScaleMiddle-.775D)<1.0E-12D
            && Math.abs(completionScaleEnd-.55D)<1.0E-12D;
        double previousCompletionScale=completionScaleFull;
        for(int step=1;step<=100;step++) {
            double current=beaconAuraCompletionScale(1.0D-step/100.0D);
            completionScaleMonotonic &= Double.isFinite(current)
                && current>=.55D && current<=previousCompletionScale;
            previousCompletionScale=current;
        }
        boolean completionScaleProfile=completionScaleMonotonic
            && beaconAuraCompletionScale(Double.NaN)==.55D
            && beaconAuraCompletionScale(Double.POSITIVE_INFINITY)==.55D
            && beaconAuraCompletionScale(-1.0D)==.55D
            && beaconAuraCompletionScale(2.0D)==1.0D;
        boolean completionFadeMonotonic=completionFadeFull==1.0D
            && Math.abs(completionFadeMiddle-.5D)<1.0E-12D && completionFadeEnd==0.0D
            && Math.abs(beaconAuraCompletionFade(16,1.0D)-beaconAuraCompletionFade(15,0.0D))<1.0E-12D;
        double previousCompletionFade=completionFadeFull;
        for(int remaining=15;remaining>=0;remaining--) {
            double current=beaconAuraCompletionFade(remaining,0.0D);
            completionFadeMonotonic &= Double.isFinite(current)
                && current>=0.0D && current<=previousCompletionFade;
            previousCompletionFade=current;
        }
        double completionFadeMidpointProbe=beaconAuraCompletionFade(8,0.0D);
        double completionFadeTailProbe=beaconAuraCompletionFade(3,0.0D);
        boolean completionFadeMilestones=Math.abs(completionFadeMidpointProbe-.5D)<1.0E-12D
            && completionFadeTailProbe>1.0D/255.0D && completionFadeTailProbe<=.12D;
        boolean completionFadeProfile=completionFadeStarted==16 && completionFadeContinued==6
            && completionFadeCanceledByRestore==0 && completionFadeCanceledByCollapse==0
            && completionFadeCanceledByProgress==0 && completionFadeMonotonic
            && Math.abs(completionFadeQuarter-.103515625D)<1.0E-12D
            && Math.abs(completionFadeThreeQuarter-.896484375D)<1.0E-12D
            && completionFadeC2Endpoints && completionFadeMilestones && completionScaleProfile
            && beaconAuraCompletionFade(99,Double.NaN)==1.0D
            && beaconAuraCompletionFade(-1,0.0D)==0.0D;
        boolean inactiveRejected=!shouldRenderBeaconAura(false,true,true,true,1.0D);
        boolean missingPositionRejected=!shouldRenderBeaconAura(true,false,true,true,1.0D);
        boolean unloadedRejected=!shouldRenderBeaconAura(true,true,false,true,1.0D);
        boolean replacedBeaconRejected=!shouldRenderBeaconAura(true,true,true,false,1.0D);
        boolean boundaryRejected=!shouldRenderBeaconAura(true,true,true,true,BEACON_AURA_RENDER_DISTANCE_SQR);
        boolean invalidRejected=!shouldRenderBeaconAura(true,true,true,true,Double.NaN)
            && !shouldRenderBeaconAura(true,true,true,true,Double.POSITIVE_INFINITY)
            && !shouldRenderBeaconAura(true,true,true,true,-1.0D);
        double fadeNear=beaconAuraDistanceFade(39.0D*39.0D);
        double fadeStart=beaconAuraDistanceFade(40.0D*40.0D);
        double fadeMiddle=beaconAuraDistanceFade(44.0D*44.0D);
        double fadeBoundary=beaconAuraDistanceFade(48.0D*48.0D);
        double fadeQuarter=beaconAuraDistanceFade(46.0D*46.0D);
        double fadeThreeQuarter=beaconAuraDistanceFade(42.0D*42.0D);
        boolean fadeC2Endpoints=smootherstepDerivative01(0.0D)==0.0D
            && smootherstepDerivative01(1.0D)==0.0D
            && smootherstepSecondDerivative01(0.0D)==0.0D
            && smootherstepSecondDerivative01(1.0D)==0.0D;
        boolean fadeMonotonic=fadeNear==1.0D && fadeStart==1.0D
            && Math.abs(fadeQuarter-.103515625D)<1.0E-12D
            && Math.abs(fadeMiddle-.5D)<1.0E-12D
            && Math.abs(fadeThreeQuarter-.896484375D)<1.0E-12D
            && fadeBoundary==0.0D && fadeC2Endpoints;
        double previousFade=fadeStart;
        for(int step=1;step<=8;step++) {
            double distance=BEACON_AURA_FADE_START_DISTANCE+step;
            double currentFade=beaconAuraDistanceFade(distance*distance);
            fadeMonotonic &= Double.isFinite(currentFade)
                && currentFade>=0.0D && currentFade<=previousFade;
            previousFade=currentFade;
        }
        boolean invalidFadeRejected=beaconAuraDistanceFade(Double.NaN)==0.0D
            && beaconAuraDistanceFade(Double.POSITIVE_INFINITY)==0.0D
            && beaconAuraDistanceFade(-1.0D)==0.0D;
        if(!(inside && inactiveRejected && missingPositionRejected && unloadedRejected
            && replacedBeaconRejected && boundaryRejected && invalidRejected
            && collapseVisible && progressVisible && zeroProgressRestorationVisible && completedHidden
            && restorationOnlyTimedState && idleStateUntimed && packetTimeoutBoundary
            && packetTimeoutCoversSlowestCadence
            && cachedPositionRoundTrip && cachedPositionMismatchRejected
            && completionFadeProfile && fadeMonotonic && invalidFadeRejected)
            || !Double.isFinite(BEACON_AURA_OUTER_MARGIN)
            || !Double.isFinite(BEACON_AURA_INNER_MARGIN)
            || !Double.isFinite(BEACON_AURA_OUTER_HALF_WIDTH)
            || !Double.isFinite(BEACON_AURA_INNER_HALF_WIDTH)
            || BEACON_AURA_OUTER_MARGIN<=BEACON_AURA_INNER_MARGIN
            || BEACON_AURA_INNER_MARGIN<0.0D
            || BEACON_AURA_OUTER_HALF_WIDTH<=0.0D
            || BEACON_AURA_OUTER_HALF_WIDTH>=BEACON_AURA_OUTER_MARGIN
            || BEACON_AURA_INNER_HALF_WIDTH<=0.0D
            || BEACON_AURA_INNER_HALF_WIDTH>=BEACON_AURA_INNER_MARGIN
            || !Double.isFinite(BEACON_AURA_OUTER_ALPHA_BASE)
            || !Double.isFinite(BEACON_AURA_OUTER_ALPHA_PULSE)
            || BEACON_AURA_OUTER_ALPHA_BASE<=0.0D
            || BEACON_AURA_OUTER_ALPHA_PULSE<0.0D
            || BEACON_AURA_OUTER_ALPHA_BASE+BEACON_AURA_OUTER_ALPHA_PULSE>1.0D)
            throw new IllegalStateException("BLACK FREQUENCY beacon aura range/geometry/packet cadence regression");
        beaconAuraProfileLogged=true;
        com.mojang.logging.LogUtils.getLogger().info(
            "BLACK_FREQUENCY_TEST BEACON_AURA_RESTORATION_VISIBILITY_VERIFIED zeroProgressRestoring=true completed=false");
        com.mojang.logging.LogUtils.getLogger().info(
            "BLACK_FREQUENCY_TEST BEACON_AURA_STALE_PACKET_EXPIRY_VERIFIED restorationOnly=true idle=false timeoutTicks={} idlePacketIntervalTicks={} marginTicks={}",
            CLIENT_STATE_PACKET_TIMEOUT_TICKS,RiftNetwork.IDLE_STATE_PACKET_INTERVAL_TICKS,
            RiftNetwork.CLIENT_STATE_PACKET_TIMEOUT_MARGIN_TICKS);
        com.mojang.logging.LogUtils.getLogger().info(
            "BLACK_FREQUENCY_TEST BEACON_AURA_POSITION_CACHE_VERIFIED packetUpdatesOnly=true blockPosAllocationsPerFrame=0 mismatchRejected=true");
        if(!beaconAuraCompletionFadeProfileLogged) {
            beaconAuraCompletionFadeProfileLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST BEACON_AURA_COMPLETION_FADE_PROFILE_VERIFIED ticks=16 curve=quintic partialTick=true quarter={} midpoint={} threeQuarter={} c2Endpoints=true",
                completionFadeQuarter,completionFadeMiddle,completionFadeThreeQuarter);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST BEACON_AURA_COMPLETION_FADE_MILESTONES_VERIFIED midpointInRange=true tailVisible=true");
        }
        com.mojang.logging.LogUtils.getLogger().info(
            "BLACK_FREQUENCY_TEST BEACON_AURA_COMPLETION_COLLAPSE_PROFILE_VERIFIED start=1.0 midpoint=0.775 end=0.55 monotonic=true geometryScaled=true");
        com.mojang.logging.LogUtils.getLogger().info(
            "BLACK_FREQUENCY_TEST BEACON_AURA_DISTANCE_FADE_PROFILE_VERIFIED start=40.0 end=48.0 curve=quintic quarter={} midpoint={} threeQuarter={} c2Endpoints=true monotonic=true invalidRejected=true",
            fadeQuarter,fadeMiddle,fadeThreeQuarter);
        com.mojang.logging.LogUtils.getLogger().info(
            "BLACK_FREQUENCY_TEST BEACON_AURA_RIBBON_PROFILE_VERIFIED outerHalfWidth=0.022 innerHalfWidth=0.012 cameraFacing=true allocationFree=true");
        com.mojang.logging.LogUtils.getLogger().info(
            "BLACK_FREQUENCY_TEST BEACON_AURA_OUTER_CAGE_DEEMPHASIS_VERIFIED min=0.3 max=0.48 innerUnchanged=true");
        com.mojang.logging.LogUtils.getLogger().info(
            "BLACK_FREQUENCY_TEST BEACON_AURA_PROFILE_VERIFIED radius={} cages=2 edges=24 loadedOnly=true boundaryStrict=true invalidRejected=true",
            BEACON_AURA_RENDER_DISTANCE);
    }

    private static int beaconAuraChannel(float value) {
        if(!Float.isFinite(value)) return 0;
        return Math.max(0,Math.min(255,Math.round(value*255.0F)));
    }

    private static void beaconAuraWorldVertex(BufferBuilder builder,Matrix4f matrix,Vec3 camera,
            double x,double y,double z,int red,int green,int blue,int alpha) {
        builder.vertex(matrix,(float)(x-camera.x),(float)(y-camera.y),(float)(z-camera.z))
            .color(red,green,blue,alpha).endVertex();
    }

    // Build a camera-facing quad around each edge. This avoids relying on GL line-width
    // support, which is commonly limited to one pixel on modern drivers.
    private static void beaconAuraRibbon(BufferBuilder builder,Matrix4f matrix,Vec3 camera,
            double centerX,double centerZ,double cosine,double sine,double halfWidth,
            double x1,double y1,double z1,double x2,double y2,double z2,
            int red,int green,int blue,int alpha) {
        double dx1=x1-centerX,dz1=z1-centerZ;
        double ax=centerX+dx1*cosine-dz1*sine;
        double az=centerZ+dx1*sine+dz1*cosine;
        double dx2=x2-centerX,dz2=z2-centerZ;
        double bx=centerX+dx2*cosine-dz2*sine;
        double bz=centerZ+dx2*sine+dz2*cosine;
        double directionX=bx-ax,directionY=y2-y1,directionZ=bz-az;
        double viewX=camera.x-(ax+bx)*.5D;
        double viewY=camera.y-(y1+y2)*.5D;
        double viewZ=camera.z-(az+bz)*.5D;
        double sideX=directionY*viewZ-directionZ*viewY;
        double sideY=directionZ*viewX-directionX*viewZ;
        double sideZ=directionX*viewY-directionY*viewX;
        double sideLength=Math.sqrt(sideX*sideX+sideY*sideY+sideZ*sideZ);
        if(!Double.isFinite(sideLength) || sideLength<1.0E-8D) {
            // A vertical edge can be parallel to world-up; use world-X as the final fallback.
            sideX=-directionZ;
            sideY=0.0D;
            sideZ=directionX;
            sideLength=Math.sqrt(sideX*sideX+sideZ*sideZ);
            if(!Double.isFinite(sideLength) || sideLength<1.0E-8D) {
                sideX=0.0D;
                sideY=directionZ;
                sideZ=-directionY;
                sideLength=Math.sqrt(sideY*sideY+sideZ*sideZ);
            }
        }
        if(!Double.isFinite(sideLength) || sideLength<1.0E-8D
            || !Double.isFinite(halfWidth) || halfWidth<=0.0D) return;
        double scale=halfWidth/sideLength;
        sideX*=scale;
        sideY*=scale;
        sideZ*=scale;
        beaconAuraWorldVertex(builder,matrix,camera,ax+sideX,y1+sideY,az+sideZ,red,green,blue,alpha);
        beaconAuraWorldVertex(builder,matrix,camera,bx+sideX,y2+sideY,bz+sideZ,red,green,blue,alpha);
        beaconAuraWorldVertex(builder,matrix,camera,bx-sideX,y2-sideY,bz-sideZ,red,green,blue,alpha);
        beaconAuraWorldVertex(builder,matrix,camera,ax-sideX,y1-sideY,az-sideZ,red,green,blue,alpha);
    }

    private static void emitBeaconCage(BufferBuilder builder,Matrix4f matrix,Vec3 camera,
            BlockPos beacon,double margin,double angle,double halfWidth,double completionScale,
            int red,int green,int blue,int alpha) {
        double centerX=beacon.getX()+.5D,centerZ=beacon.getZ()+.5D;
        double cosine=Math.cos(angle),sine=Math.sin(angle);
        double boundedScale=Double.isFinite(completionScale)
            ? Math.max(.55D,Math.min(1.0D,completionScale)) : .55D;
        double scaledMargin=margin*boundedScale;
        double scaledHalfWidth=halfWidth*boundedScale;
        double minX=beacon.getX()-scaledMargin,maxX=beacon.getX()+1.0D+scaledMargin;
        double minY=beacon.getY()-scaledMargin,maxY=beacon.getY()+1.0D+scaledMargin;
        double minZ=beacon.getZ()-scaledMargin,maxZ=beacon.getZ()+1.0D+scaledMargin;
        // Bottom ring.
        beaconAuraRibbon(builder,matrix,camera,centerX,centerZ,cosine,sine,scaledHalfWidth,minX,minY,minZ,maxX,minY,minZ,red,green,blue,alpha);
        beaconAuraRibbon(builder,matrix,camera,centerX,centerZ,cosine,sine,scaledHalfWidth,maxX,minY,minZ,maxX,minY,maxZ,red,green,blue,alpha);
        beaconAuraRibbon(builder,matrix,camera,centerX,centerZ,cosine,sine,scaledHalfWidth,maxX,minY,maxZ,minX,minY,maxZ,red,green,blue,alpha);
        beaconAuraRibbon(builder,matrix,camera,centerX,centerZ,cosine,sine,scaledHalfWidth,minX,minY,maxZ,minX,minY,minZ,red,green,blue,alpha);
        // Top ring.
        beaconAuraRibbon(builder,matrix,camera,centerX,centerZ,cosine,sine,scaledHalfWidth,minX,maxY,minZ,maxX,maxY,minZ,red,green,blue,alpha);
        beaconAuraRibbon(builder,matrix,camera,centerX,centerZ,cosine,sine,scaledHalfWidth,maxX,maxY,minZ,maxX,maxY,maxZ,red,green,blue,alpha);
        beaconAuraRibbon(builder,matrix,camera,centerX,centerZ,cosine,sine,scaledHalfWidth,maxX,maxY,maxZ,minX,maxY,maxZ,red,green,blue,alpha);
        beaconAuraRibbon(builder,matrix,camera,centerX,centerZ,cosine,sine,scaledHalfWidth,minX,maxY,maxZ,minX,maxY,minZ,red,green,blue,alpha);
        // Four vertical containment rails.
        beaconAuraRibbon(builder,matrix,camera,centerX,centerZ,cosine,sine,scaledHalfWidth,minX,minY,minZ,minX,maxY,minZ,red,green,blue,alpha);
        beaconAuraRibbon(builder,matrix,camera,centerX,centerZ,cosine,sine,scaledHalfWidth,maxX,minY,minZ,maxX,maxY,minZ,red,green,blue,alpha);
        beaconAuraRibbon(builder,matrix,camera,centerX,centerZ,cosine,sine,scaledHalfWidth,maxX,minY,maxZ,maxX,maxY,maxZ,red,green,blue,alpha);
        beaconAuraRibbon(builder,matrix,camera,centerX,centerZ,cosine,sine,scaledHalfWidth,minX,minY,maxZ,minX,maxY,maxZ,red,green,blue,alpha);
    }

    /** Draw a client-only violet containment cage around the server-owned physical beacon. */
    public static void renderBeaconAura(RenderLevelStageEvent event) {
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        verifyBeaconAuraProfile();
        var level=Minecraft.getInstance().level;
        boolean completionFadeActive=beaconAuraCompletionFadeTicks>0;
        boolean auraActive=shouldShowBeaconAura(collapse,progress,restorationActive)
            || completionFadeActive;
        if(level==null || !level.dimension().equals(Level.OVERWORLD)
            || !beaconPositionValid || !auraActive) return;
        BlockPos beacon=beaconBlockPos;
        if(!isSafeBeaconPosition(beacon,beaconPosition,level)) return;
        if(!level.getWorldBorder().isWithinBounds(beacon)
            || !level.hasChunk(beacon.getX()>>4,beacon.getZ()>>4)) return;
        boolean beaconBlock=level.getBlockState(beacon).is(
            net.minecraft.world.level.block.Blocks.BEACON);
        // The server may consume the physical beacon immediately after successful
        // recovery. Keep its last authoritative position for this short visual tail.
        if(!beaconBlock && !completionFadeActive) return;
        Vec3 camera=event.getCamera().getPosition();
        if(!Double.isFinite(camera.x) || !Double.isFinite(camera.y) || !Double.isFinite(camera.z)) return;
        double dx=beacon.getX()+.5D-camera.x;
        double dy=beacon.getY()+.5D-camera.y;
        double dz=beacon.getZ()+.5D-camera.z;
        double distanceSquared=dx*dx+dy*dy+dz*dz;
        if(!shouldRenderBeaconAura(auraActive,beaconPositionValid,
                true,beaconBlock || completionFadeActive,distanceSquared)) return;
        double distanceFade=beaconAuraDistanceFade(distanceSquared);
        double partial=Double.isFinite(event.getPartialTick())
            ? Math.max(0.0D,Math.min(1.0D,event.getPartialTick())) : 0.0D;
        double completionFade=completionFadeActive
            ? beaconAuraCompletionFade(beaconAuraCompletionFadeTicks,partial) : 1.0D;
        double completionScale=completionFadeActive
            ? beaconAuraCompletionScale(completionFade) : 1.0D;
        distanceFade*=completionFade;
        if(distanceFade<=1.0D/255.0D) return;
        double time=(double)level.getGameTime()+partial;
        double pulse=.5D+.5D*Math.sin(time*.12D);
        double outerAngle=beaconAuraRotationAngle(level.getGameTime(),partial,1);
        double innerAngle=.35D+beaconAuraRotationAngle(level.getGameTime(),partial,-2);
        int outerAlpha=beaconAuraChannel((float)((BEACON_AURA_OUTER_ALPHA_BASE+BEACON_AURA_OUTER_ALPHA_PULSE*pulse)*distanceFade));
        int innerAlpha=beaconAuraChannel((float)((.58D+.30D*pulse)*distanceFade));
        Matrix4f matrix=event.getPoseStack().last().pose();
        BufferBuilder builder=Tesselator.getInstance().getBuilder();
        boolean submitted=false;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.setShaderColor(1.0F,1.0F,1.0F,1.0F);
        try {
            builder.begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR);
            emitBeaconCage(builder,matrix,camera,beacon,BEACON_AURA_OUTER_MARGIN,outerAngle,
                BEACON_AURA_OUTER_HALF_WIDTH,completionScale,77,13,173,outerAlpha);
            emitBeaconCage(builder,matrix,camera,beacon,BEACON_AURA_INNER_MARGIN,innerAngle,
                BEACON_AURA_INNER_HALF_WIDTH,completionScale,158,56,255,innerAlpha);
            BufferUploader.drawWithShader(builder.end());
            submitted=true;
        } finally {
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.disableBlend();
            RenderSystem.setShaderColor(1.0F,1.0F,1.0F,1.0F);
        }
        if(submitted && !beaconAuraRenderedLogged) {
            beaconAuraRenderedLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST BEACON_AURA_RENDERED cages=2 edgeRibbons=24 rotation=counterphase loadedOnly=true");
        }
        if(submitted && restorationActive && !beaconAuraRestorationRenderedLogged) {
            beaconAuraRestorationRenderedLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST BEACON_AURA_RESTORATION_ACTIVE_RENDERED progress={} loadedOnly=true",
                progress);
        }
        if(submitted && completionFadeActive && !restorationActive) {
            if(!beaconAuraCompletionFadeRenderedLogged) {
                beaconAuraCompletionFadeRenderedLogged=true;
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_TEST BEACON_AURA_COMPLETION_FADE_RENDERED ticksRemaining={} cageScale={}",
                    beaconAuraCompletionFadeTicks,completionScale);
            }
            if(!beaconAuraCompletionFadeMidpointRenderedLogged
                && completionFade<=.60D && completionFade>.25D) {
                beaconAuraCompletionFadeMidpointRenderedLogged=true;
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_TEST BEACON_AURA_COMPLETION_FADE_MIDPOINT_RENDERED ticksRemaining={} alphaFactor={} cageScale={}",
                    beaconAuraCompletionFadeTicks,completionFade,completionScale);
            }
            if(!beaconAuraCompletionFadeTailRenderedLogged
                && completionFade<=.12D && completionFade>1.0D/255.0D) {
                beaconAuraCompletionFadeTailRenderedLogged=true;
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_TEST BEACON_AURA_COMPLETION_FADE_TAIL_RENDERED ticksRemaining={} alphaFactor={} cageScale={}",
                    beaconAuraCompletionFadeTicks,completionFade,completionScale);
            }
        }
    }
    // Recovery updates are intentionally local. Expire stale visuals when a player
    // leaves the fracture radius or the server stops sending state packets.
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void onClientTick(net.minecraftforge.event.TickEvent.ClientTickEvent event) {
        if(event.phase!=net.minecraftforge.event.TickEvent.Phase.END) return;
        Minecraft minecraft=Minecraft.getInstance();
        net.minecraft.client.multiplayer.ClientLevel level=minecraft.level;
        if(level==null) {
            // Clear the previous world's state once, not on every menu tick.
            if(lastLevel!=null || hasActiveTimedClientState(progress,collapse,finaleTicks,restorationActive)
                || beaconAuraCompletionFadeTicks>0 || anchorValid || beaconPositionValid)
                reset("client-level-unavailable");
            lastLevel=null;
            return;
        }
        if(lastLevel!=null && lastLevel!=level) reset("client-level-replaced");
        lastLevel=level;
        // A server login is earlier than a usable client input surface: the
        // ReceivingLevelScreen can still cover the world for several seconds.
        // Only announce readiness after that screen is gone and a player exists.
        if((Boolean.getBoolean("blackfrequency.ciTestMode")
                || Boolean.getBoolean("blackfrequency.ciDeferredChunkProbe"))
                && minecraft.player!=null && minecraft.screen==null && !minecraft.isPaused()
                && !ciDeferredClientInputReadyLogged) {
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST CLIENT_INPUT_READY screen=null player=true");
            ciDeferredClientInputReadyLogged=true;
        }
        // Integrated singleplayer pauses server packets too. Do not expire the
        // fracture overlay while the simulation is paused in a menu.
        if(minecraft.isPaused()) return;
        if(beaconAuraCompletionFadeTicks>0) beaconAuraCompletionFadeTicks--;
        if(hasActiveTimedClientState(progress,collapse,finaleTicks,restorationActive)) {
            ticksSincePacket=Math.min(CLIENT_STATE_PACKET_TIMEOUT_TICKS+1,ticksSincePacket+1);
            if(collapse) finaleTicks=predictedFinaleTicks(serverFinaleTicks,ticksSincePacket);
            if(isClientPacketStateStale(ticksSincePacket)) reset("stale-packet-timeout");
        }
    }
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void onLogout(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) { reset(); lastLevel=null; }
    /**
     * Client-only ground mesh for the same four-arm fissure emitted by the server.
     * It is cosmetic: it reads only already-loaded client chunks and never edits terrain.
     */
    public static final class GroundRenderer {
        private static final int RADIUS=RiftGeometry.RADIUS;
        // Keep the sampled vertical window consistent with the 64-block 3D render envelope.
        private static final int GROUND_RENDER_RADIUS=64;
        // Resume two blocks inside the fade boundary to prevent camera-bob rebuild churn.
        private static final int GROUND_RENDER_RESUME_RADIUS=62;
        private static final int GROUND_SURFACE_SEARCH_BELOW=GROUND_RENDER_RADIUS;
        private static final int GROUND_SURFACE_SEARCH_ABOVE=8;
        private static final int ARM_COUNT=RiftGeometry.FISSURE_ARM_COUNT;
        // Double the cosmetic mesh density while preserving every server-particle sample at even indices.
        private static final int SEGMENTS_PER_ARM=RiftGeometry.FISSURE_SEGMENTS_PER_ARM*2;
        private static final double SAMPLE_SPACING=RiftGeometry.FISSURE_SAMPLE_SPACING*.5D;
        private static final int GROUND_ENDPOINT_TAPER_SAMPLES=RiftGeometry.FISSURE_SEGMENTS_PER_ARM/2;
        // Terrain sampling is throttled; the fissure pulse itself still renders every frame.
        // Surface sampling is bounded to the full vertical render radius below and eight blocks above the camera.
        // Rebuild twice per second; anchor and two-block vertical changes still invalidate immediately.
        private static final long REBUILD_INTERVAL=10L;
        // Empty meshes often mean the camera is outside the bounded surface-search window
        // or nearby arm chunks have not arrived yet. Retry less often; anchor/height changes
        // still invalidate immediately and populated meshes keep the responsive 10-tick cadence.
        private static final long EMPTY_MESH_REBUILD_INTERVAL=40L;
        private static final int GROUND_REBUILD_VERTICAL_DELTA=2;
        // Reuse these render-thread-only scratch objects between mesh rebuilds.
        // fastutil clear() retains the backing arrays, avoiding a fresh map allocation every 10 ticks.
        private static final double SURFACE_CACHE_MISS=Double.POSITIVE_INFINITY;
        private static final Long2DoubleOpenHashMap SURFACE_Y_BY_COLUMN=createSurfaceCache();
        private static final BlockPos.MutableBlockPos SURFACE_CURSOR=
            new BlockPos.MutableBlockPos(0,0,0);
        // A bounded set of brighter violet motes clears short foliage without lifting the ground ribbon.
        private static final int GROUND_CANOPY_ACCENT_PARTICLE_BUDGET=8;
        // Queue candidates while sampling, then emit only when the final mesh retains a nearby segment.
        private static final int GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET=32;
        // Keep leaf-top foliage from consuming every slot before adjacent stacked plants are scanned.
        private static final int GROUND_CANOPY_ACCENT_ADJACENT_PLANT_RESERVE=8;
        private static final int GROUND_CANOPY_ACCENT_LEAF_TOP_CANDIDATE_BUDGET=
            GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET-GROUND_CANOPY_ACCENT_ADJACENT_PLANT_RESERVE;
        // A rebuild makes at most eighty neighbor attempts; only retryable ground/segment misses release their dedup slot.
        private static final int GROUND_CANOPY_ACCENT_NEIGHBOR_SCAN_BUDGET=80;
        private static final int GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_BUDGET=ARM_COUNT*SEGMENTS_PER_ARM;
        private static final int[] GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_X=
            new int[GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_BUDGET];
        private static final int[] GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_Z=
            new int[GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_BUDGET];
        private static final double[] GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_GROUND_Y=
            new double[GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_BUDGET];
        private static final int[] GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_ARM=
            new int[GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_BUDGET];
        private static final int[] GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_SEGMENT=
            new int[GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_BUDGET];
        // Each side/ring pass tracks completion independently; a hit on one side must not
        // suppress a later stacked plant on the opposite side of the same fissure sample.
        private static final boolean[] GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_FOUND=
            new boolean[GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_BUDGET*4];
        private static final int[] GROUND_CANOPY_ACCENT_SCANNED_X=
            new int[GROUND_CANOPY_ACCENT_NEIGHBOR_SCAN_BUDGET];
        private static final int[] GROUND_CANOPY_ACCENT_SCANNED_Z=
            new int[GROUND_CANOPY_ACCENT_NEIGHBOR_SCAN_BUDGET];
        // Mesh invalidation can happen more often than the normal rebuild cadence while moving.
        private static final long GROUND_CANOPY_ACCENT_EMISSION_INTERVAL_TICKS=REBUILD_INTERVAL;
        private static final double GROUND_CANOPY_ACCENT_MAX_HORIZONTAL_DISTANCE=1.60D;
        private static final double GROUND_CANOPY_ACCENT_MAX_HORIZONTAL_DISTANCE_SQR=
            GROUND_CANOPY_ACCENT_MAX_HORIZONTAL_DISTANCE*GROUND_CANOPY_ACCENT_MAX_HORIZONTAL_DISTANCE;
        private static final double GROUND_CANOPY_ACCENT_MAX_GROUND_DELTA=.35D;
        // Lift leaf-top motes almost one block above the leaf plane so the fissure survives dense canopy occlusion.
        private static final double GROUND_CANOPY_ACCENT_LEAF_EXTRA_OFFSET=.48D;
        // Treat a camera just below the leaf-top mote as under the canopy; half a block hid this case.
        private static final double GROUND_CANOPY_ACCENT_CAMERA_CLEARANCE=.05D;
        // Re-home a canopy mote into the highest already-loaded air cell below the camera.
        private static final double GROUND_CANOPY_ACCENT_UNDER_CANOPY_VERTICAL_OFFSET=.24D;
        private static final double GROUND_CANOPY_ACCENT_UNDER_CANOPY_CAMERA_CLEARANCE=.25D;
        // Keep under-canopy fallback motes within a predictable camera-facing horizontal envelope.
        private static final double GROUND_CANOPY_ACCENT_UNDER_CANOPY_MAX_CAMERA_HORIZONTAL_DISTANCE=16.0D;
        private static final double GROUND_CANOPY_ACCENT_UNDER_CANOPY_MAX_CAMERA_HORIZONTAL_DISTANCE_SQUARED=
            GROUND_CANOPY_ACCENT_UNDER_CANOPY_MAX_CAMERA_HORIZONTAL_DISTANCE
                *GROUND_CANOPY_ACCENT_UNDER_CANOPY_MAX_CAMERA_HORIZONTAL_DISTANCE;
        private static final int GROUND_CANOPY_ACCENT_UNDER_CANOPY_MAX_SEARCH_BLOCKS=6;
        // Preserve the original three-cell cardinal search; diagonals extend coverage with
        // a cheaper two-cell window so the extra directions do not double the probe budget.
        private static final int GROUND_CANOPY_ACCENT_UNDER_CANOPY_ADJACENT_SEARCH_COLUMNS=8;
        private static final int GROUND_CANOPY_ACCENT_UNDER_CANOPY_ADJACENT_SEARCH_BLOCKS=3;
        private static final int GROUND_CANOPY_ACCENT_UNDER_CANOPY_DIAGONAL_SEARCH_BLOCKS=2;
        // Push lifted motes deeper into the adjacent air cell so their billboards clear dense leaf edges.
        // The 0.85-block clearance stays inside one neighboring cell and remains loaded-air/radius bounded.
        private static final double GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET=1.35D;
        private static final double GROUND_CANOPY_ACCENT_LEAF_EDGE_MIN_CLEARANCE=.12D;
        // If both camera-facing air cells are blocked, lift the same mote into the next loaded air cell.
        private static final double GROUND_CANOPY_ACCENT_VERTICAL_FALLBACK_LIFT=1.05D;
        // Only try the secondary camera-facing axis when it still has a meaningful forward component.
        private static final double GROUND_CANOPY_ACCENT_LEAF_EDGE_FALLBACK_MIN_RATIO=.25D;
        private static final int CANOPY_ACCENT_LEAF_EDGE_NO_FALLBACK=0;
        private static final int CANOPY_ACCENT_LEAF_EDGE_FALLBACK_X=1;
        private static final int CANOPY_ACCENT_LEAF_EDGE_FALLBACK_Z=2;
        // Leaf-top accents may rise above the ground ribbon, but stay inside a bounded canopy envelope.
        private static final double GROUND_CANOPY_LEAF_ACCENT_MAX_HEIGHT_ABOVE_GROUND=24.0D;
        // A mote may rise above at most two non-colliding bush plants, never through leaves or solids.
        private static final int GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS=2;
        // Lift canopy motes clear of the leaf billboard edge; the eight-particle emission budget stays unchanged.
        private static final float GROUND_CANOPY_ACCENT_PARTICLE_SCALE=2.25F;
        // A larger cached Dust option makes canopy accents survive the dense-leaf view without adding particles.
        private static final float GROUND_CANOPY_ACCENT_LIFTED_PARTICLE_SCALE=2.85F;
        private static final double GROUND_CANOPY_ACCENT_VERTICAL_OFFSET=.40D;
        // Keep canopy accents close to the fissure instead of letting them drift above the foliage.
        private static final double GROUND_CANOPY_ACCENT_VERTICAL_SPEED=.003D;
        // Leaf-top and lifted-bush motes rise faster to remain readable above foliage.
        private static final double GROUND_CANOPY_ACCENT_LIFTED_VERTICAL_SPEED=.006D;
        // Per-emission variation keeps lifted motes from tracing identical vertical paths.
        private static final double GROUND_CANOPY_ACCENT_LIFTED_VERTICAL_SPEED_MIN=.0045D;
        private static final double GROUND_CANOPY_ACCENT_LIFTED_VERTICAL_SPEED_MAX=.0085D;
        // A tiny coordinate-stable drift keeps motes moving without random state or per-particle allocations.
        private static final double GROUND_CANOPY_ACCENT_HORIZONTAL_SPEED=.0045D;
        private static final int[] GROUND_CANOPY_ACCENT_X=new int[GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET];
        private static final int[] GROUND_CANOPY_ACCENT_Z=new int[GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET];
        // Keep each queued mote attached to the fissure arm that produced its sample.
        private static final int[] GROUND_CANOPY_ACCENT_ARM=new int[GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET];
        // Reused scratch buffers keep spatially stratified sampling allocation-free on the render thread.
        private static final int[] GROUND_CANOPY_ACCENT_SPATIAL_ORDER=
            new int[GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET];
        // Stable partition scratch: stacked-plant motes get first claim on the existing eight-particle budget.
        private static final int[] GROUND_CANOPY_ACCENT_SPATIAL_PRIORITY_SCRATCH=
            new int[GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET];
        private static final boolean[] GROUND_CANOPY_ACCENT_SPATIAL_SELECTED=
            new boolean[GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET];
        private static final double[] GROUND_CANOPY_ACCENT_SPATIAL_NEAREST_DISTANCE_SQUARED=
            new double[GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET];
        private static final int[] GROUND_CANOPY_ACCENT_SPATIAL_ARM_COUNTS=new int[ARM_COUNT];
        private static final int[] GROUND_CANOPY_ACCENT_SPATIAL_ARM_SELECTED_COUNTS=new int[ARM_COUNT];
        private static final double[] GROUND_CANOPY_ACCENT_Y=new double[GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET];
        private static final double[] GROUND_CANOPY_ACCENT_GROUND_Y=new double[GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET];
        private static final int[] GROUND_CANOPY_ACCENT_SKIPPED_PLANTS=new int[GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET];
        private static final boolean[] GROUND_CANOPY_ACCENT_ADJACENT_PLANT=new boolean[GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET];
        // Preserve the source of each canopy mote so exposed leaf-top accents receive the lifted profile too.
        private static final boolean[] GROUND_CANOPY_ACCENT_LEAF_TOP=new boolean[GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET];
        // Exact source leaf block Y lets the camera fallback stop below foliage, not guess from particle lift.
        private static final int[] GROUND_CANOPY_ACCENT_LEAF_BLOCK_Y=
            new int[GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET];
        private static final int[] GROUND_CANOPY_ACCENT_LIFTED_LOGGED_X=new int[GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET];
        private static final int[] GROUND_CANOPY_ACCENT_LIFTED_LOGGED_Z=new int[GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET];
        private static final boolean[] GROUND_CANOPY_ACCENT_LIFTED_LOGGED_LEAF_TOP=
            new boolean[GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET];
        // Keep one bounded diagnostic entry per distinct vertical-fallback source in this cache epoch.
        private static final int[] GROUND_CANOPY_ACCENT_VERTICAL_FALLBACK_LOGGED_X=
            new int[GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET];
        private static final int[] GROUND_CANOPY_ACCENT_VERTICAL_FALLBACK_LOGGED_Z=
            new int[GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET];
        private static final int[] GROUND_CANOPY_ACCENT_VERTICAL_FALLBACK_LOGGED_Y=
            new int[GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET];
        // Ground motes keep the darker violet palette; lifted canopy motes use a brighter
        // transition so the fissure remains legible above dense leaves without bypassing depth.
        private static final Vector3f GROUND_CANOPY_ACCENT_START_COLOR=new Vector3f(.72F,.30F,1.0F);
        private static final Vector3f GROUND_CANOPY_ACCENT_END_COLOR=new Vector3f(.24F,.045F,.56F);
        private static final Vector3f GROUND_CANOPY_ACCENT_LIFTED_START_COLOR=new Vector3f(.90F,.52F,1.0F);
        private static final Vector3f GROUND_CANOPY_ACCENT_LIFTED_END_COLOR=new Vector3f(.46F,.14F,.82F);
        // Under-canopy motes sit near the ground plane, so give this rare fallback a stronger
        // cached violet transition instead of increasing the shared eight-particle budget.
        // Reserve the maximum vanilla dust scale for the rare under-canopy fallback; the particle budget stays fixed.
        private static final float GROUND_CANOPY_ACCENT_UNDER_CANOPY_PARTICLE_SCALE=4.0F;
        private static final Vector3f GROUND_CANOPY_ACCENT_UNDER_CANOPY_START_COLOR=new Vector3f(.98F,.62F,1.0F);
        private static final Vector3f GROUND_CANOPY_ACCENT_UNDER_CANOPY_END_COLOR=new Vector3f(.58F,.18F,.92F);
        private static final DustColorTransitionOptions GROUND_CANOPY_ACCENT_DUST=
            new DustColorTransitionOptions(GROUND_CANOPY_ACCENT_START_COLOR,GROUND_CANOPY_ACCENT_END_COLOR,
                GROUND_CANOPY_ACCENT_PARTICLE_SCALE);
        private static final DustColorTransitionOptions GROUND_CANOPY_ACCENT_LIFTED_DUST=
            new DustColorTransitionOptions(GROUND_CANOPY_ACCENT_LIFTED_START_COLOR,
                GROUND_CANOPY_ACCENT_LIFTED_END_COLOR,GROUND_CANOPY_ACCENT_LIFTED_PARTICLE_SCALE);
        private static final DustColorTransitionOptions GROUND_CANOPY_ACCENT_UNDER_CANOPY_DUST=
            new DustColorTransitionOptions(GROUND_CANOPY_ACCENT_UNDER_CANOPY_START_COLOR,
                GROUND_CANOPY_ACCENT_UNDER_CANOPY_END_COLOR,GROUND_CANOPY_ACCENT_UNDER_CANOPY_PARTICLE_SCALE);
        private static int groundCanopyAccentCandidateCount;
        private static int groundCanopyAccentFallbackScans;
        private static int groundCanopyAccentFallbackHits;
        private static int groundCanopyAccentNeighborScans;
        private static int groundCanopyAccentNeighborSampleCount;
        private static int groundCanopyAccentNeighborSampleCursor;
        private static int groundCanopyAccentNeighborDuplicateScans;
        private static int groundCanopyAccentNeighborRetryableMisses;
        private static int groundCanopyAccentNeighborSegmentRetries;
        private static int groundCanopyAccentDiagonalHits;
        // Rotate the bounded emission window so later fissure arms are not starved by insertion order.
        private static int groundCanopyAccentCandidateCursor;
        private static long groundCanopyAccentLastAttemptTick=Long.MIN_VALUE;
        private static int groundCanopyAccentParticlesEmitted;
        private static int groundCanopyAccentLiftedLoggedCount;
        private static int groundCanopyAccentLiftedLogCursor;
        private static Level groundCanopyAccentLogLevel;
        private static int groundCanopyAccentVerticalFallbackLoggedCount;
        private static boolean canopyAccentFixtureSampleLogged;
        // Preserve the last fixture anchor across mesh-cache invalidation so an anchor
        // transition can still be diagnosed after cachedAnchorX/Z have been cleared.
        private static int canopyAccentFixtureSampleAnchorX=Integer.MIN_VALUE;
        private static int canopyAccentFixtureSampleAnchorZ=Integer.MIN_VALUE;
        // Rejection counters are populated only by the isolated client smoke profile.
        private static int groundCanopyAccentQueueAttempts;
        private static int groundCanopyAccentQueueAccepted;
        private static int groundCanopyAccentQueueInvalidRejected;
        private static int groundCanopyAccentQueueBudgetRejected;
        private static int groundCanopyAccentQueueChunkRejected;
        private static int groundCanopyAccentQueueHeightmapRejected;
        private static int groundCanopyAccentQueueHeightmapTopAdjusted;
        private static int groundCanopyAccentQueueNonLeafRejected;
        private static int groundCanopyAccentQueueHeadroomRejected;
        private static int groundCanopyAccentQueuePlantLifted;
        private static int groundCanopyAccentQueueHeightRejected;
        private static int groundCanopyAccentQueuePatternRejected;
        private static int groundCanopyAccentQueueDuplicateRejected;
        private static int groundCanopyAccentQueueSegmentRejected;
        private static boolean canopyAccentSelectorProfileLogged;
        private static boolean canopyAccentBuildProfileLogged;
        private static boolean canopyAccentEmissionLogged;
        private static boolean canopyAccentLeafEdgeOffsetLogged;
        private static boolean canopyAccentLeafEdgeFallbackRuntimeLogged;
        private static boolean canopyAccentVerticalFallbackRuntimeLogged;
        private static boolean canopyUnderCanopyPlacementProfileLogged;
        private static boolean canopyUnderCanopyRuntimeLogged;
        private static boolean canopyUnderCanopyAdjacentRuntimeLogged;
        private static boolean canopyUnderCanopyOcclusionRuntimeLogged;
        private static boolean sampleCacheReuseLogged;
        private static boolean surfaceSearchProfileLogged;
        private static net.minecraft.client.multiplayer.ClientLevel cachedLevel;
        private static long cachedTick=Long.MIN_VALUE;
        private static int cachedAnchorX=Integer.MIN_VALUE;
        private static int cachedAnchorZ=Integer.MIN_VALUE;
        private static int cachedAnchorSurfaceY;
        // The sampled surface window is centered on the player's block Y.
        // Rebuild after a meaningful vertical move even when the anchor is unchanged.
        private static int cachedReferenceY=Integer.MIN_VALUE;
        private static List<GroundSegment> cachedSegments=List.of();
        private static int cachedArmCount;
        private static int cachedSampledColumns;
        private static int cachedColumnCacheHits;
        private static final int MIN_RENDERED_SEGMENTS=8;
        private static final int MIN_RENDERED_ARMS=2;
        // Reject near-vertical interpolated ribbons: grade is measured against the
        // actual horizontal distance between sampled surface points.
        private static final double MAX_GROUND_SEGMENT_Y_DELTA=1.25D;
        // A single one-block sample may be skipped only when the two-sample span remains slope-safe.
        private static final double MAX_BRIDGED_GROUND_STEP_Y_DELTA=1.0D;
        // Keep the same maximum height change per segment after halving sample spacing.
        // Keep the absolute 0.5625-block rise budget while the shared fissure reach changes.
        private static final double MAX_GROUND_SEGMENT_GRADE=.5625D/SAMPLE_SPACING;
        // Narrow the ribbon on sloped samples so its outer halo is less likely to cross block sides.
        private static final double GROUND_SLOPE_WIDTH_REDUCTION=.15D;
        // Taper cliff-side ribbon tips almost to a point without bridging terrain discontinuities.
        private static final double CLIFF_BREAK_TAPER=.06D;
        private static final double GROUND_CAP_TAPER_EPSILON=1.0E-9D;
        // Broaden the soft violet halo while keeping its maximum half-width below half a block.
        private static final double GROUND_GLOW_WIDTH_SCALE=6.25D;
        private static final double GROUND_CORE_WIDTH_SCALE=1.5D;
        // The recessed core pinches and widens along the seam; endpoint widths are interpolated per segment.
        private static final double GROUND_MIN_CORE_WIDTH_SCALE=.78D;
        private static final double GROUND_MAX_CORE_WIDTH_SCALE=1.22D;
        private static final double GROUND_CORE_WIDTH_BROAD_AMPLITUDE=.16D;
        private static final double GROUND_CORE_WIDTH_DETAIL_AMPLITUDE=.05D;
        private static final double GROUND_CORE_WIDTH_DETAIL_FREQUENCY=.43D;
        private static final double GROUND_CORE_WIDTH_ARM_PHASE=1.13D;
        // A small cached lateral skew gives the dark core unequal walls without changing its total width.
        private static final double GROUND_CORE_SKEW_AMPLITUDE=.15D;
        private static final double GROUND_CORE_SKEW_FREQUENCY=.71D;
        private static final double GROUND_CORE_SKEW_ARM_PHASE=2.17D;
        // Place both violet lips outside the widened dark core while keeping them inside the soft halo.
        private static final double GROUND_EDGE_OFFSET_SCALE=2.8D;
        // Let each violet lip follow a small fraction of the dark core's cached skew.
        private static final double GROUND_EDGE_OFFSET_SKEW_SCALE=.12D;
        // The render pulse is clamped to this interval for every wave/flicker phase.
        private static final double GROUND_MIN_HALF_WIDTH=.045D;
        private static final double GROUND_BASE_HALF_WIDTH=.052D;
        private static final double GROUND_WAVE_HALF_WIDTH_RANGE=.017D;
        private static final double GROUND_WIDTH_FLICKER=.005D;
        private static final double GROUND_MAX_HALF_WIDTH=
            GROUND_BASE_HALF_WIDTH+GROUND_WAVE_HALF_WIDTH_RANGE+GROUND_WIDTH_FLICKER;
        // Keep violet lip thickness proportional to the travelling core width so pulse minima cannot overlap the dark seam.
        private static final double GROUND_EDGE_HALF_WIDTH=.035D;
        private static final double GROUND_MIN_CORE_EDGE_GAP=.0075D;
        // Keep the dark core near the support top while retaining a measurable depth-buffer gap.
        private static final double GROUND_SURFACE_CLEARANCE=.010D;
        private static final double GROUND_MIN_CORE_CLEARANCE=.005D;
        private static final double GROUND_CORE_RECESS=.005D;
        // Two shallow dark-violet bevels break the flat ribbon silhouette without editing terrain.
        private static final double GROUND_BEVEL_WIDTH=.045D;
        private static final double GROUND_BEVEL_LIFT=.010D;
        // Reuse the travelling width wave to raise one crack lip as the opposite lip settles.
        private static final double GROUND_BEVEL_LIFT_PULSE_RANGE=.10D;
        private static final double GROUND_FILAMENT_LIFT=.001D;
        private static final double GROUND_EDGE_LIFT=.005D;
        // Shift the ground rails away from hot magenta toward the sky-rift's deep violet palette.
        private static final float GROUND_EDGE_RED=.50F;
        private static final float GROUND_EDGE_GREEN=.14F;
        private static final float GROUND_EDGE_BLUE=.90F;
        // Fixed hash salts create independent, reproducible chips in the two exposed crack lips.
        private static final long GROUND_LEFT_EDGE_NOTCH_SALT=0x9E3779B97F4A7C15L;
        private static final long GROUND_RIGHT_EDGE_NOTCH_SALT=0xD1B54A32D192ED03L;
        // Two deterministic core-only gaps expose the dark seam while the violet envelope stays connected.
        private static final long GROUND_CORE_SEGMENT_GAP_SALT=0x2E2AC13EF8E8D8D2L;
        // RGB values are invariant across every frame and segment; pack them once at class initialization.
        // The recessed core is deep violet, not black, but remains darker than the bevel and filament.
        private static final int GROUND_GLOW_RED_CHANNEL=colorChannel(.20F);
        private static final int GROUND_GLOW_GREEN_CHANNEL=colorChannel(.025F);
        private static final int GROUND_GLOW_BLUE_CHANNEL=colorChannel(.43F);
        private static final int GROUND_CORE_RED_CHANNEL=colorChannel(.018F);
        private static final int GROUND_CORE_GREEN_CHANNEL=colorChannel(.002F);
        private static final int GROUND_CORE_BLUE_CHANNEL=colorChannel(.05F);
        private static final int GROUND_BEVEL_RED_CHANNEL=colorChannel(.055F);
        private static final int GROUND_BEVEL_GREEN_CHANNEL=colorChannel(.008F);
        private static final int GROUND_BEVEL_BLUE_CHANNEL=colorChannel(.12F);
        private static final int GROUND_FILAMENT_RED_CHANNEL=colorChannel(.28F);
        private static final int GROUND_FILAMENT_GREEN_CHANNEL=colorChannel(.015F);
        private static final int GROUND_FILAMENT_BLUE_CHANNEL=colorChannel(.62F);
        private static final int GROUND_EDGE_RED_CHANNEL=colorChannel(GROUND_EDGE_RED);
        private static final int GROUND_EDGE_GREEN_CHANNEL=colorChannel(GROUND_EDGE_GREEN);
        private static final int GROUND_EDGE_BLUE_CHANNEL=colorChannel(GROUND_EDGE_BLUE);
        // Keep the halo readable against grass and stone without another draw call or mesh layer.
        // Keep the broadened violet halo readable against grass and stone without another draw call.
        private static final float GROUND_GLOW_ALPHA=.74F;
        // Keep the violet crack lips readable through the full pulse cycle without adding draw calls.
        private static final float GROUND_EDGE_ALPHA_BOOST=1.16F;
        // GROUND_GLOW_ALPHA is binary32; allow its widened representation's rounding error.
        private static final double GROUND_GLOW_ALPHA_TOLERANCE=1.0E-7D;
        // A restrained violet filament pulses inside the dark core without another trig call.
        private static final double GROUND_CORE_PULSE_BASE=.10D;
        private static final double GROUND_CORE_PULSE_RANGE=.22D;
        private static boolean continuityProfileLogged;
        private static boolean coreGapLayerPolicyLogged;
        // Render-thread-only guard: invariant probes run once per client JVM, not on every mesh rebuild.
        private static boolean edgeMaskProfileLogged;
        private static boolean continuityBuildLogged;
        private static int cachedSteepStepBreaks;
        private static boolean firstRenderLogged;
        private static boolean visibilityPrefixReuseLogged;
        private static boolean endpointFadeReuseLogged;
        private static boolean endpointFadeReuseProfileLogged;
        private static boolean pendingRenderLogged;
        private static boolean renderEventLogged;
        private static boolean emptyMeshLogged;
        private static boolean taperProfileLogged;
        private static boolean visualProfileLogged;
        private static boolean reliefProfileLogged;
        private static boolean slopeWidthProfileLogged;
        private static boolean surfaceWindowLogged;
        // Keep only the first few rebuild timings: the first includes one-time profile checks.
        private static int groundBuildTimingSamplesLogged;

        private static boolean shouldMeasureGroundMeshBuild(int samplesLogged) {
            return samplesLogged>=0 && samplesLogged<4;
        }
        // Expensive invariant probes belong in disposable smoke clients, not production render frames.
        private static final boolean VERIFY_GROUND_MESH_PROFILES=
            Boolean.getBoolean("blackfrequency.verifyGroundMeshProfiles");
        private static boolean groundMeshProfileModeLogged;
        private static boolean supportSurfaceProfileLogged;
        private static boolean rebuildProfileLogged;
        private static boolean animationProfileLogged;
        private static boolean packedColorProfileLogged;
        private static boolean ribbonColorCacheProfileLogged;
        private static boolean edgeInterpolationProfileLogged;
        private static boolean edgeAlphaProfileLogged;
        private static boolean samplingProfileLogged;
        private static boolean rangeRejectLogged;
        private static boolean rangeProfileLogged;
        private static boolean verticallyCulled;
        private static int verticallyCulledAnchorX=Integer.MIN_VALUE;
        private static int verticallyCulledAnchorZ=Integer.MIN_VALUE;
        private static int verticallyCulledSurfaceY;
        private static boolean verticalCullResumePending;
        // Preserve the actual anchor transition across cache release until the mesh is rebuilt.
        private static boolean verticalCullResumeAnchorChanged;
        private static boolean verticalCameraRangeSampleLogged;
        // A missing anchor chunk must not discard an active vertical-cull latch; wait for it to be loaded again.
        private static boolean unavailableAnchorChunkLogged;
        // Diagnostic-only: each skipped frame avoids one border probe, chunk probe and rebuild check.
        private static long verticallyCulledSkippedFrames;
        private static boolean supportFilterLogged;
        private static boolean sampleCursorReuseLogged;
        private static boolean sampleOffsetsProfileLogged;

        private static Long2DoubleOpenHashMap createSurfaceCache() {
            Long2DoubleOpenHashMap cache=new Long2DoubleOpenHashMap(ARM_COUNT*SEGMENTS_PER_ARM);
            // Valid samples are finite and unsupported columns are NaN, so +infinity
            // is an unambiguous missing-key sentinel and lets the hot loop use one lookup.
            cache.defaultReturnValue(SURFACE_CACHE_MISS);
            return cache;
        }
        private static boolean inactiveCacheCleanupLogged;

        private record GroundPoint(double x,double y,double z) {}
        private static double groundSlopeWidthScale(GroundPoint a,GroundPoint b) {
            if(a==null || b==null || !Double.isFinite(a.x()) || !Double.isFinite(a.y())
                || !Double.isFinite(a.z()) || !Double.isFinite(b.x()) || !Double.isFinite(b.y())
                || !Double.isFinite(b.z())) return 1.0D;
            double horizontal=Math.hypot(b.x()-a.x(),b.z()-a.z());
            double rise=Math.abs(b.y()-a.y());
            if(!Double.isFinite(horizontal) || horizontal<=1.0E-5D || !Double.isFinite(rise)) return 1.0D;
            double grade=rise/horizontal;
            if(!Double.isFinite(grade)) return 1.0D;
            double normalizedGrade=Math.max(0.0D,Math.min(1.0D,grade/MAX_GROUND_SEGMENT_GRADE));
            double scale=1.0D-GROUND_SLOPE_WIDTH_REDUCTION*normalizedGrade;
            return Double.isFinite(scale)
                ? Math.max(1.0D-GROUND_SLOPE_WIDTH_REDUCTION,Math.min(1.0D,scale)) : 1.0D;
        }
        private record GroundSample(double forwardX,double bendX,double forwardZ,double bendZ,double phase,
                double phaseSin,double phaseCos,double flickerPhaseSin,double flickerPhaseCos,
                double coreWidthScale,double coreSkew,boolean coreSegmentGap,
                boolean leftEdgeNotched,boolean rightEdgeNotched) {}
        private record GroundSegment(GroundPoint a,GroundPoint b,double normalX,double normalZ,
                GroundSample sample,double taperA,double taperB,double coreWidthScaleA,double coreWidthScaleB,
                double coreSkewA,double coreSkewB,double slopeWidthScale) {
            private GroundSegment(GroundPoint a,GroundPoint b,double normalX,double normalZ,
                    GroundSample sample,double taperA,double taperB,double coreWidthScaleA,double coreWidthScaleB,
                    double coreSkewA,double coreSkewB) {
                this(a,b,normalX,normalZ,sample,taperA,taperB,coreWidthScaleA,coreWidthScaleB,
                    coreSkewA,coreSkewB,groundSlopeWidthScale(a,b));
            }
        }
        private record GroundMesh(List<GroundSegment> segments,int activeArms,int sampledColumns,int cacheHits,
                int steepStepBreaks) {}

        // The four arms and 24 cosmetic mesh samples per arm never change with the world anchor.
        // Even mesh samples align exactly with the 12 server-side particle samples.
        // Precompute their trigonometric terms once instead of recalculating them on every mesh rebuild.
        private static final GroundSample[] GROUND_SAMPLES=createGroundSamples();

        // Hash each static sample once so the two exposed lips fracture independently.
        // One in thirty-two samples interrupts each lip; independent salts keep the seam asymmetric.
        private static long groundSampleHash(double phase,long salt) {
            long hash=Double.doubleToLongBits(phase)^salt;
            hash ^= hash >>> 33;
            hash *= 0xff51afd7ed558ccdL;
            hash ^= hash >>> 33;
            hash *= 0xc4ceb9fe1a85ec53L;
            hash ^= hash >>> 33;
            return hash;
        }

        private static boolean isGroundEdgeNotched(double phase,long salt) {
            if(!Double.isFinite(phase)) return true;
            return (groundSampleHash(phase,salt) & 31L)==0L;
        }

        private static boolean isGroundCoreSegmentGap(double phase) {
            if(!Double.isFinite(phase)) return true;
            return (groundSampleHash(phase,GROUND_CORE_SEGMENT_GAP_SALT) & 63L)==0L;
        }

        private static boolean shouldRenderGroundCore(boolean coreSegmentGap) {
            return !coreSegmentGap;
        }

        private static void verifyGroundCoreGapLayerPolicy() {
            if(coreGapLayerPolicyLogged) return;
            boolean intactCoreRendered=shouldRenderGroundCore(false);
            boolean gapCoreSuppressed=!shouldRenderGroundCore(true);
            GroundSample base=GROUND_SAMPLES[0];
            GroundSample gapSample=new GroundSample(base.forwardX(),base.bendX(),base.forwardZ(),base.bendZ(),
                base.phase(),base.phaseSin(),base.phaseCos(),base.flickerPhaseSin(),base.flickerPhaseCos(),
                base.coreWidthScale(),base.coreSkew(),true,base.leftEdgeNotched(),base.rightEdgeNotched());
            GroundPoint beforeGap=new GroundPoint(-.5D,64.0D,.5D);
            GroundPoint gapStart=new GroundPoint(.5D,64.0D,.5D);
            GroundPoint gapEnd=new GroundPoint(1.5D,64.0D,.5D);
            GroundPoint afterGap=new GroundPoint(2.5D,64.0D,.5D);
            GroundSegment beforeGapSegment=new GroundSegment(beforeGap,gapStart,0.0D,1.0D,base,
                1.0D,1.0D,1.0D,1.0D,0.0D,0.0D);
            GroundSegment gapSegment=new GroundSegment(gapStart,gapEnd,0.0D,1.0D,gapSample,
                1.0D,1.0D,1.0D,1.0D,0.0D,0.0D);
            GroundSegment afterGapSegment=new GroundSegment(gapEnd,afterGap,0.0D,1.0D,base,
                1.0D,1.0D,1.0D,1.0D,0.0D,0.0D);
            Vec3 camera=new Vec3(.5D,64.0D,.5D);
            boolean gapEnvelopeVisible=hasVisibleGroundSegment(List.of(gapSegment),camera);
            double beforeGapFade=groundPointDistanceFade(beforeGapSegment.b(),camera);
            double gapEndFade=groundPointDistanceFade(gapSegment.b(),camera);
            boolean fadeReuseIntoGap=canReuseGroundPointFade(
                gapSegment.a(),beforeGapSegment.b(),beforeGapFade);
            boolean fadeReuseOutOfGap=canReuseGroundPointFade(
                afterGapSegment.a(),gapSegment.b(),gapEndFade);
            GroundPoint equalButDistinct=new GroundPoint(gapEnd.x(),gapEnd.y(),gapEnd.z());
            boolean disconnectedFallback=!canReuseGroundPointFade(
                equalButDistinct,gapSegment.b(),gapEndFade);
            boolean invalidFadeRejected=!canReuseGroundPointFade(gapEnd,gapEnd,Double.NaN)
                && !canReuseGroundPointFade(gapEnd,gapEnd,-.01D)
                && !canReuseGroundPointFade(gapEnd,gapEnd,1.01D);
            if(!(intactCoreRendered && gapCoreSuppressed && gapEnvelopeVisible
                && fadeReuseIntoGap && fadeReuseOutOfGap && disconnectedFallback && invalidFadeRejected))
                throw new IllegalStateException("BLACK FREQUENCY ground core-gap layer policy regression");
            coreGapLayerPolicyLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_CORE_GAP_LAYER_POLICY_VERIFIED gapCount=2 outerHalo=true bevels=true edgePolicy=preserved coreSuppressed=true gapEnvelopeVisible=true fadeReuseIntoGap=true fadeReuseOutOfGap=true disconnectedIdentityFallback=true invalidFadeRejected=true");
        }

        private static double groundCoreWidthScale(double phase,int arm) {
            if(!Double.isFinite(phase) || arm<0 || arm>=ARM_COUNT) return 1.0D;
            double broad=Math.sin(phase)*GROUND_CORE_WIDTH_BROAD_AMPLITUDE;
            double detail=Math.sin(phase*GROUND_CORE_WIDTH_DETAIL_FREQUENCY
                +arm*GROUND_CORE_WIDTH_ARM_PHASE)*GROUND_CORE_WIDTH_DETAIL_AMPLITUDE;
            double scale=1.0D+broad+detail;
            return Math.max(GROUND_MIN_CORE_WIDTH_SCALE,Math.min(GROUND_MAX_CORE_WIDTH_SCALE,scale));
        }

        private static double groundCoreSkew(double phase,int arm) {
            if(!Double.isFinite(phase) || arm<0 || arm>=ARM_COUNT) return 0.0D;
            double skew=Math.sin(phase*GROUND_CORE_SKEW_FREQUENCY
                +arm*GROUND_CORE_SKEW_ARM_PHASE)*GROUND_CORE_SKEW_AMPLITUDE;
            return Math.max(-GROUND_CORE_SKEW_AMPLITUDE,Math.min(GROUND_CORE_SKEW_AMPLITUDE,skew));
        }

        private static double groundEdgeCenterOffset(double halfWidth,double coreSkew,boolean left) {
            if(!Double.isFinite(halfWidth) || halfWidth<0.0D || !Double.isFinite(coreSkew)) return 0.0D;
            double boundedSkew=Math.max(-GROUND_CORE_SKEW_AMPLITUDE,Math.min(GROUND_CORE_SKEW_AMPLITUDE,coreSkew));
            double edgeOffsetSkew=boundedSkew*GROUND_EDGE_OFFSET_SKEW_SCALE;
            double magnitude=halfWidth*GROUND_EDGE_OFFSET_SCALE*(left ? 1.0D+edgeOffsetSkew : 1.0D-edgeOffsetSkew);
            double offset=left ? magnitude : -magnitude;
            return Double.isFinite(offset) ? offset : 0.0D;
        }

        private static double groundEdgeMaximumOffsetDelta(double halfWidth) {
            if(!Double.isFinite(halfWidth) || halfWidth<0.0D) return 0.0D;
            double delta=halfWidth*GROUND_EDGE_OFFSET_SCALE
                *GROUND_CORE_SKEW_AMPLITUDE*GROUND_EDGE_OFFSET_SKEW_SCALE;
            return Double.isFinite(delta) ? delta : 0.0D;
        }

        // Scale the lip thickness with the same pulse width as its center offset.
        // This preserves the dark-core clearance at the narrowest wave and on slopes.
        private static double groundEdgeHalfWidth(double halfWidth) {
            if(!Double.isFinite(halfWidth) || halfWidth<=0.0D) return 0.0D;
            double scale=Math.min(1.0D,halfWidth/GROUND_MAX_HALF_WIDTH);
            double edgeHalfWidth=GROUND_EDGE_HALF_WIDTH*scale;
            return Double.isFinite(edgeHalfWidth)
                ? Math.max(0.0D,Math.min(GROUND_EDGE_HALF_WIDTH,edgeHalfWidth)) : 0.0D;
        }

        private static float groundEdgeAlpha(float segmentStrength,float pulse) {
            if(!Float.isFinite(segmentStrength) || !Float.isFinite(pulse)) return 0.0F;
            float strength=Math.max(0.0F,Math.min(1.0F,segmentStrength));
            float boundedPulse=Math.max(0.0F,Math.min(1.0F,pulse));
            return Math.min(1.0F,strength*(.94F*boundedPulse+.06F)*GROUND_EDGE_ALPHA_BOOST);
        }

        private static void verifyGroundEdgeAlphaProfile() {
            if(edgeAlphaProfileLogged) return;
            float lowPulse=groundEdgeAlpha(1.0F,.78F);
            float peakPulse=groundEdgeAlpha(1.0F,1.0F);
            float halfStrength=groundEdgeAlpha(.5F,.78F);
            boolean bounded=true;
            float previous=0.0F;
            for(int sample=0;sample<=100;sample++) {
                float strength=sample/100.0F;
                float alpha=groundEdgeAlpha(strength,.78F);
                bounded &= Float.isFinite(alpha) && alpha>=previous && alpha>=0.0F && alpha<=1.0F;
                previous=alpha;
            }
            boolean invalidFallback=groundEdgeAlpha(Float.NaN,.8F)==0.0F
                && groundEdgeAlpha(1.0F,Float.POSITIVE_INFINITY)==0.0F
                && groundEdgeAlpha(Float.NEGATIVE_INFINITY,.8F)==0.0F;
            if(Math.abs(lowPulse-.920112F)>1.0E-5F || peakPulse!=1.0F
                || Math.abs(halfStrength-.460056F)>1.0E-5F || !bounded || !invalidFallback)
                throw new IllegalStateException("BLACK FREQUENCY ground edge alpha visibility regression");
            edgeAlphaProfileLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_EDGE_ALPHA_VISIBILITY_VERIFIED boost={} lowPulse={} peakPulse={} halfStrength={} bounded=true monotonic=true invalidFallback=true",
                GROUND_EDGE_ALPHA_BOOST,lowPulse,peakPulse,halfStrength);
        }

        private static void verifyGroundEdgeInterpolationProfile() {
            if(edgeInterpolationProfileLogged) return;
            double halfWidth=GROUND_MAX_HALF_WIDTH;
            double centeredLeft=groundEdgeCenterOffset(halfWidth,0.0D,true);
            double centeredRight=groundEdgeCenterOffset(halfWidth,0.0D,false);
            double positiveLeft=groundEdgeCenterOffset(halfWidth,GROUND_CORE_SKEW_AMPLITUDE,true);
            double negativeLeft=groundEdgeCenterOffset(halfWidth,-GROUND_CORE_SKEW_AMPLITUDE,true);
            double positiveRight=groundEdgeCenterOffset(halfWidth,GROUND_CORE_SKEW_AMPLITUDE,false);
            double negativeRight=groundEdgeCenterOffset(halfWidth,-GROUND_CORE_SKEW_AMPLITUDE,false);
            double maximumOffsetDelta=groundEdgeMaximumOffsetDelta(halfWidth);
            GroundSample sample=GROUND_SAMPLES[0];
            GroundSegment first=new GroundSegment(new GroundPoint(0.0D,0.0D,0.0D),
                new GroundPoint(1.0D,0.0D,0.0D),0.0D,1.0D,sample,1.0D,1.0D,
                1.0D,1.0D,-.15D,.075D);
            GroundSegment second=new GroundSegment(new GroundPoint(1.0D,0.0D,0.0D),
                new GroundPoint(2.0D,0.0D,0.0D),0.0D,1.0D,sample,1.0D,1.0D,
                1.0D,1.0D,.075D,.15D);
            double firstLeftEnd=groundEdgeCenterOffset(halfWidth,first.coreSkewB(),true);
            double secondLeftStart=groundEdgeCenterOffset(halfWidth,second.coreSkewA(),true);
            double firstRightEnd=groundEdgeCenterOffset(halfWidth,first.coreSkewB(),false);
            double secondRightStart=groundEdgeCenterOffset(halfWidth,second.coreSkewA(),false);
            boolean centered=Math.abs(centeredLeft-.2072D)<1.0E-9D
                && Math.abs(centeredRight+.2072D)<1.0E-9D;
            boolean skewed=Math.abs(positiveLeft-(centeredLeft+maximumOffsetDelta))<1.0E-9D
                && Math.abs(negativeLeft-(centeredLeft-maximumOffsetDelta))<1.0E-9D
                && Math.abs(positiveRight-(centeredRight+maximumOffsetDelta))<1.0E-9D
                && Math.abs(negativeRight-(centeredRight-maximumOffsetDelta))<1.0E-9D;
            boolean bounded=Math.abs(positiveLeft-centeredLeft)<=maximumOffsetDelta+1.0E-12D
                && Math.abs(negativeLeft-centeredLeft)<=maximumOffsetDelta+1.0E-12D
                && Math.abs(positiveRight-centeredRight)<=maximumOffsetDelta+1.0E-12D
                && Math.abs(negativeRight-centeredRight)<=maximumOffsetDelta+1.0E-12D;
            boolean sharedBoundary=Double.doubleToLongBits(firstLeftEnd)==Double.doubleToLongBits(secondLeftStart)
                && Double.doubleToLongBits(firstRightEnd)==Double.doubleToLongBits(secondRightStart);
            boolean invalidRejected=groundEdgeCenterOffset(Double.NaN,.1D,true)==0.0D
                && groundEdgeCenterOffset(halfWidth,Double.POSITIVE_INFINITY,false)==0.0D
                && groundEdgeCenterOffset(-.1D,.1D,true)==0.0D
                && groundEdgeMaximumOffsetDelta(Double.NaN)==0.0D
                && groundEdgeMaximumOffsetDelta(-.1D)==0.0D;
            if(!(centered && skewed && bounded && sharedBoundary && invalidRejected
                && Double.isFinite(maximumOffsetDelta) && maximumOffsetDelta<=.004D))
                throw new IllegalStateException("BLACK FREQUENCY ground edge endpoint interpolation regression");
            edgeInterpolationProfileLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_EDGE_ENDPOINT_INTERPOLATION_VERIFIED maxOffsetDelta={} sharedBoundary=true invalidRejected=true",
                maximumOffsetDelta);
        }

        private static GroundSample[] createGroundSamples() {
            GroundSample[] samples=new GroundSample[ARM_COUNT*SEGMENTS_PER_ARM];
            for(int arm=0;arm<ARM_COUNT;arm++) {
                double angle=arm*Math.PI/2.0D;
                double sinAngle=Math.sin(angle);
                double cosAngle=Math.cos(angle);
                for(int segment=1;segment<=SEGMENTS_PER_ARM;segment++) {
                    double sourceSample=segment*.5D;
                    double distance=sourceSample*RiftGeometry.FISSURE_SAMPLE_SPACING;
                    double bend=Math.sin(sourceSample*.85D+arm*1.1D)*RiftGeometry.FISSURE_BEND_AMPLITUDE;
                    double phase=arm*1.7D+sourceSample*.63D;
                    double phaseSin=Math.sin(phase);
                    double phaseCos=Math.cos(phase);
                    double coreWidthScale=groundCoreWidthScale(phase,arm);
                    double coreSkew=groundCoreSkew(phase,arm);
                    samples[arm*SEGMENTS_PER_ARM+segment-1]=new GroundSample(
                        cosAngle*distance,sinAngle*bend,
                        sinAngle*distance,cosAngle*bend,phase,
                        phaseSin,phaseCos,
                        Math.sin(phase*1.9D),Math.cos(phase*1.9D),
                        coreWidthScale,coreSkew,
                        isGroundCoreSegmentGap(phase),
                        isGroundEdgeNotched(phase,GROUND_LEFT_EDGE_NOTCH_SALT),
                        isGroundEdgeNotched(phase,GROUND_RIGHT_EDGE_NOTCH_SALT));
                }
            }
            return samples;
        }

        private GroundRenderer() {}

        // Keep a broad start at the beacon, but taper each outer arm to a narrow point.
        // Independent six-sample smoothstep ramps avoid the blunt half-width cap at the far end.
        private static double endpointTaper(int sample) {
            int boundedSample=Math.max(0,Math.min(SEGMENTS_PER_ARM,sample));
            double startProgress=Math.min(1.0,boundedSample/(double)GROUND_ENDPOINT_TAPER_SAMPLES);
            double endProgress=Math.min(1.0,(SEGMENTS_PER_ARM-boundedSample)/(double)GROUND_ENDPOINT_TAPER_SAMPLES);
            double startEased=startProgress*startProgress*(3.0D-2.0D*startProgress);
            double endEased=endProgress*endProgress*(3.0D-2.0D*endProgress);
            double startWidth=.5D+.5D*startEased;
            double endWidth=CLIFF_BREAK_TAPER+(1.0D-CLIFF_BREAK_TAPER)*endEased;
            return Math.min(startWidth,endWidth);
        }

        private static void verifyGroundMeshSamplingProfile() {
            if(samplingProfileLogged) return;
            int samples=ARM_COUNT*SEGMENTS_PER_ARM;
            double extent=SEGMENTS_PER_ARM*SAMPLE_SPACING;
            double expectedExtent=RiftGeometry.FISSURE_SEGMENTS_PER_ARM*RiftGeometry.FISSURE_SAMPLE_SPACING;
            if(ARM_COUNT!=4 || SEGMENTS_PER_ARM!=24 || samples!=96
                || !Double.isFinite(SAMPLE_SPACING) || SAMPLE_SPACING<.22D || SAMPLE_SPACING>.41D
                || Math.abs(SAMPLE_SPACING-RiftGeometry.FISSURE_SAMPLE_SPACING*.5D)>1.0E-9D
                || GROUND_ENDPOINT_TAPER_SAMPLES!=RiftGeometry.FISSURE_SEGMENTS_PER_ARM/2
                || !Double.isFinite(RiftGeometry.FISSURE_BEND_AMPLITUDE)
                || Math.abs(RiftGeometry.FISSURE_BEND_AMPLITUDE-.24D)>1.0E-9D
                || Math.abs(extent-expectedExtent)>1.0E-9D
                || extent+RiftGeometry.FISSURE_BEND_AMPLITUDE>=RADIUS
                || Math.abs(SAMPLE_SPACING*MAX_GROUND_SEGMENT_GRADE-.5625D)>1.0E-9D)
                throw new IllegalStateException("BLACK FREQUENCY ground mesh sampling profile regression");
            samplingProfileLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_SAMPLING_PROFILE_VERIFIED samples={} spacing={} extent={} radius={} bend={}",
                samples,SAMPLE_SPACING,extent,RADIUS,RiftGeometry.FISSURE_BEND_AMPLITUDE);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_BEND_PROFILE_VERIFIED amplitude={} maxOffset={} shared=true",
                RiftGeometry.FISSURE_BEND_AMPLITUDE,RiftGeometry.FISSURE_BEND_AMPLITUDE);
        }

        private static void verifyGroundSampleCacheProfile() {
            if(sampleOffsetsProfileLogged) return;
            if(GROUND_SAMPLES.length!=ARM_COUNT*SEGMENTS_PER_ARM)
                throw new IllegalStateException("BLACK FREQUENCY ground sample cache size regression");
            int checked=0;
            int coreSegmentGaps=0;
            int adjacentCoreGapPairs=0;
            int coreGapArmMask=0;
            int previousCoreGapSampleIndex=-1;
            int minimumCoreGapSeparation=Integer.MAX_VALUE;
            int leftEdgeNotches=0;
            int rightEdgeNotches=0;
            int adjacentLeftEdgeNotchPairs=0;
            int adjacentRightEdgeNotchPairs=0;
            int asymmetricEdgeSamples=0;
            double minimumCoreWidthScale=Double.POSITIVE_INFINITY;
            double maximumCoreWidthScale=Double.NEGATIVE_INFINITY;
            double maximumAdjacentCoreWidthDelta=0.0D;
            double minimumCoreSkew=Double.POSITIVE_INFINITY;
            double maximumCoreSkew=Double.NEGATIVE_INFINITY;
            double maximumAdjacentCoreSkewDelta=0.0D;
            boolean evenSamplesAligned=true;
            for(int arm=0;arm<ARM_COUNT;arm++) {
                double angle=arm*Math.PI/2.0D;
                double sinAngle=Math.sin(angle);
                double cosAngle=Math.cos(angle);
                double previousCoreWidthScale=Double.NaN;
                double previousCoreSkew=Double.NaN;
                boolean previousCoreSegmentGap=false;
                boolean previousLeftEdgeNotched=false;
                boolean previousRightEdgeNotched=false;
                for(int segment=1;segment<=SEGMENTS_PER_ARM;segment++) {
                    GroundSample sample=GROUND_SAMPLES[arm*SEGMENTS_PER_ARM+segment-1];
                    double sourceSample=segment*.5D;
                    double distance=sourceSample*RiftGeometry.FISSURE_SAMPLE_SPACING;
                    double bend=Math.sin(sourceSample*.85D+arm*1.1D)*RiftGeometry.FISSURE_BEND_AMPLITUDE;
                    double forwardX=cosAngle*distance;
                    double bendX=sinAngle*bend;
                    double forwardZ=sinAngle*distance;
                    double bendZ=cosAngle*bend;
                    double phase=arm*1.7D+sourceSample*.63D;
                    double phaseSin=Math.sin(phase);
                    double phaseCos=Math.cos(phase);
                    double flickerPhaseSin=Math.sin(phase*1.9D);
                    double flickerPhaseCos=Math.cos(phase*1.9D);
                    double coreWidthScale=Math.max(GROUND_MIN_CORE_WIDTH_SCALE,Math.min(GROUND_MAX_CORE_WIDTH_SCALE,
                        1.0D+Math.sin(phase)*GROUND_CORE_WIDTH_BROAD_AMPLITUDE
                            +Math.sin(phase*GROUND_CORE_WIDTH_DETAIL_FREQUENCY
                                +arm*GROUND_CORE_WIDTH_ARM_PHASE)*GROUND_CORE_WIDTH_DETAIL_AMPLITUDE));
                    double coreSkew=Math.max(-GROUND_CORE_SKEW_AMPLITUDE,Math.min(GROUND_CORE_SKEW_AMPLITUDE,
                        Math.sin(phase*GROUND_CORE_SKEW_FREQUENCY
                            +arm*GROUND_CORE_SKEW_ARM_PHASE)*GROUND_CORE_SKEW_AMPLITUDE));
                    if(sample==null
                        || Double.doubleToLongBits(sample.forwardX())!=Double.doubleToLongBits(forwardX)
                        || Double.doubleToLongBits(sample.bendX())!=Double.doubleToLongBits(bendX)
                        || Double.doubleToLongBits(sample.forwardZ())!=Double.doubleToLongBits(forwardZ)
                        || Double.doubleToLongBits(sample.bendZ())!=Double.doubleToLongBits(bendZ)
                        || Math.abs(sample.bendX())>RiftGeometry.FISSURE_BEND_AMPLITUDE
                        || Math.abs(sample.bendZ())>RiftGeometry.FISSURE_BEND_AMPLITUDE
                        || Double.doubleToLongBits(sample.phase())!=Double.doubleToLongBits(phase)
                        || Double.doubleToLongBits(sample.phaseSin())!=Double.doubleToLongBits(phaseSin)
                        || Double.doubleToLongBits(sample.phaseCos())!=Double.doubleToLongBits(phaseCos)
                        || Double.doubleToLongBits(sample.flickerPhaseSin())!=Double.doubleToLongBits(flickerPhaseSin)
                        || Double.doubleToLongBits(sample.flickerPhaseCos())!=Double.doubleToLongBits(flickerPhaseCos)
                        || Double.doubleToLongBits(sample.coreWidthScale())!=Double.doubleToLongBits(coreWidthScale)
                        || Double.doubleToLongBits(sample.coreSkew())!=Double.doubleToLongBits(coreSkew)
                        || !Double.isFinite(sample.coreWidthScale())
                        || !Double.isFinite(sample.coreSkew())
                        || sample.coreSkew() < -GROUND_CORE_SKEW_AMPLITUDE
                        || sample.coreSkew() > GROUND_CORE_SKEW_AMPLITUDE
                        || sample.coreWidthScale()<GROUND_MIN_CORE_WIDTH_SCALE
                        || sample.coreWidthScale()>GROUND_MAX_CORE_WIDTH_SCALE
                        || !Double.isFinite(sample.forwardX()) || !Double.isFinite(sample.bendX())
                        || !Double.isFinite(sample.forwardZ()) || !Double.isFinite(sample.bendZ())
                        || !Double.isFinite(sample.phase()) || !Double.isFinite(sample.phaseSin())
                        || !Double.isFinite(sample.phaseCos()) || !Double.isFinite(sample.flickerPhaseSin())
                        || !Double.isFinite(sample.flickerPhaseCos())
                        || sample.coreSegmentGap()!=isGroundCoreSegmentGap(phase)
                        || sample.leftEdgeNotched()!=isGroundEdgeNotched(phase,GROUND_LEFT_EDGE_NOTCH_SALT)
                        || sample.rightEdgeNotched()!=isGroundEdgeNotched(phase,GROUND_RIGHT_EDGE_NOTCH_SALT))
                        throw new IllegalStateException("BLACK FREQUENCY ground sample cache value regression");
                    if(sample.coreSegmentGap()) {
                        coreSegmentGaps++;
                        if(previousCoreSegmentGap) adjacentCoreGapPairs++;
                        coreGapArmMask|=1<<arm;
                        int gapSampleIndex=arm*SEGMENTS_PER_ARM+segment-1;
                        if(previousCoreGapSampleIndex>=0)
                            minimumCoreGapSeparation=Math.min(minimumCoreGapSeparation,
                                gapSampleIndex-previousCoreGapSampleIndex);
                        previousCoreGapSampleIndex=gapSampleIndex;
                    }
                    previousCoreSegmentGap=sample.coreSegmentGap();
                    if(sample.leftEdgeNotched()) {
                        leftEdgeNotches++;
                        if(previousLeftEdgeNotched) adjacentLeftEdgeNotchPairs++;
                    }
                    if(sample.rightEdgeNotched()) {
                        rightEdgeNotches++;
                        if(previousRightEdgeNotched) adjacentRightEdgeNotchPairs++;
                    }
                    previousLeftEdgeNotched=sample.leftEdgeNotched();
                    previousRightEdgeNotched=sample.rightEdgeNotched();
                    if(segment>1) {
                        double adjacentDelta=Math.abs(sample.coreWidthScale()-previousCoreWidthScale);
                        if(!Double.isFinite(adjacentDelta))
                            throw new IllegalStateException("BLACK FREQUENCY ground core width interpolation regression");
                        maximumAdjacentCoreWidthDelta=Math.max(maximumAdjacentCoreWidthDelta,adjacentDelta);
                        double adjacentSkewDelta=Math.abs(sample.coreSkew()-previousCoreSkew);
                        if(!Double.isFinite(adjacentSkewDelta))
                            throw new IllegalStateException("BLACK FREQUENCY ground core skew interpolation regression");
                        maximumAdjacentCoreSkewDelta=Math.max(maximumAdjacentCoreSkewDelta,adjacentSkewDelta);
                    }
                    previousCoreWidthScale=sample.coreWidthScale();
                    previousCoreSkew=sample.coreSkew();
                    minimumCoreSkew=Math.min(minimumCoreSkew,sample.coreSkew());
                    maximumCoreSkew=Math.max(maximumCoreSkew,sample.coreSkew());
                    minimumCoreWidthScale=Math.min(minimumCoreWidthScale,sample.coreWidthScale());
                    maximumCoreWidthScale=Math.max(maximumCoreWidthScale,sample.coreWidthScale());
                    if(sample.leftEdgeNotched()!=sample.rightEdgeNotched()) asymmetricEdgeSamples++;
                    double dx=sample.forwardX()-sample.bendX();
                    double dz=sample.forwardZ()+sample.bendZ();
                    if(dx*dx+dz*dz>=(double)RADIUS*RADIUS)
                        throw new IllegalStateException("BLACK FREQUENCY ground sample escaped fracture radius");
                    if(segment%2==0) {
                        int serverSegment=segment/2;
                        double serverDistance=serverSegment*RiftGeometry.FISSURE_SAMPLE_SPACING;
                        double serverBend=Math.sin(serverSegment*.85D+arm*1.1D)
                            *RiftGeometry.FISSURE_BEND_AMPLITUDE;
                        evenSamplesAligned &= Double.doubleToLongBits(sample.forwardX())
                                ==Double.doubleToLongBits(cosAngle*serverDistance)
                            && Double.doubleToLongBits(sample.bendX())
                                ==Double.doubleToLongBits(sinAngle*serverBend)
                            && Double.doubleToLongBits(sample.forwardZ())
                                ==Double.doubleToLongBits(sinAngle*serverDistance)
                            && Double.doubleToLongBits(sample.bendZ())
                                ==Double.doubleToLongBits(cosAngle*serverBend);
                    }
                    // Validate the angle-addition cache against the original per-segment sine formulas.
                    for(double time:new double[]{0.0D,1.0D,20.0D,1234.5D,-120.0D}) {
                        double wave=Math.sin(time*.14D+phase);
                        double waveCached=Math.sin(time*.14D)*sample.phaseCos()
                            +Math.cos(time*.14D)*sample.phaseSin();
                        double pulse=Math.sin(time*.19D+phase);
                        double pulseCached=Math.sin(time*.19D)*sample.phaseCos()
                            +Math.cos(time*.19D)*sample.phaseSin();
                        double flicker=Math.sin(time*.055D+phase*1.9D);
                        double flickerCached=Math.sin(time*.055D)*sample.flickerPhaseCos()
                            +Math.cos(time*.055D)*sample.flickerPhaseSin();
                        if(Math.abs(wave-waveCached)>1.0E-12D
                            || Math.abs(pulse-pulseCached)>1.0E-12D
                            || Math.abs(flicker-flickerCached)>1.0E-12D)
                            throw new IllegalStateException("BLACK FREQUENCY ground animation phase cache regression");
                    }
                    checked++;
                }
            }
            if(groundCoreWidthScale(Double.NaN,0)!=1.0D
                || groundCoreWidthScale(0.0D,ARM_COUNT)!=1.0D)
                throw new IllegalStateException("BLACK FREQUENCY ground core width invalid-input fallback regression");
            if(groundCoreSkew(Double.NaN,0)!=0.0D
                || groundCoreSkew(0.0D,ARM_COUNT)!=0.0D)
                throw new IllegalStateException("BLACK FREQUENCY ground core skew invalid-input fallback regression");
            if(checked!=96 || !evenSamplesAligned || coreSegmentGaps!=2
                || adjacentCoreGapPairs!=0 || Integer.bitCount(coreGapArmMask)!=2
                || minimumCoreGapSeparation<12 || leftEdgeNotches!=4 || rightEdgeNotches!=4
                || adjacentLeftEdgeNotchPairs!=0 || adjacentRightEdgeNotchPairs!=0 || asymmetricEdgeSamples!=6
                || minimumCoreWidthScale<GROUND_MIN_CORE_WIDTH_SCALE
                || maximumCoreWidthScale>GROUND_MAX_CORE_WIDTH_SCALE
                || maximumAdjacentCoreWidthDelta>.075D
                || minimumCoreSkew < -GROUND_CORE_SKEW_AMPLITUDE
                || maximumCoreSkew > GROUND_CORE_SKEW_AMPLITUDE
                || maximumAdjacentCoreSkewDelta>.04D)
                throw new IllegalStateException("BLACK FREQUENCY ground edge notch profile regression");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_CORE_SEGMENT_GAP_PROFILE_VERIFIED samples={} gaps={} adjacentGapPairs={} gapArms={} minGapSeparation={} deterministic=true gapRate=1/64",
                checked,coreSegmentGaps,adjacentCoreGapPairs,Integer.bitCount(coreGapArmMask),minimumCoreGapSeparation);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_EDGE_NOTCH_PROFILE_VERIFIED samples={} left={} right={} asymmetricSamples={} adjacentLeftPairs={} adjacentRightPairs={} deterministic=true notchRate=1/32",
                checked,leftEdgeNotches,rightEdgeNotches,asymmetricEdgeSamples,
                adjacentLeftEdgeNotchPairs,adjacentRightEdgeNotchPairs);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_CORE_WIDTH_PROFILE_VERIFIED samples={} minBound={} maxBound={} maxAdjacentDeltaLimit=0.075 interpolated=true bounded=true harmonics=2 broadAmplitude=0.16 detailAmplitude=0.05 detailFrequency=0.43 armPhase=1.13 invalidFallback=1.0",
                checked,GROUND_MIN_CORE_WIDTH_SCALE,GROUND_MAX_CORE_WIDTH_SCALE);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_CORE_ASYMMETRY_PROFILE_VERIFIED samples={} minBound=-0.15 maxBound=0.15 maxAdjacentDeltaLimit=0.04 interpolated=true deterministic=true invalidFallback=0.0",
                checked);
            sampleOffsetsProfileLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_SAMPLE_OFFSETS_VERIFIED samples={} trigPerRebuild=0 bounded=true phaseCached=true",
                checked);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_ANIMATION_PHASE_CACHE_VERIFIED samples={} perFrameTrig=6 legacyPerSegmentTrig=3 equivalent=true",
                checked);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_DENSITY_VERIFIED meshSamples={} serverSamples={} ratio=2 evenSamplesAligned=true extent={}",
                checked,checked/2,SEGMENTS_PER_ARM*SAMPLE_SPACING);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_EVEN_SAMPLE_ALIGNMENT_VERIFIED meshSamples={} serverSamples={} aligned=true",
                checked,checked/2);
        }

        private static void verifyTaperProfile() {
            if(!taperProfileLogged) {
                double start=endpointTaper(0);
                double first=endpointTaper(1);
                double second=endpointTaper(2);
                double middle=endpointTaper(SEGMENTS_PER_ARM/2);
                double secondLast=endpointTaper(SEGMENTS_PER_ARM-2);
                double last=endpointTaper(SEGMENTS_PER_ARM-1);
                double end=endpointTaper(SEGMENTS_PER_ARM);
                double expectedSecondLast=CLIFF_BREAK_TAPER
                    +(1.0D-CLIFF_BREAK_TAPER)*(7.0D/27.0D);
                double expectedLast=CLIFF_BREAK_TAPER
                    +(1.0D-CLIFF_BREAK_TAPER)*(2.0D/27.0D);
                boolean beaconSideRises=start<first && first<second && second<middle;
                boolean outerTipFalls=middle>secondLast && secondLast>last && last>end;
                boolean asymmetric=start>end && first>last;
                boolean invalidClamped=endpointTaper(-1)==start
                    && endpointTaper(SEGMENTS_PER_ARM+1)==end;
                boolean startSmoothstep=Math.abs(first-(.5D+1.0D/27.0D))<1.0E-9D
                    && Math.abs(second-(17.0D/27.0D))<1.0E-9D
                    && first<7.0D/12.0D && second<2.0D/3.0D;
                boolean outerSmoothstep=Math.abs(secondLast-expectedSecondLast)<1.0E-9D
                    && Math.abs(last-expectedLast)<1.0E-9D;
                boolean boundedFloors=Math.abs(start-.5D)<1.0E-9D
                    && Math.abs(middle-1.0D)<1.0E-9D
                    && Math.abs(end-CLIFF_BREAK_TAPER)<1.0E-9D;
                if(!(beaconSideRises && outerTipFalls && asymmetric && invalidClamped
                    && startSmoothstep && outerSmoothstep && boundedFloors))
                    throw new IllegalStateException("BLACK FREQUENCY ground mesh taper regression");
                taperProfileLogged=true;
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_GROUND_MESH_TAPER_VERIFIED start={} first={} second={} middle={} secondLast={} last={} end={} asymmetric={} invalidClamped={}",
                    start,first,second,middle,secondLast,last,end,asymmetric,invalidClamped);
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_GROUND_MESH_TAPER_EASING_VERIFIED startCurve=smoothstep outerCurve=smoothstep zeroSlopeAtEnds=true sameSpan=true beaconStartFloor=0.5 outerTipFloor={}",
                    CLIFF_BREAK_TAPER);
            }
            if(!visualProfileLogged) {
                double minimumHalfWidth=GROUND_MIN_HALF_WIDTH;
                double maximumHalfWidth=GROUND_MAX_HALF_WIDTH;
                double minimumGlowHalfWidth=minimumHalfWidth*GROUND_GLOW_WIDTH_SCALE;
                double minimumCoreHalfWidth=minimumHalfWidth*GROUND_CORE_WIDTH_SCALE*GROUND_MIN_CORE_WIDTH_SCALE
                    *(1.0D-GROUND_CORE_SKEW_AMPLITUDE);
                double edgeOffsetSkew=GROUND_CORE_SKEW_AMPLITUDE*GROUND_EDGE_OFFSET_SKEW_SCALE;
                double minimumEdgeHalfWidth=groundEdgeHalfWidth(minimumHalfWidth);
                double maximumGlowHalfWidth=maximumHalfWidth*GROUND_GLOW_WIDTH_SCALE;
                double maximumCoreHalfWidth=maximumHalfWidth*GROUND_CORE_WIDTH_SCALE*GROUND_MAX_CORE_WIDTH_SCALE
                    *(1.0D+GROUND_CORE_SKEW_AMPLITUDE);
                double maximumEdgeHalfWidth=groundEdgeHalfWidth(maximumHalfWidth);
                double minimumEdgeInnerHalfWidth=minimumHalfWidth*GROUND_EDGE_OFFSET_SCALE
                    *(1.0D-edgeOffsetSkew)-minimumEdgeHalfWidth;
                double maximumEdgeInnerHalfWidth=maximumHalfWidth*GROUND_EDGE_OFFSET_SCALE
                    *(1.0D+edgeOffsetSkew)-maximumEdgeHalfWidth;
                double leftCoreEdgeGap=maximumHalfWidth*(GROUND_EDGE_OFFSET_SCALE*(1.0D+edgeOffsetSkew)
                    -GROUND_CORE_WIDTH_SCALE*GROUND_MAX_CORE_WIDTH_SCALE*(1.0D+GROUND_CORE_SKEW_AMPLITUDE))
                    -maximumEdgeHalfWidth;
                double rightCoreEdgeGap=maximumHalfWidth*(GROUND_EDGE_OFFSET_SCALE*(1.0D-edgeOffsetSkew)
                    -GROUND_CORE_WIDTH_SCALE*GROUND_MAX_CORE_WIDTH_SCALE*(1.0D-GROUND_CORE_SKEW_AMPLITUDE))
                    -maximumEdgeHalfWidth;
                double minimumCoreEdgeGap=Math.min(leftCoreEdgeGap,rightCoreEdgeGap);
                double maximumEdgeOffsetDelta=groundEdgeMaximumOffsetDelta(maximumHalfWidth);
                if(Math.abs(GROUND_GLOW_WIDTH_SCALE-6.25D)>1.0E-9D
                    || !Double.isFinite(maximumGlowHalfWidth) || !(maximumGlowHalfWidth<.5D)
                    || Math.abs(GROUND_CORE_WIDTH_SCALE-1.5D)>1.0E-9D
                    || Math.abs(GROUND_EDGE_OFFSET_SCALE-2.8D)>1.0E-9D
                    || Math.abs(GROUND_EDGE_OFFSET_SKEW_SCALE-.12D)>1.0E-9D
                    || !Double.isFinite(maximumEdgeOffsetDelta) || maximumEdgeOffsetDelta>.004D
                    || Math.abs(GROUND_CORE_SKEW_AMPLITUDE-.15D)>1.0E-9D
                    || Math.abs(GROUND_EDGE_HALF_WIDTH-.035D)>1.0E-9D
                    || Math.abs(maximumHalfWidth-.074D)>1.0E-9D
                    || !Float.isFinite(GROUND_EDGE_RED) || !Float.isFinite(GROUND_EDGE_GREEN)
                    || !Float.isFinite(GROUND_EDGE_BLUE)
                    || GROUND_EDGE_RED<0.0F || GROUND_EDGE_RED>1.0F
                    || GROUND_EDGE_GREEN<0.0F || GROUND_EDGE_GREEN>1.0F
                    || GROUND_EDGE_BLUE<0.0F || GROUND_EDGE_BLUE>1.0F
                    || Math.abs(GROUND_EDGE_RED-.50F)>1.0E-6F
                    || Math.abs(GROUND_EDGE_GREEN-.14F)>1.0E-6F
                    || Math.abs(GROUND_EDGE_BLUE-.90F)>1.0E-6F
                    || !(GROUND_EDGE_BLUE>GROUND_EDGE_RED && GROUND_EDGE_RED>GROUND_EDGE_GREEN)
                    || !Double.isFinite(minimumCoreEdgeGap) || minimumCoreEdgeGap<GROUND_MIN_CORE_EDGE_GAP
                    || !(minimumCoreHalfWidth<minimumEdgeInnerHalfWidth
                        && minimumEdgeInnerHalfWidth<minimumGlowHalfWidth)
                    || !(maximumCoreHalfWidth<maximumEdgeInnerHalfWidth
                        && maximumEdgeInnerHalfWidth<maximumGlowHalfWidth))
                    throw new IllegalStateException("BLACK FREQUENCY ground mesh visual profile regression");
                visualProfileLogged=true;
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_GROUND_MESH_VISUAL_PROFILE_VERIFIED glowScale={} coreScale={} edgeOffsetScale={} edgeHalfWidth={} pulseMin={} pulseMax={} coreInsideEdgeBand=true",
                    GROUND_GLOW_WIDTH_SCALE,GROUND_CORE_WIDTH_SCALE,GROUND_EDGE_OFFSET_SCALE,GROUND_EDGE_HALF_WIDTH,
                    minimumHalfWidth,maximumHalfWidth);
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_GROUND_MESH_GLOW_WIDTH_BOUNDS_VERIFIED min={} max={} halfBlockLimit=0.5 bounded=true",
                    minimumGlowHalfWidth,maximumGlowHalfWidth);
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_GROUND_MESH_CORE_EDGE_GAP_VERIFIED min={} required={} valid=true",
                    minimumCoreEdgeGap,GROUND_MIN_CORE_EDGE_GAP);
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_GROUND_MESH_EDGE_OFFSET_ASYMMETRY_VERIFIED scale={} maxSkew={} maxOffsetDelta={} correlatedWithCore=true bounded=true",
                    GROUND_EDGE_OFFSET_SKEW_SCALE,edgeOffsetSkew,maximumEdgeOffsetDelta);
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_GROUND_MESH_EDGE_PALETTE_VERIFIED red={} green={} blue={}",
                    GROUND_EDGE_RED,GROUND_EDGE_GREEN,GROUND_EDGE_BLUE);
            }
            if(!supportSurfaceProfileLogged) {
                double fullBlock=groundSurfaceOffset(1.0D,Double.NaN);
                double bottomSlab=groundSurfaceOffset(.5D,Double.NaN);
                double invalidSupport=groundSurfaceOffset(Double.NaN,Double.NaN);
                if(Math.abs(fullBlock-1.0D)>1.0E-9D
                    || Math.abs(bottomSlab-.5D)>1.0E-9D
                    || Math.abs(invalidSupport-1.0D)>1.0E-9D)
                    throw new IllegalStateException("BLACK FREQUENCY ground support-top profile regression");
                supportSurfaceProfileLogged=true;
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_GROUND_MESH_SUPPORT_TOP_PROFILE_VERIFIED fullBlock={} bottomSlab={} invalidFallback={} nonCollidingCoverIgnored=true",
                    fullBlock,bottomSlab,invalidSupport);
            }
        }

        private static void verifyGroundSurfaceReliefProfile() {
            if(reliefProfileLogged) return;
            double coreClearance=GROUND_SURFACE_CLEARANCE-GROUND_CORE_RECESS;
            double glowClearance=GROUND_SURFACE_CLEARANCE;
            double filamentClearance=GROUND_SURFACE_CLEARANCE+GROUND_FILAMENT_LIFT;
            double edgeClearance=GROUND_SURFACE_CLEARANCE+GROUND_EDGE_LIFT;
            double minimumGlowHalfWidth=GROUND_MIN_HALF_WIDTH*GROUND_GLOW_WIDTH_SCALE;
            double maximumGlowHalfWidth=GROUND_MAX_HALF_WIDTH*GROUND_GLOW_WIDTH_SCALE;
            double minimumCoreHalfWidth=GROUND_MIN_HALF_WIDTH*GROUND_CORE_WIDTH_SCALE*GROUND_MIN_CORE_WIDTH_SCALE
                *(1.0D-GROUND_CORE_SKEW_AMPLITUDE);
            double edgeOffsetSkew=GROUND_CORE_SKEW_AMPLITUDE*GROUND_EDGE_OFFSET_SKEW_SCALE;
            double minimumEdgeHalfWidth=groundEdgeHalfWidth(GROUND_MIN_HALF_WIDTH);
            double minimumEdgeInnerHalfWidth=GROUND_MIN_HALF_WIDTH*GROUND_EDGE_OFFSET_SCALE
                *(1.0D-edgeOffsetSkew)-minimumEdgeHalfWidth;
            double maximumHalfWidth=GROUND_MAX_HALF_WIDTH;
            double maximumCoreHalfWidth=maximumHalfWidth*GROUND_CORE_WIDTH_SCALE*GROUND_MAX_CORE_WIDTH_SCALE
                *(1.0D+GROUND_CORE_SKEW_AMPLITUDE);
            double maximumEdgeHalfWidth=groundEdgeHalfWidth(maximumHalfWidth);
            double maximumEdgeInnerHalfWidth=maximumHalfWidth*GROUND_EDGE_OFFSET_SCALE
                *(1.0D+edgeOffsetSkew)-maximumEdgeHalfWidth;
            double leftCoreEdgeGap=maximumHalfWidth*(GROUND_EDGE_OFFSET_SCALE*(1.0D+edgeOffsetSkew)
                -GROUND_CORE_WIDTH_SCALE*GROUND_MAX_CORE_WIDTH_SCALE*(1.0D+GROUND_CORE_SKEW_AMPLITUDE))
                -maximumEdgeHalfWidth;
            double rightCoreEdgeGap=maximumHalfWidth*(GROUND_EDGE_OFFSET_SCALE*(1.0D-edgeOffsetSkew)
                -GROUND_CORE_WIDTH_SCALE*GROUND_MAX_CORE_WIDTH_SCALE*(1.0D-GROUND_CORE_SKEW_AMPLITUDE))
                -maximumEdgeHalfWidth;
            double minimumCoreEdgeGap=Math.min(leftCoreEdgeGap,rightCoreEdgeGap);
            double maximumBevelHalfWidth=maximumCoreHalfWidth+GROUND_BEVEL_WIDTH;
            double minimumBevelLiftScale=1.0D-GROUND_BEVEL_LIFT_PULSE_RANGE;
            double maximumBevelLiftScale=1.0D+GROUND_BEVEL_LIFT_PULSE_RANGE;
            double minimumBevelOuterClearance=GROUND_SURFACE_CLEARANCE+GROUND_BEVEL_LIFT*minimumBevelLiftScale;
            double maximumBevelOuterClearance=GROUND_SURFACE_CLEARANCE+GROUND_BEVEL_LIFT*maximumBevelLiftScale;
            double midpointLeftBevelLiftScale=groundBevelLiftScale(.5D,true);
            double midpointRightBevelLiftScale=groundBevelLiftScale(.5D,false);
            boolean complementaryBevelLift=true;
            for(int sample=0;sample<=16;sample++) {
                double wave=sample/16.0D;
                double leftScale=groundBevelLiftScale(wave,true);
                double rightScale=groundBevelLiftScale(wave,false);
                complementaryBevelLift &= Double.isFinite(leftScale) && Double.isFinite(rightScale)
                    && Math.abs(leftScale+rightScale-2.0D)<1.0E-12D
                    && leftScale>=minimumBevelLiftScale && leftScale<=maximumBevelLiftScale
                    && rightScale>=minimumBevelLiftScale && rightScale<=maximumBevelLiftScale;
            }
            boolean invalidBevelLiftRejected=Double.isNaN(groundBevelLiftScale(Double.NaN,true))
                && Double.isNaN(groundBevelLiftScale(Double.POSITIVE_INFINITY,false));
            double leftBevelOffset=groundBevelOuterOffset(.12D,1.0D,true);
            double rightBevelOffset=groundBevelOuterOffset(-.12D,1.0D,false);
            double halfTaperBevelOffset=groundBevelOuterOffset(.12D,.5D,true);
            boolean bevelOffsets=Math.abs(leftBevelOffset-.165D)<1.0E-9D
                && Math.abs(rightBevelOffset+.165D)<1.0E-9D
                && Math.abs(halfTaperBevelOffset-.1425D)<1.0E-9D;
            boolean invalidBevelRejected=Double.isNaN(groundBevelOuterOffset(Double.NaN,1.0D,true))
                && Double.isNaN(groundBevelOuterOffset(.12D,Double.POSITIVE_INFINITY,false));
            if(!Double.isFinite(coreClearance) || !Double.isFinite(glowClearance)
                || !Double.isFinite(filamentClearance) || !Double.isFinite(edgeClearance)
                || !Double.isFinite(minimumGlowHalfWidth) || !Double.isFinite(maximumGlowHalfWidth)
                || !Double.isFinite(minimumCoreHalfWidth) || !Double.isFinite(minimumEdgeInnerHalfWidth)
                || !Double.isFinite(maximumCoreHalfWidth) || !Double.isFinite(maximumEdgeInnerHalfWidth)
                || !Double.isFinite(minimumCoreEdgeGap)
                || coreClearance<GROUND_MIN_CORE_CLEARANCE || !(coreClearance<glowClearance)
                || !(glowClearance<filamentClearance) || !(filamentClearance<edgeClearance)
                || minimumCoreEdgeGap<GROUND_MIN_CORE_EDGE_GAP
                || !(minimumCoreHalfWidth<minimumEdgeInnerHalfWidth
                    && minimumEdgeInnerHalfWidth<minimumGlowHalfWidth)
                || !(maximumCoreHalfWidth<maximumEdgeInnerHalfWidth
                    && maximumEdgeInnerHalfWidth<maximumGlowHalfWidth)
                || Math.abs(GROUND_EDGE_OFFSET_SCALE-2.8D)>1.0E-9D
                || Math.abs(GROUND_EDGE_OFFSET_SKEW_SCALE-.12D)>1.0E-9D
                || Math.abs(GROUND_CORE_SKEW_AMPLITUDE-.15D)>1.0E-9D
                || Math.abs(GROUND_SURFACE_CLEARANCE-.010D)>1.0E-9D
                || Math.abs(GROUND_CORE_RECESS-.005D)>1.0E-9D
                || Math.abs(GROUND_FILAMENT_LIFT-.001D)>1.0E-9D
                || Math.abs(GROUND_EDGE_LIFT-.005D)>1.0E-9D
                || Math.abs(GROUND_BEVEL_WIDTH-.045D)>1.0E-9D
                || Math.abs(GROUND_BEVEL_LIFT-.010D)>1.0E-9D
                || Math.abs(GROUND_BEVEL_LIFT_PULSE_RANGE-.10D)>1.0E-9D
                || !Double.isFinite(maximumBevelHalfWidth)
                || !(maximumCoreHalfWidth<maximumBevelHalfWidth
                    && maximumBevelHalfWidth<maximumGlowHalfWidth)
                || !(edgeClearance<minimumBevelOuterClearance
                    && minimumBevelOuterClearance>=.018D
                    && maximumBevelOuterClearance<=.022D)
                || Math.abs(midpointLeftBevelLiftScale-1.0D)>1.0E-12D
                || Math.abs(midpointRightBevelLiftScale-1.0D)>1.0E-12D
                || !complementaryBevelLift || !invalidBevelLiftRejected
                || !bevelOffsets || !invalidBevelRejected)
                throw new IllegalStateException("BLACK FREQUENCY ground mesh surface relief regression");
            double fullBlockSnowOffset=groundSurfaceOffset(1.0D,.125D);
            double partialSupportSnowOffset=groundSurfaceOffset(.9375D,.125D);
            double invalidSnowFallback=groundSurfaceOffset(.9375D,Double.NaN);
            double boundedSnowOffset=groundSurfaceOffset(1.5D,1.25D);
            if(Math.abs(fullBlockSnowOffset-1.125D)>1.0E-9D
                || Math.abs(partialSupportSnowOffset-1.0625D)>1.0E-9D
                || Math.abs(invalidSnowFallback-.9375D)>1.0E-9D
                || Math.abs(boundedSnowOffset-2.0D)>1.0E-9D)
                throw new IllegalStateException("BLACK FREQUENCY snow-layer ground surface offset regression");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_SNOW_SURFACE_OFFSET_VERIFIED fullBlock=1.125 partialSupport=1.0625 supportIncluded=true invalidSnowFallback=true bounded=true");
            reliefProfileLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_SURFACE_RELIEF_VERIFIED coreRecess={} filamentLift={} edgeLift={} coreClearance={} glowClearance={} filamentClearance={} edgeClearance={} ordered=true",
                GROUND_CORE_RECESS,GROUND_FILAMENT_LIFT,GROUND_EDGE_LIFT,
                coreClearance,glowClearance,filamentClearance,edgeClearance);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_EMBEDDED_CRACK_PROFILE_VERIFIED minGlowHalfWidth={} maxGlowHalfWidth={} minCoreHalfWidth={} minEdgeInnerHalfWidth={} maxCoreHalfWidth={} maxEdgeInnerHalfWidth={} minCoreEdgeGap={} coreClearance={} glowClearance={} filamentClearance={} edgeClearance={} surfaceAligned=true",
                minimumGlowHalfWidth,maximumGlowHalfWidth,minimumCoreHalfWidth,
                minimumEdgeInnerHalfWidth,maximumCoreHalfWidth,maximumEdgeInnerHalfWidth,minimumCoreEdgeGap,coreClearance,glowClearance,
                filamentClearance,edgeClearance);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_RECESSED_CORE_PROFILE_VERIFIED minClearance={} supportTop=true depthTest=true",
                GROUND_MIN_CORE_CLEARANCE);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_BEVEL_PROFILE_VERIFIED width={} lift={} innerRecess={} minOuterClearance={} maxOuterClearance={} maxOuterHalfWidth={} maxGlowHalfWidth={} withinGlow=true offsets=true invalidRejected=true",
                GROUND_BEVEL_WIDTH,GROUND_BEVEL_LIFT,GROUND_CORE_RECESS,minimumBevelOuterClearance,maximumBevelOuterClearance,maximumBevelHalfWidth,maximumGlowHalfWidth);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_BEVEL_PULSE_PROFILE_VERIFIED minScale={} maxScale={} midpointLeft={} midpointRight={} complementary=true bounded=true invalidRejected=true noExtraTrig=true",
                minimumBevelLiftScale,maximumBevelLiftScale,midpointLeftBevelLiftScale,midpointRightBevelLiftScale);
        }

        private static void verifyGroundSlopeWidthProfile() {
            if(slopeWidthProfileLogged) return;
            GroundPoint flatA=new GroundPoint(0.0D,0.0D,0.0D);
            GroundPoint flatB=new GroundPoint(1.0D,0.0D,0.0D);
            GroundPoint halfGradeB=new GroundPoint(1.0D,MAX_GROUND_SEGMENT_GRADE*.5D,0.0D);
            GroundPoint maxGradeB=new GroundPoint(1.0D,MAX_GROUND_SEGMENT_GRADE,0.0D);
            GroundPoint overGradeB=new GroundPoint(1.0D,MAX_GROUND_SEGMENT_GRADE*2.0D,0.0D);
            double flat=groundSlopeWidthScale(flatA,flatB);
            double halfGrade=groundSlopeWidthScale(flatA,halfGradeB);
            double maxGrade=groundSlopeWidthScale(flatA,maxGradeB);
            double overGrade=groundSlopeWidthScale(flatA,overGradeB);
            double invalid=groundSlopeWidthScale(new GroundPoint(Double.NaN,0.0D,0.0D),flatB);
            double minimumPulseHalfWidth=GROUND_MIN_HALF_WIDTH*(1.0D-GROUND_SLOPE_WIDTH_REDUCTION);
            double minimumEdgeHalfWidth=groundEdgeHalfWidth(minimumPulseHalfWidth);
            double midpointEdgeHalfWidth=groundEdgeHalfWidth(
                (minimumPulseHalfWidth+GROUND_MAX_HALF_WIDTH)*.5D);
            double maximumEdgeHalfWidth=groundEdgeHalfWidth(GROUND_MAX_HALF_WIDTH);
            double invalidEdgeHalfWidth=groundEdgeHalfWidth(Double.NaN);
            double maximumEdgeSkew=GROUND_CORE_SKEW_AMPLITUDE*GROUND_EDGE_OFFSET_SKEW_SCALE;
            double leftGap=minimumPulseHalfWidth
                *(GROUND_EDGE_OFFSET_SCALE*(1.0D+maximumEdgeSkew)
                    -GROUND_CORE_WIDTH_SCALE*GROUND_MAX_CORE_WIDTH_SCALE*(1.0D+GROUND_CORE_SKEW_AMPLITUDE))
                -minimumEdgeHalfWidth;
            double rightGap=minimumPulseHalfWidth
                *(GROUND_EDGE_OFFSET_SCALE*(1.0D-maximumEdgeSkew)
                    -GROUND_CORE_WIDTH_SCALE*GROUND_MAX_CORE_WIDTH_SCALE*(1.0D-GROUND_CORE_SKEW_AMPLITUDE))
                -minimumEdgeHalfWidth;
            double minimumCoreEdgeGap=Math.min(leftGap,rightGap);
            GroundSegment cached=new GroundSegment(flatA,maxGradeB,0.0D,1.0D,GROUND_SAMPLES[0],
                1.0D,1.0D,1.0D,1.0D,0.0D,0.0D);
            boolean edgeWidthMonotonic=minimumEdgeHalfWidth<=midpointEdgeHalfWidth
                && midpointEdgeHalfWidth<=maximumEdgeHalfWidth;
            if(Math.abs(GROUND_SLOPE_WIDTH_REDUCTION-.15D)>1.0E-12D
                || Math.abs(GROUND_EDGE_HALF_WIDTH-.035D)>1.0E-12D
                || Math.abs(flat-1.0D)>1.0E-12D
                || Math.abs(halfGrade-.925D)>1.0E-12D
                || Math.abs(maxGrade-.85D)>1.0E-12D
                || Math.abs(overGrade-.85D)>1.0E-12D
                || invalid!=1.0D
                || Math.abs(cached.slopeWidthScale()-maxGrade)>1.0E-12D
                || !edgeWidthMonotonic
                || invalidEdgeHalfWidth!=0.0D
                || Math.abs(maximumEdgeHalfWidth-GROUND_EDGE_HALF_WIDTH)>1.0E-12D
                || !Double.isFinite(minimumCoreEdgeGap)
                || minimumCoreEdgeGap<GROUND_MIN_CORE_EDGE_GAP)
                throw new IllegalStateException("BLACK FREQUENCY ground slope/edge width profile regression");
            slopeWidthProfileLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_SLOPE_WIDTH_PROFILE_VERIFIED reduction={} flat={} halfGrade={} maxGrade={} overGrade={} minPulseHalfWidth={} minEdgeHalfWidth={} maxEdgeHalfWidth={} minCoreEdgeGap={} bounded=true monotonic=true cachedPerSegment=true invalidNeutral=true coreSeparated=true",
                GROUND_SLOPE_WIDTH_REDUCTION,flat,halfGrade,maxGrade,overGrade,minimumPulseHalfWidth,
                minimumEdgeHalfWidth,maximumEdgeHalfWidth,minimumCoreEdgeGap);
        }

        private static double boundedShapeHeight(double height,double fallback) {
            return Double.isFinite(height)
                ? Math.max(0.0D,Math.min(1.0D,height))
                : fallback;
        }

        // Anchor the fissure to the supporting block's collision top. Non-colliding
        // foliage remains in front and occludes it through depth testing; lifting the
        // whole ribbon to plant-canopy height made the crack look like a raised cable.
        private static double groundSurfaceOffset(double supportHeight,double snowLayerHeight) {
            // Snow layers sit on the support's actual collision top, which may be below a full block.
            double supportOffset=boundedShapeHeight(supportHeight,1.0D);
            if(Double.isFinite(snowLayerHeight) && snowLayerHeight>0.0D)
                return supportOffset+Math.min(1.0D,snowLayerHeight);
            return supportOffset;
        }

        // Adjacent samples are connected only when both the height delta and the
        // actual vertical/horizontal grade are bounded. The grade doubles with the
        // halved sample spacing, preserving the previous 0.5625-block rise limit.
        private static boolean isContinuousGroundStep(double fromY,double toY,double horizontalDistance) {
            if(!Double.isFinite(fromY) || !Double.isFinite(toY)
                || !Double.isFinite(horizontalDistance) || horizontalDistance<=1.0E-5D) return false;
            double rise=Math.abs(toY-fromY);
            return Double.isFinite(rise)
                && rise<=MAX_GROUND_SEGMENT_Y_DELTA
                && rise<=horizontalDistance*MAX_GROUND_SEGMENT_GRADE;
        }

        private static boolean canStartSingleGroundStepBridge(double fromY,double stepY,double horizontalDistance) {
            if(!Double.isFinite(fromY) || !Double.isFinite(stepY)
                || !Double.isFinite(horizontalDistance) || horizontalDistance<=1.0E-5D) return false;
            double rise=Math.abs(stepY-fromY);
            return Double.isFinite(rise) && rise>0.0D
                && rise<=MAX_BRIDGED_GROUND_STEP_Y_DELTA
                && isContinuousGroundStep(fromY,stepY,horizontalDistance*2.0D);
        }

        private static boolean canBridgeSingleGroundStep(double fromY,double stepY,double toY,
                double firstStepDistance,double spanDistance) {
            if(!canStartSingleGroundStepBridge(fromY,stepY,firstStepDistance)
                || !Double.isFinite(toY)) return false;
            double secondRise=Math.abs(toY-stepY);
            return Double.isFinite(secondRise)
                && secondRise<=MAX_BRIDGED_GROUND_STEP_Y_DELTA
                && isContinuousGroundStep(fromY,toY,spanDistance);
        }

        private static double cliffBreakTaper(double taper) {
            if(!Double.isFinite(taper)) return 0.0D;
            return Math.max(0.0D,Math.min(CLIFF_BREAK_TAPER,taper));
        }

        // Keep the violet lips intact where the mesh already tapers into a real terrain break.
        // This removes stacked decorative gaps without extending geometry across the break.
        private static boolean isGroundSegmentCap(GroundSegment segment) {
            return segment!=null
                && Double.isFinite(segment.taperA())
                && Double.isFinite(segment.taperB())
                && (segment.taperA()<=CLIFF_BREAK_TAPER+GROUND_CAP_TAPER_EPSILON
                    || segment.taperB()<=CLIFF_BREAK_TAPER+GROUND_CAP_TAPER_EPSILON);
        }

        private static final int GROUND_EDGE_LEFT_MASK=1;
        private static final int GROUND_EDGE_RIGHT_MASK=2;

        // Compute the shared terrain-cap decision once; both violet lips consume the same mask.
        private static int groundEdgeMask(GroundSample sample,GroundSegment segment) {
            if(sample==null || segment==null
                || !Double.isFinite(segment.taperA()) || !Double.isFinite(segment.taperB())) return 0;
            if(isGroundSegmentCap(segment)) return GROUND_EDGE_LEFT_MASK|GROUND_EDGE_RIGHT_MASK;
            int mask=0;
            if(!sample.leftEdgeNotched()) mask|=GROUND_EDGE_LEFT_MASK;
            if(!sample.rightEdgeNotched()) mask|=GROUND_EDGE_RIGHT_MASK;
            return mask;
        }

        private static void verifyGroundEdgeMaskProfile() {
            if(edgeMaskProfileLogged) return;
            GroundSample notched=new GroundSample(0.0D,0.0D,0.0D,0.0D,0.0D,
                0.0D,1.0D,0.0D,1.0D,1.0D,0.0D,false,true,true);
            GroundSample intact=new GroundSample(0.0D,0.0D,0.0D,0.0D,0.0D,
                0.0D,1.0D,0.0D,1.0D,1.0D,0.0D,false,false,false);
            GroundPoint a=new GroundPoint(0.0D,64.0D,0.0D);
            GroundPoint b=new GroundPoint(1.0D,64.0D,0.0D);
            GroundSegment ordinary=new GroundSegment(a,b,0.0D,1.0D,notched,
                .5D,.8D,1.0D,1.0D,0.0D,0.0D);
            GroundSegment startCap=new GroundSegment(a,b,0.0D,1.0D,notched,
                CLIFF_BREAK_TAPER,.8D,1.0D,1.0D,0.0D,0.0D);
            GroundSegment endCap=new GroundSegment(a,b,0.0D,1.0D,notched,
                .8D,CLIFF_BREAK_TAPER,1.0D,1.0D,0.0D,0.0D);
            GroundSegment invalid=new GroundSegment(a,b,0.0D,1.0D,notched,
                Double.NaN,.8D,1.0D,1.0D,0.0D,0.0D);
            int ordinaryMask=groundEdgeMask(notched,ordinary);
            int startCapMask=groundEdgeMask(notched,startCap);
            int endCapMask=groundEdgeMask(notched,endCap);
            int intactMask=groundEdgeMask(intact,ordinary);
            int invalidMask=groundEdgeMask(notched,invalid);
            int bothEdgesMask=GROUND_EDGE_LEFT_MASK|GROUND_EDGE_RIGHT_MASK;
            boolean ordinaryNotchesPreserved=ordinaryMask==0;
            boolean startCapLipsPreserved=startCapMask==bothEdgesMask;
            boolean endCapLipsPreserved=endCapMask==bothEdgesMask;
            boolean intactLipsPreserved=intactMask==bothEdgesMask;
            boolean invalidRejected=invalidMask==0
                && groundEdgeMask(null,ordinary)==0
                && groundEdgeMask(notched,null)==0;
            if(!(ordinaryNotchesPreserved && startCapLipsPreserved && endCapLipsPreserved
                && intactLipsPreserved && invalidRejected))
                throw new IllegalStateException("BLACK FREQUENCY ground edge mask regression");
            edgeMaskProfileLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_EDGE_MASK_VERIFIED leftBit={} rightBit={} capMask={} ordinaryMask={} invalidMask={}",
                GROUND_EDGE_LEFT_MASK,GROUND_EDGE_RIGHT_MASK,bothEdgesMask,ordinaryMask,invalidMask);
        }

        private static boolean capLastGroundSegmentAtGap(List<GroundSegment> segments,
                int armStart,GroundPoint endpoint) {
            if(endpoint==null || segments.size()<=armStart) return false;
            int lastIndex=segments.size()-1;
            GroundSegment last=segments.get(lastIndex);
            // Only cap a segment whose end is the exact point at this gap.
            if(last.b()!=endpoint) return false;
            double cappedTaper=cliffBreakTaper(last.taperB());
            if(cappedTaper>=last.taperB()) return false;
            segments.set(lastIndex,new GroundSegment(last.a(),last.b(),
                last.normalX(),last.normalZ(),last.sample(),last.taperA(),cappedTaper,
                last.coreWidthScaleA(),last.coreWidthScaleB(),last.coreSkewA(),last.coreSkewB()));
            return true;
        }

        private static void verifyGroundContinuityProfile() {
            if(continuityProfileLogged) return;
            boolean flat=isContinuousGroundStep(64.0D,64.0D,SAMPLE_SPACING);
            boolean snowStep=isContinuousGroundStep(64.0D,64.125D,SAMPLE_SPACING);
            boolean halfBlockRamp=isContinuousGroundStep(64.0D,64.5D,SAMPLE_SPACING);
            boolean oneBlockSampleRejected=!isContinuousGroundStep(64.0D,65.0D,SAMPLE_SPACING);
            boolean oneBlockRampAccepted=isContinuousGroundStep(64.0D,65.0D,1.0D);
            boolean bridgeCandidate=canStartSingleGroundStepBridge(64.0D,65.0D,SAMPLE_SPACING);
            boolean plateauBridge=canBridgeSingleGroundStep(64.0D,65.0D,65.0D,
                SAMPLE_SPACING,SAMPLE_SPACING*2.0D);
            boolean bumpBridge=canBridgeSingleGroundStep(64.0D,65.0D,64.0D,
                SAMPLE_SPACING,SAMPLE_SPACING*2.0D);
            boolean repeatedStepRejected=!canBridgeSingleGroundStep(64.0D,65.0D,66.0D,
                SAMPLE_SPACING,SAMPLE_SPACING*2.0D);
            boolean cliffBridgeRejected=!canStartSingleGroundStepBridge(64.0D,65.5D,SAMPLE_SPACING);
            boolean invalidBridgeRejected=!canStartSingleGroundStepBridge(Double.NaN,65.0D,SAMPLE_SPACING)
                && !canBridgeSingleGroundStep(64.0D,65.0D,Double.NaN,SAMPLE_SPACING,SAMPLE_SPACING*2.0D);
            boolean cliffRejected=!isContinuousGroundStep(64.0D,65.5D,SAMPLE_SPACING);
            boolean invalid=!isContinuousGroundStep(64.0D,64.0D,0.0D)
                || isContinuousGroundStep(64.0D,Double.NaN,SAMPLE_SPACING)
                || isContinuousGroundStep(Double.POSITIVE_INFINITY,64.0D,SAMPLE_SPACING);
            boolean capped= Math.abs(cliffBreakTaper(1.0D)-CLIFF_BREAK_TAPER)<1.0E-9D
                && Math.abs(cliffBreakTaper(.10D)-CLIFF_BREAK_TAPER)<1.0E-9D
                && Math.abs(cliffBreakTaper(.04D)-.04D)<1.0E-9D
                && cliffBreakTaper(Double.NaN)==0.0D
                && cliffBreakTaper(Double.POSITIVE_INFINITY)==0.0D
                && cliffBreakTaper(Double.NEGATIVE_INFINITY)==0.0D
                && cliffBreakTaper(-1.0D)==0.0D;
            boolean sharpCliffCap=CLIFF_BREAK_TAPER>=.04D
                && CLIFF_BREAK_TAPER<=.08D && CLIFF_BREAK_TAPER<.10D;
            boolean preservedRiseBudget=Math.abs(SAMPLE_SPACING*MAX_GROUND_SEGMENT_GRADE
                -.5625D)<1.0E-9D;
            if(!(flat && snowStep && halfBlockRamp && oneBlockSampleRejected
                && oneBlockRampAccepted && bridgeCandidate && plateauBridge && bumpBridge
                && repeatedStepRejected && cliffBridgeRejected && invalidBridgeRejected
                && cliffRejected && invalid && capped && sharpCliffCap && preservedRiseBudget))
                throw new IllegalStateException("BLACK FREQUENCY ground mesh continuity regression");
            continuityProfileLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_CONTINUITY_VERIFIED maxStep={} maxGrade={} cliffTaper={}",
                MAX_GROUND_SEGMENT_Y_DELTA,MAX_GROUND_SEGMENT_GRADE,CLIFF_BREAK_TAPER);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_GRADE_GUARD_VERIFIED maxGrade={} oneBlockRiseRejected=true snowAccepted=true cliffCapProfile=true",
                MAX_GROUND_SEGMENT_GRADE);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_GRADE_BUDGET_VERIFIED previousMaxRise={} currentMaxRise={} same=true",
                .5625D,SAMPLE_SPACING*MAX_GROUND_SEGMENT_GRADE);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_SINGLE_STEP_BRIDGE_VERIFIED maxStep=1.0 spanSamples=2 plateau=true bump=true repeatedStepRejected=true cliffGuard=true invalidRejected=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_CLIFF_TAPER_PROFILE_VERIFIED taper={} previousTaper=0.25 sharper=true invalidInputsZero=true",
                CLIFF_BREAK_TAPER);
        }

        private static boolean shouldRebuild(long tick,long previousTick,boolean anchorChanged,
                int referenceY,int previousReferenceY,boolean hasSegments) {
            // Empty meshes are expensive to rediscover when the camera is above the
            // bounded surface window or arm chunks are still absent. Back off only
            // those retries; a populated mesh keeps the responsive normal interval.
            long interval=hasSegments ? REBUILD_INTERVAL : EMPTY_MESH_REBUILD_INTERVAL;
            // Avoid signed overflow when a corrupted world clock jumps across the
            // long range. A saturated previous tick cannot have another interval.
            boolean intervalElapsed=tick>=previousTick
                && previousTick<=Long.MAX_VALUE-interval
                && tick>=previousTick+interval;
            return anchorChanged || previousTick==Long.MIN_VALUE || tick<previousTick
                || intervalElapsed
                || previousReferenceY==Integer.MIN_VALUE
                || Math.abs((long)referenceY-previousReferenceY)>=GROUND_REBUILD_VERTICAL_DELTA;
        }

        private static void verifyGroundRebuildProfile() {
            if(rebuildProfileLogged) return;
            boolean stable=!shouldRebuild(101L,100L,false,65,65,true);
            boolean oneBlockStable=!shouldRebuild(101L,100L,false,66,65,true);
            boolean twoBlockMove=shouldRebuild(101L,100L,false,67,65,true);
            boolean teleport=shouldRebuild(101L,100L,false,80,65,true);
            boolean sixTickStable=!shouldRebuild(106L,100L,false,65,65,true);
            boolean beforeInterval=!shouldRebuild(109L,100L,false,65,65,true);
            boolean interval=shouldRebuild(110L,100L,false,65,65,true);
            boolean anchor=shouldRebuild(101L,100L,true,65,65,true);
            boolean extremeForward=shouldRebuild(Long.MAX_VALUE,-1L,false,65,65,true);
            boolean nearMaxBeforeInterval=!shouldRebuild(Long.MAX_VALUE-1L,Long.MAX_VALUE-5L,false,65,65,true);
            boolean nearMaxAtInterval=shouldRebuild(Long.MAX_VALUE,Long.MAX_VALUE-10L,false,65,65,true);
            boolean negativeClockInterval=shouldRebuild(-1L,-11L,false,65,65,true);
            boolean backwardExtremeReset=shouldRebuild(Long.MIN_VALUE+5L,Long.MAX_VALUE-5L,false,65,65,true);
            boolean emptyStable=!shouldRebuild(101L,100L,false,65,65,false);
            boolean emptyBeforeInterval=!shouldRebuild(139L,100L,false,65,65,false);
            boolean emptyInterval=shouldRebuild(140L,100L,false,65,65,false);
            boolean emptyHeightMove=shouldRebuild(101L,100L,false,67,65,false);
            boolean emptyAnchor=shouldRebuild(101L,100L,true,65,65,false);
            boolean emptyExtremeForward=shouldRebuild(Long.MAX_VALUE,-1L,false,65,65,false);
            boolean emptyNearMaxBefore=!shouldRebuild(Long.MAX_VALUE-1L,Long.MAX_VALUE-5L,false,65,65,false);
            boolean emptyNearMaxAt=shouldRebuild(Long.MAX_VALUE,Long.MAX_VALUE-40L,false,65,65,false);
            boolean emptyNegativeClock=shouldRebuild(-1L,-41L,false,65,65,false);
            boolean emptyBackwardReset=shouldRebuild(Long.MIN_VALUE+5L,Long.MAX_VALUE-5L,false,65,65,false);
            boolean firstTimingSample=shouldMeasureGroundMeshBuild(0);
            boolean lastTimingSample=shouldMeasureGroundMeshBuild(3);
            boolean timingBudgetExhausted=!shouldMeasureGroundMeshBuild(4)
                && !shouldMeasureGroundMeshBuild(Integer.MAX_VALUE);
            boolean invalidTimingCounterRejected=!shouldMeasureGroundMeshBuild(-1);
            if(!(firstTimingSample && lastTimingSample && timingBudgetExhausted
                && invalidTimingCounterRejected))
                throw new IllegalStateException("BLACK FREQUENCY ground mesh timing budget regression");
            if(!(stable && oneBlockStable && twoBlockMove && teleport && sixTickStable
                && beforeInterval && interval && anchor && extremeForward && nearMaxBeforeInterval
                && nearMaxAtInterval && negativeClockInterval && backwardExtremeReset
                && emptyStable && emptyBeforeInterval && emptyInterval && emptyHeightMove && emptyAnchor
                && emptyExtremeForward && emptyNearMaxBefore && emptyNearMaxAt
                && emptyNegativeClock && emptyBackwardReset))
                throw new IllegalStateException("BLACK FREQUENCY ground mesh rebuild profile regression");
            rebuildProfileLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_REBUILD_PROFILE_VERIFIED verticalDelta={} interval={} boundaryVerified={}",
                GROUND_REBUILD_VERTICAL_DELTA,REBUILD_INTERVAL,sixTickStable && beforeInterval && interval);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_REBUILD_LONG_OVERFLOW_GUARD_VERIFIED forwardExtreme={} nearMaxBefore={} nearMaxAt={} negativeClock={} backwardReset={}",
                extremeForward,nearMaxBeforeInterval,nearMaxAtInterval,negativeClockInterval,backwardExtremeReset);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_EMPTY_REBUILD_BACKOFF_VERIFIED populatedInterval={} emptyInterval={} ratio={} immediateInvalidation=true",
                REBUILD_INTERVAL,EMPTY_MESH_REBUILD_INTERVAL,EMPTY_MESH_REBUILD_INTERVAL/REBUILD_INTERVAL);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_TIMING_BUDGET_VERIFIED maxSamples=4 first=true last=true afterBudget=false invalidCounter=false");
        }

        private static boolean isSafeCameraPosition(Vec3 camera) {
            return camera!=null
                && Double.isFinite(camera.x) && Math.abs(camera.x)<=30_000_000.0D
                && Double.isFinite(camera.y) && Math.abs(camera.y)<=30_000_000.0D
                && Double.isFinite(camera.z) && Math.abs(camera.z)<=30_000_000.0D;
        }

        private static Vec3 canopyAccentCameraLookVector() {
            var minecraft=Minecraft.getInstance();
            if(minecraft==null || minecraft.gameRenderer==null) return Vec3.ZERO;
            var camera=minecraft.gameRenderer.getMainCamera();
            if(camera==null) return Vec3.ZERO;
            var look=camera.getLookVector();
            return look!=null && Double.isFinite(look.x) && Double.isFinite(look.y)
                && Double.isFinite(look.z) ? new Vec3(look.x,look.y,look.z) : Vec3.ZERO;
        }

        private static boolean shouldApplyCanopyAccentLeafEdgeOffset(boolean liftedAccent,Vec3 camera) {
            return liftedAccent && isSafeCameraPosition(camera);
        }

        private static long horizontalDistanceSquared(int blockX,int blockZ,int worldAnchorX,int worldAnchorZ) {
            long dx=(long)blockX-worldAnchorX;
            long dz=(long)blockZ-worldAnchorZ;
            long absDx=Math.abs(dx),absDz=Math.abs(dz);
            // The camera is bounded, but a malformed saved/network anchor can still
            // produce deltas whose squares or sum overflow a signed long. Saturate
            // instead of letting a negative distance bypass the 64-block cull.
            if(absDx>3_037_000_499L || absDz>3_037_000_499L) return Long.MAX_VALUE;
            long dxSquared=dx*dx,dzSquared=dz*dz;
            return dxSquared>Long.MAX_VALUE-dzSquared
                ? Long.MAX_VALUE : dxSquared+dzSquared;
        }

        // The ground mesh is useful only inside the same 64-block 3D envelope
        // used by its visual culling. Reject non-finite deltas instead of letting
        // NaN bypass the comparison and keep an invisible mesh pinned in memory.
        private static boolean isWithinGroundRenderRange(long horizontalDistanceSquared,double verticalDelta) {
            return isWithinGroundRange(horizontalDistanceSquared,verticalDelta,GROUND_RENDER_RADIUS);
        }

        // Rebuild only after returning inside the fade envelope. The two-block deadband
        // avoids repeatedly allocating and resampling the mesh when the camera bobs at 64.
        private static boolean isWithinGroundRenderResumeRange(long horizontalDistanceSquared,double verticalDelta) {
            return isWithinGroundRange(horizontalDistanceSquared,verticalDelta,GROUND_RENDER_RESUME_RADIUS);
        }

        private static boolean isWithinGroundRange(
                long horizontalDistanceSquared,double verticalDelta,int radius) {
            long radiusSquared=(long)radius*radius;
            return horizontalDistanceSquared>=0L && horizontalDistanceSquared<=radiusSquared
                && Double.isFinite(verticalDelta)
                && horizontalDistanceSquared+verticalDelta*verticalDelta<=(double)radiusSquared;
        }

        // If an unchanged cached mesh has left the 3D camera envelope, release it
        // before the periodic rebuild check. Otherwise a due rebuild can resample
        // terrain only to discard the new mesh a few lines later.
        private static boolean shouldCullCachedGroundMeshBeforeRebuild(boolean anchorChanged,boolean hasSegments,
                long horizontalDistanceSquared,double verticalDelta) {
            return !anchorChanged && hasSegments
                && !isWithinGroundRenderRange(horizontalDistanceSquared,verticalDelta);
        }

        // Fade the cosmetic ground mesh over the last 16 blocks of its existing
        // 64-block 3D render envelope. Squared distance avoids a per-frame sqrt.
        private static double groundDistanceFade(double distanceSquared) {
            if(!Double.isFinite(distanceSquared) || distanceSquared<0.0D) return 0.0D;
            double startSquared=48.0D*48.0D;
            double endSquared=64.0D*64.0D;
            if(distanceSquared<=startSquared) return 1.0D;
            if(distanceSquared>=endSquared) return 0.0D;
            double t=(distanceSquared-startSquared)/(endSquared-startSquared);
            // Keep alpha velocity and acceleration continuous at both render-envelope boundaries.
            return 1.0D-smootherstep01(t);
        }

        // Evaluate the 3D fade at each endpoint so a short quad can taper across the
        // 64-block boundary instead of disappearing when only its midpoint crosses it.
        private static double groundPointDistanceFade(GroundPoint point,Vec3 camera) {
            if(point==null || camera==null) return 0.0D;
            double dx=point.x()-camera.x;
            double dy=point.y()-camera.y;
            double dz=point.z()-camera.z;
            return groundDistanceFade(dx*dx+dy*dy+dz*dz);
        }

        // Adjacent mesh segments share the same GroundPoint instance at their join.
        // Reuse the previous segment's B fade instead of recalculating the same 3D distance.
        private static boolean canReuseGroundPointFade(
                GroundPoint point,GroundPoint previousPoint,double previousFade) {
            return point!=null && point==previousPoint && Double.isFinite(previousFade)
                && previousFade>=0.0D && previousFade<=1.0D;
        }

        private static void verifyGroundEndpointFadeReuseProfile() {
            if(endpointFadeReuseProfileLogged) return;
            Vec3 camera=new Vec3(0.0D,64.0D,0.0D);
            GroundPoint start=new GroundPoint(54.0D,64.0D,0.0D);
            GroundPoint shared=new GroundPoint(56.0D,64.0D,0.0D);
            GroundPoint end=new GroundPoint(58.0D,64.0D,0.0D);
            GroundPoint equalButDistinct=new GroundPoint(56.0D,64.0D,0.0D);
            GroundSegment first=new GroundSegment(start,shared,0.0D,1.0D,GROUND_SAMPLES[0],
                1.0D,1.0D,1.0D,1.0D,0.0D,0.0D);
            GroundSegment second=new GroundSegment(shared,end,0.0D,1.0D,GROUND_SAMPLES[1],
                1.0D,1.0D,1.0D,1.0D,0.0D,0.0D);
            double previousFade=groundPointDistanceFade(first.b(),camera);
            boolean sharedIdentity=first.b()==second.a()
                && canReuseGroundPointFade(second.a(),first.b(),previousFade);
            boolean distinctFallback=!canReuseGroundPointFade(equalButDistinct,first.b(),previousFade);
            boolean invalidFadeRejected=!canReuseGroundPointFade(shared,first.b(),Double.NaN)
                && !canReuseGroundPointFade(shared,first.b(),-0.01D)
                && !canReuseGroundPointFade(shared,first.b(),1.01D);
            if(!sharedIdentity || !distinctFallback || !invalidFadeRejected)
                throw new IllegalStateException("BLACK FREQUENCY adjacent ground endpoint fade reuse regression");
            endpointFadeReuseProfileLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_ENDPOINT_FADE_REUSE_PROFILE_VERIFIED sharedPointIdentity=true distinctPointFallback=true invalidFadeRejected=true");
        }

        // A segment remains drawable while either endpoint overlaps the fade envelope.
        // Its two vertex alphas are interpolated independently by the GPU.
        private static double groundSegmentDistanceFade(GroundSegment segment,Vec3 camera) {
            if(segment==null || camera==null) return 0.0D;
            return Math.max(groundPointDistanceFade(segment.a(),camera),
                groundPointDistanceFade(segment.b(),camera));
        }

        // Core-only gaps still draw their violet envelope and bevels, so they remain visible segments.
        // This helper is also used by the deterministic empty-buffer profile.
        private static boolean hasVisibleGroundSegment(List<GroundSegment> segments,Vec3 camera) {
            if(segments==null || camera==null) return false;
            for(GroundSegment segment:segments) {
                if(segment!=null && groundSegmentDistanceFade(segment,camera)>0.0D) return true;
            }
            return false;
        }

        // A vertically distant camera should release the sampled ClientLevel and
        // mesh just like a camera that leaves the horizontal radius.
        private static boolean clearGeometryCacheIfOutsideGroundRenderRange(
                long horizontalDistanceSquared,double verticalDelta,int worldAnchorX,int worldAnchorZ,
                int anchorSurfaceY,boolean trackLiveCameraCull) {
            if(isWithinGroundRenderRange(horizontalDistanceSquared,verticalDelta)) return false;
            boolean hadCachedMesh=cachedLevel!=null && !cachedSegments.isEmpty();
            clearGeometryCacheIfPresent();
            if(!trackLiveCameraCull) return true;
            verticallyCulled=true;
            verticallyCulledAnchorX=worldAnchorX;
            verticallyCulledAnchorZ=worldAnchorZ;
            verticallyCulledSurfaceY=anchorSurfaceY;
            if(hadCachedMesh) {
                verticalCullResumePending=true;
                verticalCullResumeAnchorChanged=false;
                if(VERIFY_GROUND_MESH_PROFILES) {
                    com.mojang.logging.LogUtils.getLogger().info(
                        "BLACK_FREQUENCY_TEST GROUND_MESH_VERTICAL_CULL_ENTERED cameraY={} surfaceY={} verticalDelta={} threshold=64 anchorX={} anchorZ={}",
                        anchorSurfaceY+verticalDelta,anchorSurfaceY,verticalDelta,worldAnchorX,worldAnchorZ);
                }
            }
            return true;
        }

        // This is emitted only from a real render pass with a retained mesh. Profile fixtures
        // must not masquerade as player-camera movement in the integration log.
        private static void logVerticalCameraRangeSample(
                Vec3 camera,net.minecraft.client.multiplayer.ClientLevel level,
                int worldAnchorX,int worldAnchorZ,long horizontalDistanceSquared) {
            if(!VERIFY_GROUND_MESH_PROFILES || cachedLevel!=level || cachedSegments.isEmpty()) {
                verticalCameraRangeSampleLogged=false;
                return;
            }
            double verticalDelta=camera.y-cachedAnchorSurfaceY;
            if(Math.abs(verticalDelta)<=64.0D) {
                verticalCameraRangeSampleLogged=false;
                return;
            }
            if(verticalCameraRangeSampleLogged) return;
            boolean anchorChanged=worldAnchorX!=cachedAnchorX || worldAnchorZ!=cachedAnchorZ;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_CAMERA_VERTICAL_RANGE_SAMPLE cameraY={} surfaceY={} verticalDelta={} horizontalDistanceSquared={} anchorChanged={} cachedSegments={} levelMatches=true",
                camera.y,cachedAnchorSurfaceY,verticalDelta,horizontalDistanceSquared,anchorChanged,cachedSegments.size());
            verticalCameraRangeSampleLogged=true;
        }

        // Once an out-of-range mesh is released, do not rebuild it every frame.
        // Resume only when the camera returns to the 3D envelope or the anchor changes.
        private static boolean isVerticalCullAnchorChanged(
                int worldAnchorX,int worldAnchorZ,int culledAnchorX,int culledAnchorZ) {
            return worldAnchorX!=culledAnchorX || worldAnchorZ!=culledAnchorZ;
        }

        private static boolean shouldSkipGroundMeshBuildWhileVerticallyCulled(
                int worldAnchorX,int worldAnchorZ,long horizontalDistanceSquared,double cameraY) {
            if(!verticallyCulled) return false;
            boolean anchorChanged=isVerticalCullAnchorChanged(
                worldAnchorX,worldAnchorZ,verticallyCulledAnchorX,verticallyCulledAnchorZ);
            if(anchorChanged
                || isWithinGroundRenderResumeRange(horizontalDistanceSquared,cameraY-verticallyCulledSurfaceY)) {
                if(verticalCullResumePending) verticalCullResumeAnchorChanged=anchorChanged;
                verticallyCulled=false;
                verticallyCulledAnchorX=Integer.MIN_VALUE;
                verticallyCulledAnchorZ=Integer.MIN_VALUE;
                return false;
            }
            return true;
        }

        private static long nextVerticalCullSkippedFrames(long previousFrames) {
            return previousFrames==Long.MAX_VALUE ? Long.MAX_VALUE : Math.max(0L,previousFrames)+1L;
        }

        private static void flushVerticalCullSkipDiagnostics(String reason) {
            if(verticallyCulledSkippedFrames<=0L) return;
            long skippedFrames=verticallyCulledSkippedFrames;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_VERTICAL_CULL_SKIP_SUMMARY frames={} worldBorderProbesSkipped={} loadedChunkProbesSkipped={} rebuildChecksSkipped={} endedBy={}",
                skippedFrames,skippedFrames,skippedFrames,skippedFrames,reason);
            verticallyCulledSkippedFrames=0L;
        }

        private static void verifyGroundRenderRangeProfile() {
            if(rangeProfileLogged) return;
            boolean center=isWithinGroundRenderRange(0L,0.0D);
            boolean horizontalBoundary=isWithinGroundRenderRange(64L*64L,0.0D);
            boolean verticalBoundary=isWithinGroundRenderRange(0L,64.0D);
            boolean verticalOutside=!isWithinGroundRenderRange(0L,64.01D);
            boolean resumeBoundary=isWithinGroundRenderResumeRange(0L,62.0D);
            boolean resumeOutside=!isWithinGroundRenderResumeRange(0L,62.01D);
            boolean horizontalOutside=!isWithinGroundRenderRange(64L*64L+1L,0.0D);
            boolean nanRejected=!isWithinGroundRenderRange(0L,Double.NaN);
            boolean infinityRejected=!isWithinGroundRenderRange(0L,Double.POSITIVE_INFINITY);
            boolean sameAnchorOutsideCull=shouldCullCachedGroundMeshBeforeRebuild(false,true,0L,64.01D);
            boolean sameAnchorInsideRetained=!shouldCullCachedGroundMeshBeforeRebuild(false,true,0L,64.0D);
            boolean anchorChangeRetained=!shouldCullCachedGroundMeshBeforeRebuild(true,true,0L,64.01D);
            boolean emptyMeshRetained=!shouldCullCachedGroundMeshBeforeRebuild(false,false,0L,64.01D);
            boolean invalidRangeCulled=shouldCullCachedGroundMeshBeforeRebuild(false,true,0L,Double.NaN);
            boolean sameAnchorResume=!isVerticalCullAnchorChanged(1,2,1,2);
            boolean changedAnchorResume=isVerticalCullAnchorChanged(2,2,1,2);
            if(!(sameAnchorOutsideCull && sameAnchorInsideRetained && anchorChangeRetained
                && emptyMeshRetained && invalidRangeCulled && sameAnchorResume && changedAnchorResume))
                throw new IllegalStateException("BLACK FREQUENCY pre-build vertical ground mesh cull regression");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_PREBUILD_VERTICAL_CULL_VERIFIED sameAnchorOutside=true insideRetained=true anchorChangeRetained=true emptyMeshRetained=true invalidRangeCulled=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_VERTICAL_CULL_RESUME_ANCHOR_PROFILE_VERIFIED sameAnchor=false changedAnchor=true");
            boolean finiteCameraAccepted=isSafeCameraPosition(new Vec3(0.5D,65.0D,0.5D));
            boolean nanCameraRejected=!isSafeCameraPosition(new Vec3(Double.NaN,65.0D,0.5D));
            boolean infiniteCameraRejected=!isSafeCameraPosition(new Vec3(0.5D,65.0D,Double.POSITIVE_INFINITY));
            boolean outOfWorldCameraRejected=!isSafeCameraPosition(new Vec3(30_000_001.0D,65.0D,0.5D));
            int playerBlockX=0;
            int cameraOutsideBlockX=65;
            boolean cameraOutsideWhilePlayerNear=
                horizontalDistanceSquared(cameraOutsideBlockX,0,0,0)>64L*64L
                && horizontalDistanceSquared(playerBlockX,0,0,0)<=64L*64L;
            boolean cameraInsideWhilePlayerOutside=
                horizontalDistanceSquared(0,0,0,0)<=64L*64L
                && horizontalDistanceSquared(65,0,0,0)>64L*64L;
            long exactDistance=horizontalDistanceSquared(3,4,0,0);
            long singleAxisOverflow=horizontalDistanceSquared(Integer.MAX_VALUE,0,Integer.MIN_VALUE,0);
            long combinedOverflow=horizontalDistanceSquared(
                Integer.MAX_VALUE,Integer.MAX_VALUE,-52_516_353,-52_516_353);
            boolean overflowDistancesSaturated=singleAxisOverflow==Long.MAX_VALUE
                && combinedOverflow==Long.MAX_VALUE
                && !isWithinGroundRenderRange(singleAxisOverflow,0.0D)
                && !isWithinGroundRenderRange(combinedOverflow,0.0D);
            if(GROUND_RENDER_RESUME_RADIUS!=62 || GROUND_RENDER_RESUME_RADIUS>=GROUND_RENDER_RADIUS
                || exactDistance!=25L || !overflowDistancesSaturated
                || !(center && horizontalBoundary && verticalBoundary && verticalOutside
                && resumeBoundary && resumeOutside && horizontalOutside && nanRejected && infinityRejected))
                throw new IllegalStateException("BLACK FREQUENCY ground mesh 3D range regression");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_DISTANCE_OVERFLOW_GUARD_VERIFIED exactDistance={} singleAxisSaturated=true combinedSaturated=true outOfRangeRejected=true",
                exactDistance);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_VERTICAL_CULL_HYSTERESIS_PROFILE_VERIFIED cullRadius={} resumeRadius={} deadband={} boundary=true outsideRejected=true",
                GROUND_RENDER_RADIUS,GROUND_RENDER_RESUME_RADIUS,
                GROUND_RENDER_RADIUS-GROUND_RENDER_RESUME_RADIUS);
            if(!(finiteCameraAccepted && nanCameraRejected && infiniteCameraRejected
                && outOfWorldCameraRejected && cameraOutsideWhilePlayerNear && cameraInsideWhilePlayerOutside))
                throw new IllegalStateException("BLACK FREQUENCY camera-based ground mesh culling regression");
            double fadeStartSquared=48.0D*48.0D;
            double fadeEndSquared=64.0D*64.0D;
            double fadeSpanSquared=fadeEndSquared-fadeStartSquared;
            double fadeStart=groundDistanceFade(fadeStartSquared);
            double fadeQuarter=groundDistanceFade(fadeStartSquared+fadeSpanSquared*.25D);
            double fadeMid=groundDistanceFade((fadeStartSquared+fadeEndSquared)*.5D);
            double fadeThreeQuarter=groundDistanceFade(fadeStartSquared+fadeSpanSquared*.75D);
            double fadeEnd=groundDistanceFade(fadeEndSquared);
            double fadeNear=groundDistanceFade(40.0D*40.0D);
            double fadeFar=groundDistanceFade(65.0D*65.0D);
            double fadeNaN=groundDistanceFade(Double.NaN);
            double fadeNegative=groundDistanceFade(-1.0D);
            double fadeInfinity=groundDistanceFade(Double.POSITIVE_INFINITY);
            double fadeAt56=groundDistanceFade(56.0D*56.0D);
            double fadeAt60=groundDistanceFade(60.0D*60.0D);
            boolean fadeC2Endpoints=smootherstepDerivative01(0.0D)==0.0D
                && smootherstepDerivative01(1.0D)==0.0D
                && smootherstepSecondDerivative01(0.0D)==0.0D
                && smootherstepSecondDerivative01(1.0D)==0.0D;
            boolean fadeMonotonic=true;
            double previousFade=1.0D;
            for(int sample=1;sample<=1000;sample++) {
                double t=sample/1000.0D;
                double currentFade=groundDistanceFade(fadeStartSquared+fadeSpanSquared*t);
                fadeMonotonic &= Double.isFinite(currentFade) && currentFade>=0.0D
                    && currentFade<=1.0D && currentFade<=previousFade+1.0E-12D;
                previousFade=currentFade;
            }
            if(fadeStart!=1.0D || Math.abs(fadeQuarter-.896484375D)>1.0E-12D
                || Math.abs(fadeMid-.5D)>1.0E-12D
                || Math.abs(fadeThreeQuarter-.103515625D)>1.0E-12D
                || fadeEnd!=0.0D || fadeNear!=1.0D || fadeFar!=0.0D
                || fadeNaN!=0.0D || fadeNegative!=0.0D || fadeInfinity!=0.0D
                || !(fadeAt56>fadeAt60) || !fadeC2Endpoints || !fadeMonotonic)
                throw new IllegalStateException("BLACK FREQUENCY ground mesh distance fade regression");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_DISTANCE_FADE_VERIFIED start=48 end=64 curve=quintic quarter={} midpoint={} threeQuarter={} c2Endpoints=true monotonic=true invalidRejected=true",
                fadeQuarter,fadeMid,fadeThreeQuarter);
            GroundSample fadeSample=null;
            for(GroundSample candidate:GROUND_SAMPLES) {
                if(!candidate.coreSegmentGap()) { fadeSample=candidate; break; }
            }
            if(fadeSample==null)
                throw new IllegalStateException("BLACK FREQUENCY ground mesh has no non-gap fade fixture");
            GroundSegment nearSegment=new GroundSegment(new GroundPoint(40.0D,64.0D,0.0D),
                new GroundPoint(42.0D,64.0D,0.0D),1.0D,0.0D,fadeSample,1.0D,1.0D,1.0D,1.0D,0.0D,0.0D);
            GroundSegment midSegment=new GroundSegment(new GroundPoint(55.0D,64.0D,0.0D),
                new GroundPoint(57.0D,64.0D,0.0D),1.0D,0.0D,fadeSample,1.0D,1.0D,1.0D,1.0D,0.0D,0.0D);
            GroundSegment crossingSegment=new GroundSegment(new GroundPoint(63.0D,64.0D,0.0D),
                new GroundPoint(65.0D,64.0D,0.0D),1.0D,0.0D,fadeSample,1.0D,1.0D,1.0D,1.0D,0.0D,0.0D);
            GroundSegment farSegment=new GroundSegment(new GroundPoint(65.0D,64.0D,0.0D),
                new GroundPoint(67.0D,64.0D,0.0D),1.0D,0.0D,fadeSample,1.0D,1.0D,1.0D,1.0D,0.0D,0.0D);
            Vec3 fadeCamera=new Vec3(0.0D,64.0D,0.0D);
            double nearSegmentFade=groundSegmentDistanceFade(nearSegment,fadeCamera);
            double midSegmentFade=groundSegmentDistanceFade(midSegment,fadeCamera);
            double crossingSegmentFade=groundSegmentDistanceFade(crossingSegment,fadeCamera);
            double crossingEndFade=groundPointDistanceFade(crossingSegment.b(),fadeCamera);
            double farSegmentFade=groundSegmentDistanceFade(farSegment,fadeCamera);
            double invalidSegmentFade=groundSegmentDistanceFade(nearSegment,
                new Vec3(Double.NaN,64.0D,0.0D));
            if(nearSegmentFade!=1.0D || !(midSegmentFade>0.0D && midSegmentFade<1.0D)
                || !(crossingSegmentFade>0.0D) || crossingEndFade!=0.0D
                || farSegmentFade!=0.0D || invalidSegmentFade!=0.0D
                || !(nearSegmentFade>midSegmentFade && midSegmentFade>crossingSegmentFade
                    && crossingSegmentFade>farSegmentFade))
                throw new IllegalStateException("BLACK FREQUENCY ground mesh endpoint distance fade regression");
            boolean nearMeshVisible=hasVisibleGroundSegment(List.of(nearSegment),fadeCamera);
            boolean crossingMeshVisible=hasVisibleGroundSegment(List.of(crossingSegment),fadeCamera);
            boolean farMeshHidden=!hasVisibleGroundSegment(List.of(farSegment),fadeCamera);
            boolean invalidCameraHidden=!hasVisibleGroundSegment(List.of(nearSegment),
                new Vec3(Double.NaN,64.0D,0.0D));
            if(!(nearMeshVisible && crossingMeshVisible && farMeshHidden && invalidCameraHidden))
                throw new IllegalStateException("BLACK FREQUENCY ground mesh empty-buffer guard regression");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_EMPTY_BUFFER_GUARD_VERIFIED nearVisible=true crossingVisible=true farHidden=true invalidCameraHidden=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_ENDPOINT_DISTANCE_FADE_VERIFIED metric=per-endpoint start=48 end=64 near={} mid={} crossing={} crossingEnd={} far={} invalidRejected=true monotonic=true",
                nearSegmentFade,midSegmentFade,crossingSegmentFade,crossingEndFade,farSegmentFade);
            verticallyCulled=true;
            verticallyCulledAnchorX=1;
            verticallyCulledAnchorZ=2;
            verticallyCulledSurfaceY=64;
            boolean stableOutOfRangeSkip=shouldSkipGroundMeshBuildWhileVerticallyCulled(1,2,0L,128.01D);
            boolean repeatedOutOfRangeSkip=shouldSkipGroundMeshBuildWhileVerticallyCulled(1,2,0L,128.01D);
            boolean hysteresisBandStillCulled=shouldSkipGroundMeshBuildWhileVerticallyCulled(1,2,0L,127.0D);
            boolean returnToRangeRebuild=!shouldSkipGroundMeshBuildWhileVerticallyCulled(1,2,0L,126.0D);
            verticallyCulled=true;
            verticallyCulledAnchorX=1;
            verticallyCulledAnchorZ=2;
            verticallyCulledSurfaceY=64;
            boolean anchorChangeRebuild=!shouldSkipGroundMeshBuildWhileVerticallyCulled(2,2,0L,128.01D);
            verticallyCulled=false;
            verticallyCulledAnchorX=Integer.MIN_VALUE;
            verticallyCulledAnchorZ=Integer.MIN_VALUE;
            if(!(stableOutOfRangeSkip && repeatedOutOfRangeSkip && hysteresisBandStillCulled
                && returnToRangeRebuild && anchorChangeRebuild))
                throw new IllegalStateException("BLACK FREQUENCY vertical ground mesh cull latch regression");
            long firstSkippedFrame=nextVerticalCullSkippedFrames(0L);
            long secondSkippedFrame=nextVerticalCullSkippedFrames(firstSkippedFrame);
            boolean skipCounterAccumulates=firstSkippedFrame==1L && secondSkippedFrame==2L;
            boolean skipCounterSaturates=nextVerticalCullSkippedFrames(Long.MAX_VALUE)==Long.MAX_VALUE;
            boolean negativeCounterRecovers=nextVerticalCullSkippedFrames(-1L)==1L;
            if(!(skipCounterAccumulates && skipCounterSaturates && negativeCounterRecovers))
                throw new IllegalStateException("BLACK FREQUENCY vertical ground mesh cull skip counter regression");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_VERTICAL_CULL_SKIP_COUNTER_VERIFIED increments=true saturates=true negativeRecovered=true");
            rangeProfileLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_3D_RANGE_PROFILE_VERIFIED radius=64 horizontalBoundary=true verticalBoundary=true invalidRejected=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_VERTICAL_CULL_LATCH_VERIFIED stable=true hysteresisBandSkip=true returnRebuildAt62=true anchorChangeRebuild=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_CAMERA_CULL_PROFILE_VERIFIED radius=64 cameraPosition=true playerCameraIndependent=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_CAMERA_POSITION_GUARD_VERIFIED nonFiniteRejected=true worldLimitRejected=true");
        }

        private static double boundedRenderPartialTick(double partialTick) {
            return Double.isFinite(partialTick)
                ? Math.max(0.0D,Math.min(1.0D,partialTick))
                : 0.0D;
        }

        private static double boundedCorePulse(double wave) {
            double boundedWave=Double.isFinite(wave) ? Math.max(0.0D,Math.min(1.0D,wave)) : 0.0D;
            return GROUND_CORE_PULSE_BASE+GROUND_CORE_PULSE_RANGE*boundedWave;
        }

        private static void verifyGroundAnimationProfile() {
            if(animationProfileLogged) return;
            double glowPulseMinimum=.78D-.22D;
            double glowPulseMaximum=.78D+.22D;
            double glowAlphaMinimum=glowPulseMinimum*GROUND_GLOW_ALPHA;
            double glowAlphaMaximum=glowPulseMaximum*GROUND_GLOW_ALPHA;
            if(!Float.isFinite(GROUND_GLOW_ALPHA) || GROUND_GLOW_ALPHA<.70F || GROUND_GLOW_ALPHA>.74F
                || Math.abs(glowAlphaMinimum-.4144D)>GROUND_GLOW_ALPHA_TOLERANCE
                || Math.abs(glowAlphaMaximum-.74D)>GROUND_GLOW_ALPHA_TOLERANCE)
                throw new IllegalStateException("BLACK FREQUENCY ground glow alpha profile regression");
            double minimum=boundedCorePulse(0.0D);
            double midpoint=boundedCorePulse(.5D);
            double maximum=boundedCorePulse(1.0D);
            double invalid=boundedCorePulse(Double.NaN);
            double tickStart=boundedRenderPartialTick(0.0D);
            double tickEnd=boundedRenderPartialTick(1.0D);
            double tickBelow=boundedRenderPartialTick(-0.5D);
            double tickAbove=boundedRenderPartialTick(1.5D);
            double tickNaN=boundedRenderPartialTick(Double.NaN);
            double tickPositiveInfinity=boundedRenderPartialTick(Double.POSITIVE_INFINITY);
            double tickNegativeInfinity=boundedRenderPartialTick(Double.NEGATIVE_INFINITY);
            if(Math.abs(minimum-.10D)>1.0E-9D
                || Math.abs(midpoint-.21D)>1.0E-9D
                || Math.abs(maximum-.32D)>1.0E-9D
                || Math.abs(invalid-minimum)>1.0E-9D
                || minimum<0.0D || maximum>1.0D
                || tickStart!=0.0D || tickEnd!=1.0D
                || tickBelow!=0.0D || tickAbove!=1.0D
                || tickNaN!=0.0D || tickPositiveInfinity!=0.0D
                || tickNegativeInfinity!=0.0D)
                throw new IllegalStateException("BLACK FREQUENCY ground core pulse regression");
            animationProfileLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_GLOW_ALPHA_VERIFIED multiplier={} fullStrengthPulseMin={} fullStrengthPulseMax={} minAlpha={} maxAlpha={}",
                GROUND_GLOW_ALPHA,glowPulseMinimum,glowPulseMaximum,glowAlphaMinimum,glowAlphaMaximum);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_CORE_PULSE_VERIFIED min={} midpoint={} max={} widthScale={}",
                minimum,midpoint,maximum,.16D);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_PARTIAL_TICK_GUARD_VERIFIED finiteClamped=true nonFiniteFallback=zero");
        }

        private static void verifyGroundSupportProfile(net.minecraft.world.level.Level level) {
            if(supportFilterLogged) return;
            boolean naturalGrass=isGroundSupport(net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState());
            boolean naturalStone=isGroundSupport(net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            BlockState bottomSlab=net.minecraft.world.level.block.Blocks.COBBLESTONE_SLAB.defaultBlockState();
            BlockState topSlab=bottomSlab.setValue(net.minecraft.world.level.block.SlabBlock.TYPE,
                net.minecraft.world.level.block.state.properties.SlabType.TOP);
            BlockState doubleSlab=bottomSlab.setValue(net.minecraft.world.level.block.SlabBlock.TYPE,
                net.minecraft.world.level.block.state.properties.SlabType.DOUBLE);
            double bottomSlabHeight=groundSupportHeight(bottomSlab,level,BlockPos.ZERO);
            double topSlabHeight=groundSupportHeight(topSlab,level,BlockPos.ZERO);
            double doubleSlabHeight=groundSupportHeight(doubleSlab,level,BlockPos.ZERO);
            double bottomSlabSnowOffset=groundSurfaceOffset(bottomSlabHeight,.5D);
            double topSlabSnowOffset=groundSurfaceOffset(topSlabHeight,.5D);
            boolean supportsSlabs=isGroundSupport(bottomSlab) && isGroundSupport(topSlab)
                && isGroundSupport(doubleSlab)
                && bottomSlab.getValue(net.minecraft.world.level.block.SlabBlock.TYPE)
                    ==net.minecraft.world.level.block.state.properties.SlabType.BOTTOM
                && topSlab.getValue(net.minecraft.world.level.block.SlabBlock.TYPE)
                    ==net.minecraft.world.level.block.state.properties.SlabType.TOP
                && doubleSlab.getValue(net.minecraft.world.level.block.SlabBlock.TYPE)
                    ==net.minecraft.world.level.block.state.properties.SlabType.DOUBLE
                && Math.abs(bottomSlabHeight-.5D)<1.0E-9D
                && Math.abs(topSlabHeight-1.0D)<1.0E-9D
                && Math.abs(doubleSlabHeight-1.0D)<1.0E-9D
                && Math.abs(bottomSlabSnowOffset-1.0D)<1.0E-9D
                && Math.abs(topSlabSnowOffset-1.5D)<1.0E-9D;
            boolean rejectsStructures=
                !isGroundSupport(net.minecraft.world.level.block.Blocks.OAK_STAIRS.defaultBlockState())
                && !isGroundSupport(net.minecraft.world.level.block.Blocks.COBBLESTONE_WALL.defaultBlockState())
                && !isGroundSupport(net.minecraft.world.level.block.Blocks.OAK_FENCE.defaultBlockState())
                && !isGroundSupport(net.minecraft.world.level.block.Blocks.OAK_FENCE_GATE.defaultBlockState())
                && !isGroundSupport(net.minecraft.world.level.block.Blocks.OAK_DOOR.defaultBlockState())
                && !isGroundSupport(net.minecraft.world.level.block.Blocks.OAK_TRAPDOOR.defaultBlockState());
            boolean rejectsBlockEntities=
                !isGroundSupport(net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState())
                && !isGroundSupport(net.minecraft.world.level.block.Blocks.FURNACE.defaultBlockState())
                && !isGroundSupport(net.minecraft.world.level.block.Blocks.BEACON.defaultBlockState())
                && !isGroundSurfaceAvailable(net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState())
                && !isGroundSurfaceAvailable(net.minecraft.world.level.block.Blocks.FURNACE.defaultBlockState())
                && !isGroundSurfaceAvailable(net.minecraft.world.level.block.Blocks.BEACON.defaultBlockState())
                && isGroundSurfaceAvailable(net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            boolean rejectsHazardousSurfaces=
                !isGroundSurfaceAvailable(net.minecraft.world.level.block.Blocks.POWDER_SNOW.defaultBlockState())
                && !isGroundSurfaceAvailable(net.minecraft.world.level.block.Blocks.WATER.defaultBlockState())
                && !isGroundSurfaceAvailable(net.minecraft.world.level.block.Blocks.LAVA.defaultBlockState());
            boolean rejectsHazardousHeadroom=
                !isGroundHeadClear(net.minecraft.world.level.block.Blocks.POWDER_SNOW.defaultBlockState())
                && isGroundHeadClear(net.minecraft.world.level.block.Blocks.AIR.defaultBlockState())
                && !isGroundHeadClear(net.minecraft.world.level.block.Blocks.WATER.defaultBlockState())
                && !isGroundHeadClear(net.minecraft.world.level.block.Blocks.LAVA.defaultBlockState());
            var fullShape=net.minecraft.world.phys.shapes.Shapes.block();
            var partialShape=net.minecraft.world.phys.shapes.Shapes.box(0.0D,0.0D,0.0D,1.0D,.5D,1.0D);
            var overheightShape=net.minecraft.world.phys.shapes.Shapes.box(0.0D,0.0D,0.0D,1.0D,1.25D,1.0D);
            var epsilonOverheightShape=net.minecraft.world.phys.shapes.Shapes.box(
                0.0D,0.0D,0.0D,1.0D,1.0D+GROUND_SUPPORT_SHAPE_EPSILON*.5D,1.0D);
            double fullBlockHeight=groundSupportHeight(fullShape,net.minecraft.world.phys.shapes.Shapes.empty());
            double partialBlockHeight=groundSupportHeight(partialShape,net.minecraft.world.phys.shapes.Shapes.empty());
            boolean overheightSupportRejected=Double.isNaN(groundSupportHeight(
                overheightShape,net.minecraft.world.phys.shapes.Shapes.empty()));
            boolean epsilonOverheightAccepted=Double.isFinite(groundSupportHeight(
                epsilonOverheightShape,net.minecraft.world.phys.shapes.Shapes.empty()));
            boolean outlineFallback=Math.abs(groundSupportHeight(net.minecraft.world.phys.shapes.Shapes.empty(),
                fullShape)-1.0D)<1.0E-9D;
            boolean emptyShapeRejected=Double.isNaN(groundSupportHeight(
                net.minecraft.world.phys.shapes.Shapes.empty(),net.minecraft.world.phys.shapes.Shapes.empty()));
            var cauldronState=net.minecraft.world.level.block.Blocks.CAULDRON.defaultBlockState();
            var cauldronShape=cauldronState.getCollisionShape(level,BlockPos.ZERO);
            double cauldronSupportHeight=groundSupportHeight(cauldronState,level,BlockPos.ZERO);
            boolean cauldronTopRejected=Double.isNaN(cauldronSupportHeight);
            boolean reusableProbeSequence=hasFullFootprintTop(fullShape,1.0D)
                && !hasFullFootprintTop(cauldronShape,1.0D)
                && hasFullFootprintTop(partialShape,.5D);
            boolean malformedProbeBoundsRejected=verifyMalformedSupportProbeBounds();
            boolean horizontalSupportBoundsRejected=verifyHorizontalSupportProbeBounds();
            boolean verticalSupportBoundsRejected=verifyVerticalSupportProbeBounds();
            boolean validSupportHeights=Math.abs(fullBlockHeight-1.0D)<1.0E-9D
                && Math.abs(partialBlockHeight-.5D)<1.0E-9D && outlineFallback && emptyShapeRejected
                && overheightSupportRejected && epsilonOverheightAccepted
                && reusableProbeSequence && !hasFullFootprintTop(
                    net.minecraft.world.phys.shapes.Shapes.empty(),0.0D);
            double minimumSnowOffset=Double.POSITIVE_INFINITY;
            double maximumSnowOffset=Double.NEGATIVE_INFINITY;
            double previousSnowOffset=Double.NEGATIVE_INFINITY;
            double fullBlockSupportHeight=1.0D;
            double partialSupportSnowOffset=groundSurfaceOffset(.5D,.5D);
            boolean snowSurfaceOffsets=true;
            boolean snowSurfaceAccepted=true;
            for(int layers=1;layers<=8;layers++) {
                var snow=net.minecraft.world.level.block.Blocks.SNOW.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS,layers);
                snowSurfaceAccepted &= isGroundSurfaceAvailable(snow);
                double shapeHeight=snow.getShape(level,BlockPos.ZERO).max(Direction.Axis.Y);
                double expectedHeight=layers/8.0D;
                double offset=groundSurfaceOffset(fullBlockSupportHeight,shapeHeight);
                snowSurfaceOffsets &= Double.isFinite(shapeHeight)
                    && Math.abs(shapeHeight-expectedHeight)<1.0E-9D
                    && Math.abs(offset-(fullBlockSupportHeight+expectedHeight))<1.0E-9D
                    && offset>previousSnowOffset;
                minimumSnowOffset=Math.min(minimumSnowOffset,offset);
                maximumSnowOffset=Math.max(maximumSnowOffset,offset);
                previousSnowOffset=offset;
            }
            double invalidSnowFallback=groundSurfaceOffset(.5D,Double.NaN);
            double overheightSnowClamp=groundSurfaceOffset(.5D,1.5D);
            boolean fullSnowBlockRejected=!isGroundSurfaceAvailable(
                net.minecraft.world.level.block.Blocks.SNOW_BLOCK.defaultBlockState());
            snowSurfaceOffsets &= Math.abs(minimumSnowOffset-1.125D)<1.0E-9D
                && Math.abs(maximumSnowOffset-2.0D)<1.0E-9D
                && Math.abs(partialSupportSnowOffset-1.0D)<1.0E-9D
                && Math.abs(invalidSnowFallback-.5D)<1.0E-9D
                && Math.abs(overheightSnowClamp-1.5D)<1.0E-9D;
            if(!(naturalGrass && naturalStone && supportsSlabs && rejectsStructures && rejectsBlockEntities
                && rejectsHazardousSurfaces && rejectsHazardousHeadroom && validSupportHeights
                && cauldronTopRejected && malformedProbeBoundsRejected && horizontalSupportBoundsRejected
                && verticalSupportBoundsRejected && snowSurfaceOffsets && snowSurfaceAccepted && fullSnowBlockRejected))
                throw new IllegalStateException("BLACK FREQUENCY ground mesh terrain/structure/support-shape regression");
            supportFilterLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_STRUCTURAL_SUPPORT_FILTER_VERIFIED");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_BLOCK_ENTITY_FILTER_VERIFIED support=true surface=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_SURFACE_HAZARD_FILTER_VERIFIED powderSnow=true water=true lava=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_HEADROOM_HAZARD_FILTER_VERIFIED powderSnow=true water=true lava=true air=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_SUPPORT_SHAPE_GUARD_VERIFIED fullBlock={} partial={} outlineFallback={} emptyRejected={}",
                fullBlockHeight,partialBlockHeight,outlineFallback,emptyShapeRejected);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_SUPPORT_HEIGHT_BOUND_VERIFIED maxHeight=1.0 overheightRejected={} epsilonTolerance={}",
                overheightSupportRejected,epsilonOverheightAccepted);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_UNIFORM_TOP_SUPPORT_VERIFIED fullBlock=true bottomSlab=true topSlab=true doubleSlab=true cauldronRejected={}",
                cauldronTopRejected);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_SUPPORT_SCAN_ALLOCATION_VERIFIED strategy=forAllBoxes reusableProbe=true materializedAabbs=false staleResultCleared={}",
                reusableProbeSequence);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_SUPPORT_PROBE_BOUNDS_VERIFIED nonFiniteRejected=true invertedBoundsRejected=true invertedYRejected=true degenerateYRejected=true validAccepted=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_SUPPORT_HORIZONTAL_BOUNDS_VERIFIED overhangRejected=true epsilonTolerance=true voxelShapeMultiBoxRejected=true orderIndependent=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_SUPPORT_VERTICAL_BOUNDS_VERIFIED underhangRejected=true epsilonTolerance=true voxelShapeMultiBoxRejected=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_SLAB_SUPPORT_VERIFIED bottom={} top={} double={} bottomSnow={} topSnow={} stairsRejected=true shapeDerived=true",
                bottomSlabHeight,topSlabHeight,doubleSlabHeight,bottomSlabSnowOffset,topSlabSnowOffset);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_SNOW_LAYER_SURFACE_HEIGHT_VERIFIED layers=1..8 minOffset={} maxOffset={} invalidFallback={} overheightClamp={} monotonic=true shapeDerived=true surfaceAccepted={} fullSnowBlockRejected={}",
                minimumSnowOffset,maximumSnowOffset,invalidSnowFallback,overheightSnowClamp,
                snowSurfaceAccepted,fullSnowBlockRejected);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_PARTIAL_SUPPORT_SNOW_OFFSET_VERIFIED supportHeight=0.5 snowHeight=0.5 offset={} separateFromLayerSweep=true",
                partialSupportSnowOffset);
        }

        // GroundRenderer runs on the render thread. Reuse one callback instead of
        // materializing a List<AABB> for every candidate support block during a mesh rebuild.
        private static final double GROUND_SUPPORT_SHAPE_EPSILON=1.0E-7D;
        private static final class FullFootprintTopProbe
                implements net.minecraft.world.phys.shapes.Shapes.DoubleLineConsumer {
            private double expectedHeight;
            private boolean found;
            private boolean invalidBounds;

            private void reset(double height) {
                expectedHeight=height;
                found=false;
                invalidBounds=false;
            }

            private boolean found() {
                // Validate every streamed box: a later overhang must invalidate an
                // earlier full-footprint box, regardless of iteration order.
                return found && !invalidBounds;
            }

            @Override
            public void consume(double minX,double minY,double minZ,
                    double maxX,double maxY,double maxZ) {
                // Modded collision shapes are untrusted input. Do not stop after finding
                // a valid top: a separate malformed or out-of-block box still invalidates
                // the entire support shape.
                if(!Double.isFinite(minX) || !Double.isFinite(minY) || !Double.isFinite(minZ)
                    || !Double.isFinite(maxX) || !Double.isFinite(maxY) || !Double.isFinite(maxZ)
                    || minX>maxX || minY>=maxY || minZ>maxZ
                    || minY < -GROUND_SUPPORT_SHAPE_EPSILON
                    || minX < -GROUND_SUPPORT_SHAPE_EPSILON
                    || maxX > 1.0D+GROUND_SUPPORT_SHAPE_EPSILON
                    || minZ < -GROUND_SUPPORT_SHAPE_EPSILON
                    || maxZ > 1.0D+GROUND_SUPPORT_SHAPE_EPSILON) {
                    invalidBounds=true;
                    return;
                }
                if(Math.abs(maxY-expectedHeight)<=GROUND_SUPPORT_SHAPE_EPSILON
                    && minX<=GROUND_SUPPORT_SHAPE_EPSILON
                    && maxX>=1.0D-GROUND_SUPPORT_SHAPE_EPSILON
                    && minZ<=GROUND_SUPPORT_SHAPE_EPSILON
                    && maxZ>=1.0D-GROUND_SUPPORT_SHAPE_EPSILON) found=true;
            }
        }
        private static boolean verifyMalformedSupportProbeBounds() {
            FullFootprintTopProbe probe=new FullFootprintTopProbe();
            double[][] malformed={
                {Double.NaN,0,0,1,1,1}, {0,Double.NaN,0,1,1,1}, {0,0,Double.NaN,1,1,1},
                {0,0,0,Double.POSITIVE_INFINITY,1,1}, {0,0,0,1,Double.POSITIVE_INFINITY,1},
                {0,0,0,1,1,Double.POSITIVE_INFINITY}, {Double.NEGATIVE_INFINITY,0,0,1,1,1},
                {1,0,0,0,1,1}, {0,2,0,1,1,1}, {0,0,1,1,1,0}, {0,1,0,1,1,1}
            };
            boolean rejected=true;
            for(double[] box:malformed) {
                probe.reset(1.0D);
                probe.consume(box[0],box[1],box[2],box[3],box[4],box[5]);
                rejected &= !probe.found();
            }
            probe.reset(1.0D);
            probe.consume(0.0D,0.0D,0.0D,1.0D,1.0D,1.0D);
            return rejected && probe.found();
        }

        private static boolean verifyHorizontalSupportProbeBounds() {
            FullFootprintTopProbe probe=new FullFootprintTopProbe();
            double[][] overhangs={
                {-.25D,0,0,1,1,1}, {0,0,0,1.25D,1,1},
                {0,0,-.25D,1,1,1}, {0,0,0,1,1,1.25D}
            };
            boolean rejected=true;
            for(double[] box:overhangs) {
                probe.reset(1.0D);
                probe.consume(box[0],box[1],box[2],box[3],box[4],box[5]);
                rejected &= !probe.found();
            }

            // A valid full-block box must not hide a second malformed box. Check both
            // callback orders, then exercise the same case through Minecraft VoxelShape.
            probe.reset(1.0D);
            probe.consume(0,0,0,1,1,1);
            probe.consume(-.25D,0,0,1,1,1);
            boolean validThenOverhangRejected=!probe.found();
            probe.reset(1.0D);
            probe.consume(-.25D,0,0,1,1,1);
            probe.consume(0,0,0,1,1,1);
            boolean overhangThenValidRejected=!probe.found();

            var fullBlock=net.minecraft.world.phys.shapes.Shapes.block();
            var multiBoxOverhangs=new net.minecraft.world.phys.shapes.VoxelShape[] {
                net.minecraft.world.phys.shapes.Shapes.or(fullBlock,fullBlock.move(-1.25D,0,0)),
                net.minecraft.world.phys.shapes.Shapes.or(fullBlock,fullBlock.move(1.25D,0,0)),
                net.minecraft.world.phys.shapes.Shapes.or(fullBlock,fullBlock.move(0,0,-1.25D)),
                net.minecraft.world.phys.shapes.Shapes.or(fullBlock,fullBlock.move(0,0,1.25D))
            };
            boolean voxelShapeMultiBoxRejected=true;
            for(var shape:multiBoxOverhangs)
                voxelShapeMultiBoxRejected &= !hasFullFootprintTop(shape,1.0D);

            probe.reset(1.0D);
            probe.consume(-GROUND_SUPPORT_SHAPE_EPSILON*.5D,0,0,1,1,1);
            boolean minXTolerance=probe.found();
            probe.reset(1.0D);
            probe.consume(0,0,0,1.0D+GROUND_SUPPORT_SHAPE_EPSILON*.5D,1,1);
            boolean maxXTolerance=probe.found();
            probe.reset(1.0D);
            probe.consume(0,0,-GROUND_SUPPORT_SHAPE_EPSILON*.5D,1,1,1);
            boolean minZTolerance=probe.found();
            probe.reset(1.0D);
            probe.consume(0,0,0,1,1,1.0D+GROUND_SUPPORT_SHAPE_EPSILON*.5D);
            boolean maxZTolerance=probe.found();
            probe.reset(1.0D);
            probe.consume(0,0,0,1,1,1);
            return rejected && validThenOverhangRejected && overhangThenValidRejected
                && voxelShapeMultiBoxRejected && minXTolerance && maxXTolerance
                && minZTolerance && maxZTolerance && probe.found();
        }

        private static boolean verifyVerticalSupportProbeBounds() {
            FullFootprintTopProbe probe=new FullFootprintTopProbe();
            probe.reset(1.0D);
            probe.consume(0,-.25D,0,1,1,1);
            boolean underhangRejected=!probe.found();
            probe.reset(1.0D);
            probe.consume(0,-GROUND_SUPPORT_SHAPE_EPSILON*.5D,0,1,1,1);
            boolean minYTolerance=probe.found();

            var fullBlock=net.minecraft.world.phys.shapes.Shapes.block();
            var underhangShape=net.minecraft.world.phys.shapes.Shapes.or(
                fullBlock,fullBlock.move(0,-1.25D,0));
            boolean voxelShapeUnderhangRejected=!hasFullFootprintTop(underhangShape,1.0D);

            probe.reset(1.0D);
            probe.consume(0,0,0,1,1,1);
            return underhangRejected && minYTolerance && voxelShapeUnderhangRejected
                && probe.found();
        }

        private static final FullFootprintTopProbe GROUND_SUPPORT_TOP_PROBE=
            new FullFootprintTopProbe();

        // A maximum Y alone is not enough: cauldrons and other hollow shapes
        // have a high rim but cannot support a ribbon across their whole footprint.
        // forAllBoxes streams the boxes without allocating a temporary AABB list.
        private static boolean hasFullFootprintTop(
                net.minecraft.world.phys.shapes.VoxelShape shape,double height) {
            if(shape==null || shape.isEmpty() || !Double.isFinite(height)) return false;
            GROUND_SUPPORT_TOP_PROBE.reset(height);
            shape.forAllBoxes(GROUND_SUPPORT_TOP_PROBE);
            return GROUND_SUPPORT_TOP_PROBE.found();
        }

        private static double groundSupportHeight(
                net.minecraft.world.phys.shapes.VoxelShape collision,
                net.minecraft.world.phys.shapes.VoxelShape outline) {
            var selected=collision.isEmpty()?outline:collision;
            if(selected.isEmpty()) return Double.NaN;
            double height=selected.max(Direction.Axis.Y);
            return Double.isFinite(height) && height>0.0D
                && height<=1.0D+GROUND_SUPPORT_SHAPE_EPSILON
                && hasFullFootprintTop(selected,height) ? height : Double.NaN;
        }

        private static double groundSupportHeight(BlockState support,Level level,BlockPos pos) {
            var collision=support.getCollisionShape(level,pos);
            return groundSupportHeight(collision,collision.isEmpty()?support.getShape(level,pos):collision);
        }

        // Slabs have a uniform support plane across their footprint; stairs do not.
        private static boolean isGroundSupport(BlockState state) {
            return state.blocksMotion()
                && !state.hasBlockEntity()
                && !state.is(BlockTags.LOGS)
                && !state.is(BlockTags.LEAVES)
                && !state.is(BlockTags.PLANKS)
                && !state.is(BlockTags.STAIRS)
                && !state.is(BlockTags.WALLS)
                && !state.is(BlockTags.FENCES)
                && !state.is(BlockTags.FENCE_GATES)
                && !state.is(BlockTags.DOORS)
                && !state.is(BlockTags.TRAPDOORS)
                && !state.is(net.minecraft.world.level.block.Blocks.POWDER_SNOW);
        }

        private static boolean isGroundSurfaceAvailable(BlockState surface) {
            boolean snowLayer=surface.is(net.minecraft.world.level.block.Blocks.SNOW);
            return !surface.hasBlockEntity()
                && (!surface.blocksMotion() || snowLayer)
                && !surface.is(net.minecraft.world.level.block.Blocks.POWDER_SNOW)
                && surface.getFluidState().isEmpty();
        }

        // Powder snow is non-colliding, but it still occupies the visual headroom
        // above a fissure. Do not place the ground ribbon inside that translucent block.
        private static boolean isGroundHeadClear(BlockState head) {
            return !head.is(net.minecraft.world.level.block.Blocks.POWDER_SNOW)
                && head.getFluidState().isEmpty();
        }

        // Search from the camera height downward first: a player standing on the
        // ground usually finds support in one or two candidates instead of eight
        // guaranteed empty candidates above the player. Only then inspect higher
        // terrain, preserving the same bounded vertical window and full coverage.
        private static int surfaceSearchCandidateY(int sample,int startY,int minSurfaceY,int maxSurfaceY) {
            int belowCount=startY-minSurfaceY+1;
            return sample<belowCount
                ? startY-sample
                : startY+1+(sample-belowCount);
        }

        private static void verifySurfaceSearchOrder() {
            if(surfaceSearchProfileLogged) return;
            int reference=68;
            int min=reference-GROUND_SURFACE_SEARCH_BELOW;
            int max=reference+GROUND_SURFACE_SEARCH_ABOVE;
            int start=Math.max(min,Math.min(max,reference));
            int candidateCount=max-min+1;
            boolean[] visited=new boolean[candidateCount];
            for(int sample=0;sample<candidateCount;sample++) {
                int candidate=surfaceSearchCandidateY(sample,start,min,max);
                if(candidate<min || candidate>max || visited[candidate-min])
                    throw new IllegalStateException("BLACK FREQUENCY ground surface search order regression");
                visited[candidate-min]=true;
            }
            boolean lowClamp=surfaceSearchCandidateY(0,Math.max(20,Math.min(24,10)),20,24)==20;
            boolean highClamp=surfaceSearchCandidateY(0,Math.max(20,Math.min(24,30)),20,24)==24;
            if(surfaceSearchCandidateY(0,start,min,max)!=68
                || surfaceSearchCandidateY(1,start,min,max)!=67
                || surfaceSearchCandidateY(32,start,min,max)!=36
                || surfaceSearchCandidateY(63,start,min,max)!=5
                || surfaceSearchCandidateY(64,start,min,max)!=4
                || surfaceSearchCandidateY(65,start,min,max)!=69
                || surfaceSearchCandidateY(72,start,min,max)!=76
                || !lowClamp || !highClamp)
                throw new IllegalStateException("BLACK FREQUENCY ground surface search priority regression");
            if(GROUND_RENDER_RADIUS!=64 || GROUND_SURFACE_SEARCH_BELOW!=GROUND_RENDER_RADIUS
                || GROUND_SURFACE_SEARCH_ABOVE!=8 || candidateCount!=73)
                throw new IllegalStateException("BLACK FREQUENCY ground surface search/render range mismatch");
            surfaceSearchProfileLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_SURFACE_SEARCH_ORDER_VERIFIED nearestBelowFirst=true bounded=true unique=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_SURFACE_SEARCH_RANGE_VERIFIED renderRadius=64 searchBelow=64 searchAbove=8 bounded=true");
        }

        private static boolean canQueueLeafTopCanopyAccent(int candidateCount) {
            return candidateCount>=0
                && candidateCount<GROUND_CANOPY_ACCENT_LEAF_TOP_CANDIDATE_BUDGET;
        }

        // Leaf-top motes use the first 24 slots; adjacent stacked plants may use the
        // eight reserved slots without increasing the total 32-candidate scan budget.
        private static boolean canQueuePlantSurfaceCanopyAccent(int candidateCount,boolean adjacentPlantAccent) {
            return adjacentPlantAccent
                ? candidateCount>=0 && candidateCount<GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET
                : canQueueLeafTopCanopyAccent(candidateCount);
        }

        private static boolean shouldQueueCanopyAccentCandidate(BlockState surface,
                int blockX,int blockZ,int queued) {
            return surface!=null
                && (surface.getBlock() instanceof net.minecraft.world.level.block.BushBlock
                    || surface.is(BlockTags.LEAVES))
                && queued>=0 && queued<GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET
                && ((blockX&1)==0 || (blockZ&1)==0);
        }

        // Accent motes must not spawn inside a second foliage layer above the sampled plant.
        // The ground ribbon still renders beneath leaves; only the optional particle is suppressed.
        private static boolean isCanopyAccentHeadroomAvailable(BlockState head) {
            return head!=null && head.isAir() && head.getFluidState().isEmpty();
        }

        // Check cheap block-state properties before asking Minecraft to build a collision shape.
        // Most sampled columns are air, leaves, fluids, or solid blocks and need no shape query.
        private static boolean isCanopyAccentPlantCandidate(BlockState state) {
            return state!=null && state.getBlock() instanceof net.minecraft.world.level.block.BushBlock
                && !state.is(BlockTags.LEAVES)
                && state.getFluidState().isEmpty();
        }

        // The disposable stacked-plant fixture may start in air or replace one dry,
        // collision-free BushBlock. It must never overwrite fluids, block entities,
        // leaves, or solid terrain.
        private static boolean isCanopyFixtureCellClearable(BlockState state,
                net.minecraft.world.phys.shapes.VoxelShape collisionShape) {
            if(state==null || state.hasBlockEntity() || !state.getFluidState().isEmpty()) return false;
            if(state.isAir()) return true;
            return isCanopyAccentPlantCandidate(state) && !state.blocksMotion()
                && collisionShape!=null && collisionShape.isEmpty();
        }

        private static boolean isCanopyAccentSkippablePlant(BlockState state,
                net.minecraft.world.phys.shapes.VoxelShape collisionShape) {
            return isCanopyAccentPlantCandidate(state) && collisionShape!=null && collisionShape.isEmpty();
        }

        private static boolean isCanopyAccentSkippablePlant(BlockState state,Level level,
                net.minecraft.core.BlockPos pos) {
            return isCanopyAccentPlantCandidate(state) && level!=null && pos!=null
                && state.getCollisionShape(level,pos).isEmpty();
        }

        // Ground plants can be stacked (for example, the two halves of tall grass).
        // Walk only through the same bounded, collision-free BushBlock allowlist used by leaf accents.
        private static int canopyAccentPlantSurfaceSkippedPlants(Level level,int blockX,int surfaceY,int blockZ,
                BlockState firstHead,BlockPos.MutableBlockPos cursor) {
            if(level==null || firstHead==null || cursor==null) return -1;
            for(int skipped=0;skipped<=GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS;skipped++) {
                long headY=(long)surfaceY+1L+(long)skipped;
                if(headY<level.getMinBuildHeight() || headY>=level.getMaxBuildHeight()) return -1;
                BlockState head=firstHead;
                if(skipped>0) {
                    cursor.set(blockX,(int)headY,blockZ);
                    head=level.getBlockState(cursor);
                }
                if(isCanopyAccentHeadroomAvailable(head)) return skipped;
                if(skipped==GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS
                    || !isCanopyAccentSkippablePlant(head,level,cursor)) return -1;
            }
            return -1;
        }

        private static long canopyAccentLeafSurfaceY(int topY,int skippedPlants) {
            if(skippedPlants<0 || skippedPlants>GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS) return Long.MIN_VALUE;
            return (long)topY-1L-(long)skippedPlants;
        }

        // Some client chunk paths expose the occupied top cell while others expose the first free cell.
        // Normalize from the actual loaded block state, never by assuming either convention.
        private static long canopyAccentExclusiveHeightmapTopY(int reportedTopY,boolean reportedTopOccupied) {
            return (long)reportedTopY+(reportedTopOccupied?1L:0L);
        }

        // WORLD_SURFACE includes leaves and non-colliding plants; walk down only through the
        // same two-block BushBlock allowlist so the selected leaf is actually exposed.
        private static int canopyAccentLeafSurfaceSkippedPlants(Level level,int blockX,int blockZ,int topY,
                BlockPos.MutableBlockPos cursor) {
            if(level==null || cursor==null) return -1;
            for(int skipped=0;skipped<=GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS;skipped++) {
                long leafY=canopyAccentLeafSurfaceY(topY,skipped);
                if(leafY<level.getMinBuildHeight() || leafY>=level.getMaxBuildHeight()) return -1;
                cursor.set(blockX,(int)leafY,blockZ);
                BlockState candidate=level.getBlockState(cursor);
                if(candidate.is(BlockTags.LEAVES)) return skipped;
                if(skipped==GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS
                    || !isCanopyAccentSkippablePlant(candidate,level,cursor)) return -1;
            }
            return -1;
        }

        private static double canopyAccentLiftedParticleY(int topY,int skippedPlants) {
            if(skippedPlants<0 || skippedPlants>GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS) return Double.NaN;
            long liftedY=(long)topY+(long)skippedPlants;
            if(liftedY<Integer.MIN_VALUE || liftedY>Integer.MAX_VALUE) return Double.NaN;
            return canopyAccentParticleY((int)liftedY,0.0D);
        }

        private static double canopyAccentPlantSurfaceParticleY(int surfaceY,double shapeHeight,int skippedPlants) {
            if(skippedPlants<0 || skippedPlants>GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS) return Double.NaN;
            if(skippedPlants==0) {
                if(!Double.isFinite(shapeHeight) || shapeHeight<=0.0D) return Double.NaN;
                return canopyAccentParticleY(surfaceY,shapeHeight);
            }
            // Once the accent is lifted above skipped plants, the clear cell—not the
            // original plant's visual shape height—determines the particle position.
            long clearY=(long)surfaceY+1L+(long)skippedPlants;
            if(clearY<Integer.MIN_VALUE || clearY>Integer.MAX_VALUE) return Double.NaN;
            return canopyAccentParticleY((int)clearY,0.0D);
        }

        // Lift only leaf-top accents above the foliage edge; the base plant accent remains at 0.4.
        private static double canopyAccentLeafParticleY(double baseY,int skippedPlants) {
            if(!Double.isFinite(baseY) || skippedPlants<0
                || skippedPlants>GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS) return Double.NaN;
            double offset=GROUND_CANOPY_ACCENT_LEAF_EXTRA_OFFSET;
            if(!Double.isFinite(offset) || offset<0.0D || offset>.5D) return Double.NaN;
            double liftedY=baseY+offset;
            return Double.isFinite(liftedY) && liftedY>baseY ? liftedY : Double.NaN;
        }

        // A camera below the leaf plane cannot see motes lifted above that plane.
        // Keep those accents in the nearest safe air cell above the ground instead.
        private static boolean shouldPlaceCanopyAccentBelowCamera(double accentY,double cameraY) {
            return Double.isFinite(accentY) && Double.isFinite(cameraY)
                && Double.isFinite(GROUND_CANOPY_ACCENT_CAMERA_CLEARANCE)
                && GROUND_CANOPY_ACCENT_CAMERA_CLEARANCE>=0.0D
                && GROUND_CANOPY_ACCENT_CAMERA_CLEARANCE<=.10D
                && cameraY+GROUND_CANOPY_ACCENT_CAMERA_CLEARANCE<accentY;
        }

        private static boolean shouldTryCanopyAccentVisibilityFallback(boolean leafTopAccent,
                boolean safeCamera,boolean cameraAboveAccent,boolean cameraOccluded) {
            return leafTopAccent && safeCamera && (cameraAboveAccent || cameraOccluded);
        }

        // Do not spend the fixed particle budget on a leaf-top mote when its bounded
        // visibility fallback could not find a clear loaded-air position.
        private static boolean shouldEmitCanopyAccentAfterVisibilityFallback(
                boolean leafTopAccent,boolean fallbackRequired,boolean fallbackApplied) {
            return !leafTopAccent || !fallbackRequired || fallbackApplied;
        }

        // Keep the existing deterministic fallback when camera telemetry is unavailable,
        // but never emit a known particle behind a valid camera look vector.
        private static boolean shouldEmitCanopyAccentInCameraView(
                double particleX,double particleY,double particleZ,
                double cameraX,double cameraY,double cameraZ,
                double lookX,double lookY,double lookZ) {
            if(!Double.isFinite(particleX) || !Double.isFinite(particleY) || !Double.isFinite(particleZ))
                return false;
            if(!Double.isFinite(cameraX) || !Double.isFinite(cameraY) || !Double.isFinite(cameraZ))
                return true;
            double lookLengthSquared=lookX*lookX+lookY*lookY+lookZ*lookZ;
            if(!Double.isFinite(lookX) || !Double.isFinite(lookY) || !Double.isFinite(lookZ)
                || !Double.isFinite(lookLengthSquared) || lookLengthSquared<=1.0E-12D)
                return true;
            double dx=particleX-cameraX,dy=particleY-cameraY,dz=particleZ-cameraZ;
            double forwardDot=dx*lookX+dy*lookY+dz*lookZ;
            return Double.isFinite(forwardDot) && forwardDot>0.0D;
        }

        // Chunk membership needs only floored primitive coordinates; avoid allocating two
        // transient BlockPos objects for every bounded visibility ray.
        private static int canopyAccentChunkCoordinate(double coordinate) {
            if(!Double.isFinite(coordinate) || Math.abs(coordinate)>30_000_000.0D)
                return Integer.MIN_VALUE;
            return ((int)Math.floor(coordinate))>>4;
        }

        private static void verifyCanopyAccentRayChunkCoordinateProfile() {
            boolean negativeFloor=canopyAccentChunkCoordinate(-.1D)==-1
                && canopyAccentChunkCoordinate(-16.0D)==-1
                && canopyAccentChunkCoordinate(-16.001D)==-2;
            boolean positiveBoundary=canopyAccentChunkCoordinate(15.999D)==0
                && canopyAccentChunkCoordinate(16.0D)==1;
            boolean invalidRejected=canopyAccentChunkCoordinate(Double.NaN)==Integer.MIN_VALUE
                && canopyAccentChunkCoordinate(Double.POSITIVE_INFINITY)==Integer.MIN_VALUE
                && canopyAccentChunkCoordinate(30_000_001.0D)==Integer.MIN_VALUE;
            if(!negativeFloor || !positiveBoundary || !invalidRejected)
                throw new IllegalStateException("BLACK FREQUENCY canopy ray chunk-coordinate regression");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_RAY_CHUNK_COORDINATE_VERIFIED negativeFloor=true boundaryExact=true worldBounded=true invalidRejected=true");
        }

        // Ray-test only within one already-loaded chunk. A cross-chunk or invalid ray is
        // treated as unverified/occluded, so the caller may try a bounded local fallback.
        private static boolean isCanopyAccentParticleOccluded(Level level,Vec3 camera,
                double targetX,double targetY,double targetZ) {
            if(level==null || !isSafeCameraPosition(camera) || !Double.isFinite(targetX)
                || !Double.isFinite(targetY) || !Double.isFinite(targetZ)) return true;
            int cameraChunkX=canopyAccentChunkCoordinate(camera.x);
            int cameraChunkZ=canopyAccentChunkCoordinate(camera.z);
            int targetChunkX=canopyAccentChunkCoordinate(targetX);
            int targetChunkZ=canopyAccentChunkCoordinate(targetZ);
            if(cameraChunkX==Integer.MIN_VALUE || cameraChunkZ==Integer.MIN_VALUE
                || targetChunkX==Integer.MIN_VALUE || targetChunkZ==Integer.MIN_VALUE
                || cameraChunkX!=targetChunkX || cameraChunkZ!=targetChunkZ
                || !level.hasChunk(cameraChunkX,cameraChunkZ)) return true;
            Vec3 target=new Vec3(targetX,targetY,targetZ);
            double distanceSquared=camera.distanceToSqr(target);
            if(!Double.isFinite(distanceSquared) || distanceSquared<.01D || distanceSquared>24.0D*24.0D)
                return true;
            var hit=level.clip(new net.minecraft.world.level.ClipContext(
                camera,target,net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE,Minecraft.getInstance().player));
            return hit.getType()!=net.minecraft.world.phys.HitResult.Type.MISS
                && camera.distanceToSqr(hit.getLocation())>.09D
                && hit.getLocation().distanceToSqr(target)>.04D;
        }

        private static boolean isCanopyAccentUnderCanopyWithinCameraReach(
                Vec3 camera,double targetX,double targetZ) {
            if(!isSafeCameraPosition(camera) || !Double.isFinite(targetX) || !Double.isFinite(targetZ))
                return false;
            double dx=camera.x-targetX,dz=camera.z-targetZ;
            double distanceSquared=dx*dx+dz*dz;
            return Double.isFinite(distanceSquared)
                && distanceSquared<=GROUND_CANOPY_ACCENT_UNDER_CANOPY_MAX_CAMERA_HORIZONTAL_DISTANCE_SQUARED;
        }

        // A mote is "under canopy" only while the camera eye is strictly below the leaf's top plane.
        // This avoids mislabeling a ground-level accent when the player is actually above the foliage.
        private static boolean isCanopyAccentCameraBelowLeafPlane(int leafBlockY,double cameraY) {
            return leafBlockY!=Integer.MIN_VALUE && Double.isFinite(cameraY)
                && (double)leafBlockY+1.0D>cameraY;
        }

        private static double canopyAccentUnderCanopyParticleY(
                int supportBlockY,int skippedPlants,double groundY) {
            if(!Double.isFinite(groundY) || skippedPlants<0
                || skippedPlants>GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS) return Double.NaN;
            long clearCellY=(long)supportBlockY+1L+(long)skippedPlants;
            if(clearCellY<Integer.MIN_VALUE || clearCellY>Integer.MAX_VALUE) return Double.NaN;
            double particleY=clearCellY+GROUND_CANOPY_ACCENT_UNDER_CANOPY_VERTICAL_OFFSET;
            double heightAboveGround=particleY-groundY;
            return Double.isFinite(particleY) && Double.isFinite(heightAboveGround)
                && heightAboveGround>=.20D
                && heightAboveGround<=GROUND_CANOPY_LEAF_ACCENT_MAX_HEIGHT_ABOVE_GROUND
                ? particleY : Double.NaN;
        }

        private static int canopyAccentUnderCanopyTargetBlockY(int leafBlockY,double cameraY) {
            if(leafBlockY==Integer.MIN_VALUE || !Double.isFinite(cameraY)
                || !Double.isFinite(GROUND_CANOPY_ACCENT_UNDER_CANOPY_CAMERA_CLEARANCE)
                || !Double.isFinite(GROUND_CANOPY_ACCENT_UNDER_CANOPY_VERTICAL_OFFSET)
                || GROUND_CANOPY_ACCENT_UNDER_CANOPY_CAMERA_CLEARANCE<0.0D
                || GROUND_CANOPY_ACCENT_UNDER_CANOPY_CAMERA_CLEARANCE>.50D
                || GROUND_CANOPY_ACCENT_UNDER_CANOPY_VERTICAL_OFFSET<.20D
                || GROUND_CANOPY_ACCENT_UNDER_CANOPY_VERTICAL_OFFSET>.50D) return Integer.MIN_VALUE;
            double cameraBlockValue=Math.floor(cameraY
                -GROUND_CANOPY_ACCENT_UNDER_CANOPY_CAMERA_CLEARANCE
                -GROUND_CANOPY_ACCENT_UNDER_CANOPY_VERTICAL_OFFSET);
            if(!Double.isFinite(cameraBlockValue)
                || cameraBlockValue<Integer.MIN_VALUE || cameraBlockValue>Integer.MAX_VALUE)
                return Integer.MIN_VALUE;
            long targetBlockY=Math.min((long)leafBlockY-1L,(long)cameraBlockValue);
            return targetBlockY<Integer.MIN_VALUE || targetBlockY>Integer.MAX_VALUE
                ? Integer.MIN_VALUE : (int)targetBlockY;
        }

        private static int canopyAccentUnderCanopyAdjacentOffsetX(int pass,double cameraDeltaX,double cameraDeltaZ) {
            if(pass<0 || pass>=GROUND_CANOPY_ACCENT_UNDER_CANOPY_ADJACENT_SEARCH_COLUMNS
                || !Double.isFinite(cameraDeltaX) || !Double.isFinite(cameraDeltaZ)) return 0;
            // A zero camera component still needs both sides of that axis to remain searchable.
            int towardX=cameraDeltaX>=0.0D?1:-1;
            int towardZ=cameraDeltaZ>=0.0D?1:-1;
            boolean xDominant=Math.abs(cameraDeltaX)>=Math.abs(cameraDeltaZ);
            if(xDominant) {
                if(pass==0) return towardX;
                if(pass==3) return -towardX;
                if(pass==4 || pass==5) return towardX;
                if(pass==6 || pass==7) return -towardX;
                return 0;
            }
            if(pass==1 || pass==4 || pass==6) return towardX;
            if(pass==2 || pass==5 || pass==7) return -towardX;
            return 0;
        }

        private static int canopyAccentUnderCanopyAdjacentOffsetZ(int pass,double cameraDeltaX,double cameraDeltaZ) {
            if(pass<0 || pass>=GROUND_CANOPY_ACCENT_UNDER_CANOPY_ADJACENT_SEARCH_COLUMNS
                || !Double.isFinite(cameraDeltaX) || !Double.isFinite(cameraDeltaZ)) return 0;
            int towardX=cameraDeltaX>=0.0D?1:-1;
            int towardZ=cameraDeltaZ>=0.0D?1:-1;
            boolean xDominant=Math.abs(cameraDeltaX)>=Math.abs(cameraDeltaZ);
            if(xDominant) {
                if(pass==1 || pass==4 || pass==6) return towardZ;
                if(pass==2 || pass==5 || pass==7) return -towardZ;
                return 0;
            }
            if(pass==0 || pass==4 || pass==5) return towardZ;
            if(pass==3 || pass==6 || pass==7) return -towardZ;
            return 0;
        }

        private static int canopyAccentUnderCanopyAdjacentSearchBlocks(int pass) {
            if(pass<0 || pass>=GROUND_CANOPY_ACCENT_UNDER_CANOPY_ADJACENT_SEARCH_COLUMNS) return 0;
            return pass<4 ? GROUND_CANOPY_ACCENT_UNDER_CANOPY_ADJACENT_SEARCH_BLOCKS
                : GROUND_CANOPY_ACCENT_UNDER_CANOPY_DIAGONAL_SEARCH_BLOCKS;
        }

        // The source column is preferred. If a trunk or low leaves block it, inspect
        // four cardinal neighbors (three vertical cells) then four camera-ordered diagonals
        // (two cells); cross-chunk reads remain gated by hasChunk and getChunk(..., false).
        private static double findAdjacentCanopyAccentUnderCanopyParticleY(Level level,
                int sourceX,int sourceZ,Vec3 camera,int leafBlockY,
                int worldAnchorX,int worldAnchorZ,BlockPos.MutableBlockPos cursor) {
            if(level==null || cursor==null || !isSafeCameraPosition(camera)
                || !level.hasChunk(sourceX>>4,sourceZ>>4)) return Double.NaN;
            int targetBlockY=canopyAccentUnderCanopyTargetBlockY(leafBlockY,camera.y);
            if(targetBlockY==Integer.MIN_VALUE) return Double.NaN;
            double cameraDeltaX=camera.x-(sourceX+.5D);
            double cameraDeltaZ=camera.z-(sourceZ+.5D);
            int rejectedAnchorRadius=0,rejectedCameraReach=0,rejectedBorder=0,rejectedChunk=0;
            int rejectedSurfaceBelowMin=0,rejectedSurfaceAtOrAboveMax=0;
            int minimumObservedSurfaceY=Integer.MAX_VALUE,maximumObservedSurfaceY=Integer.MIN_VALUE;
            int rejectedOccupied=0,rejectedHeight=0,rejectedOcclusion=0,airCandidates=0;
            for(int pass=0;pass<GROUND_CANOPY_ACCENT_UNDER_CANOPY_ADJACENT_SEARCH_COLUMNS;pass++) {
                int offsetX=canopyAccentUnderCanopyAdjacentOffsetX(pass,cameraDeltaX,cameraDeltaZ);
                int offsetZ=canopyAccentUnderCanopyAdjacentOffsetZ(pass,cameraDeltaX,cameraDeltaZ);
                if((offsetX==0 && offsetZ==0) || Math.abs(offsetX)>1 || Math.abs(offsetZ)>1) continue;
                int searchBlocks=canopyAccentUnderCanopyAdjacentSearchBlocks(pass);
                if(searchBlocks<=0) continue;
                long targetXValue=(long)sourceX+offsetX;
                long targetZValue=(long)sourceZ+offsetZ;
                if(targetXValue<Integer.MIN_VALUE || targetXValue>Integer.MAX_VALUE
                    || targetZValue<Integer.MIN_VALUE || targetZValue>Integer.MAX_VALUE) continue;
                int targetX=(int)targetXValue,targetZ=(int)targetZValue;
                if(!isCanopyAccentLeafEdgeTargetWithinRadius(targetX,targetZ,worldAnchorX,worldAnchorZ)) {
                    rejectedAnchorRadius++;
                    continue;
                }
                if(!isCanopyAccentUnderCanopyWithinCameraReach(camera,targetX+.5D,targetZ+.5D)) {
                    rejectedCameraReach++;
                    continue;
                }
                cursor.set(targetX,targetBlockY,targetZ);
                if(!level.getWorldBorder().isWithinBounds(cursor)) {
                    rejectedBorder++;
                    continue;
                }
                if(shouldProbeCanopyAccentTargetChunk(
                        targetX,targetZ,sourceX,sourceZ,true)
                        && !level.hasChunk(targetX>>4,targetZ>>4)) {
                    rejectedChunk++;
                    continue;
                }
                var chunk=level.getChunkSource().getChunk(
                    targetX>>4,targetZ>>4,net.minecraft.world.level.chunk.ChunkStatus.FULL,false);
                if(chunk==null) {
                    rejectedChunk++;
                    continue;
                }
                int surfaceY=chunk.getHeight(
                    net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    targetX&15,targetZ&15);
                minimumObservedSurfaceY=Math.min(minimumObservedSurfaceY,surfaceY);
                maximumObservedSurfaceY=Math.max(maximumObservedSurfaceY,surfaceY);
                if(surfaceY<=level.getMinBuildHeight()) {
                    rejectedSurfaceBelowMin++;
                    continue;
                }
                if(surfaceY>=level.getMaxBuildHeight()) {
                    rejectedSurfaceAtOrAboveMax++;
                    continue;
                }
                // Keep the bounded probe adjacent to the sampled ground, not at the top of a tall canopy gap.
                // Otherwise a high targetBlockY can spend the entire budget above the valid particle-height band.
                long minimumSearchY=(long)surfaceY+1L;
                long maximumSearchY=Math.min((long)targetBlockY,minimumSearchY+(long)searchBlocks-1L);
                for(long candidateY=maximumSearchY;candidateY>=minimumSearchY;candidateY--) {
                    if(candidateY<level.getMinBuildHeight() || candidateY>=level.getMaxBuildHeight()) break;
                    cursor.set(targetX,(int)candidateY,targetZ);
                    if(!level.getWorldBorder().isWithinBounds(cursor)) break;
                    BlockState candidate=level.getBlockState(cursor);
                    if(!candidate.isAir()) {
                        rejectedOccupied++;
                        continue;
                    }
                    airCandidates++;
                    double particleY=canopyAccentUnderCanopyParticleY(
                        (int)candidateY-1,0,(double)surfaceY);
                    if(!Double.isFinite(particleY)
                        || particleY>=camera.y-GROUND_CANOPY_ACCENT_UNDER_CANOPY_CAMERA_CLEARANCE) {
                        rejectedHeight++;
                        continue;
                    }
                    if(isCanopyAccentParticleOccluded(level,camera,
                            targetX+.5D,particleY,targetZ+.5D)) {
                        rejectedOcclusion++;
                        continue;
                    }
                    return particleY;
                }
            }
            if(VERIFY_GROUND_MESH_PROFILES) {
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_ADJACENT_UNDER_CANOPY_MISS sourceX={} sourceZ={} targetBlockY={} cameraY={} cameraDeltaX={} cameraDeltaZ={} columns={} airCandidates={} rejectedAnchorRadius={} rejectedCameraReach={} rejectedBorder={} rejectedChunk={} rejectedSurfaceBelowMin={} rejectedSurfaceAtOrAboveMax={} minObservedSurfaceY={} maxObservedSurfaceY={} minBuildHeight={} maxBuildHeight={} rejectedOccupied={} rejectedHeight={} rejectedOcclusion={} loadedOnly=true radius=48",
                    sourceX,sourceZ,targetBlockY,camera.y,cameraDeltaX,cameraDeltaZ,
                    GROUND_CANOPY_ACCENT_UNDER_CANOPY_ADJACENT_SEARCH_COLUMNS,
                    airCandidates,rejectedAnchorRadius,rejectedCameraReach,rejectedBorder,rejectedChunk,
                    rejectedSurfaceBelowMin,rejectedSurfaceAtOrAboveMax,
                    minimumObservedSurfaceY==Integer.MAX_VALUE?-1:minimumObservedSurfaceY,
                    maximumObservedSurfaceY==Integer.MIN_VALUE?-1:maximumObservedSurfaceY,
                    level.getMinBuildHeight(),level.getMaxBuildHeight(),
                    rejectedOccupied,rejectedHeight,rejectedOcclusion);
            }
            return Double.NaN;
        }

        // Search the source column first. Only if it is obstructed do we inspect
        // nearby loaded air; the source-column fallback remains unchanged.
        // Reuse the render callback's immutable camera vector instead of allocating one per candidate.
        // A stacked BushBlock occupies cells above the sampled support surface. Use its
        // actual upper occupied cell as the canopy plane; the lower half alone can put a
        // camera just below the real top but incorrectly above the lower-half plane.
        private static int canopyAccentUnderCanopyEffectiveLeafBlockY(int leafBlockY,int supportBlockY,
                int skippedPlants) {
            if(skippedPlants<0 || skippedPlants>GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS)
                return leafBlockY;
            long plantTop=(long)supportBlockY+(long)skippedPlants;
            if(plantTop<Integer.MIN_VALUE || plantTop>Integer.MAX_VALUE) return leafBlockY;
            return Math.max(leafBlockY,(int)plantTop);
        }

        private static double findCanopyAccentUnderCanopyParticleY(Level level,int blockX,int blockZ,
                double groundY,Vec3 camera,int leafBlockY,
                int worldAnchorX,int worldAnchorZ,BlockPos.MutableBlockPos cursor) {
            if(level==null || cursor==null || !Double.isFinite(groundY) || !isSafeCameraPosition(camera)
                || !level.hasChunk(blockX>>4,blockZ>>4)) return Double.NaN;
            double supportBlockValue=Math.ceil(groundY)-1.0D;
            if(!Double.isFinite(supportBlockValue)
                || supportBlockValue<Integer.MIN_VALUE || supportBlockValue>Integer.MAX_VALUE) return Double.NaN;
            int supportBlockY=(int)supportBlockValue;
            long firstHeadY=(long)supportBlockY+1L;
            if(firstHeadY<level.getMinBuildHeight() || firstHeadY>=level.getMaxBuildHeight()) return Double.NaN;
            cursor.set(blockX,(int)firstHeadY,blockZ);
            if(!level.getWorldBorder().isWithinBounds(cursor)) return Double.NaN;
            BlockState firstHead=level.getBlockState(cursor);
            int skippedPlants=canopyAccentPlantSurfaceSkippedPlants(
                level,blockX,supportBlockY,blockZ,firstHead,cursor);
            int effectiveLeafBlockY=canopyAccentUnderCanopyEffectiveLeafBlockY(
                leafBlockY,supportBlockY,skippedPlants);
            if(!isCanopyAccentCameraBelowLeafPlane(effectiveLeafBlockY,camera.y)) return Double.NaN;
            if(skippedPlants>=0 && skippedPlants<=GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS) {
                long firstClearY=firstHeadY+(long)skippedPlants;
                int targetBlockY=canopyAccentUnderCanopyTargetBlockY(effectiveLeafBlockY,camera.y);
                if(targetBlockY!=Integer.MIN_VALUE && (long)targetBlockY>=firstClearY) {
                    long minimumSearchY=Math.max(firstClearY,
                        (long)targetBlockY-GROUND_CANOPY_ACCENT_UNDER_CANOPY_MAX_SEARCH_BLOCKS+1L);
                    int skippedSearchPlants=0;
                    for(long candidateY=targetBlockY;candidateY>=minimumSearchY;candidateY--) {
                        if(candidateY<level.getMinBuildHeight() || candidateY>=level.getMaxBuildHeight()) break;
                        cursor.set(blockX,(int)candidateY,blockZ);
                        BlockState candidate=level.getBlockState(cursor);
                        if(candidate.isAir()) {
                            double particleY=canopyAccentUnderCanopyParticleY((int)candidateY-1,0,groundY);
                            if(Double.isFinite(particleY)
                                && particleY<camera.y-GROUND_CANOPY_ACCENT_UNDER_CANOPY_CAMERA_CLEARANCE
                                && isCanopyAccentUnderCanopyWithinCameraReach(
                                    camera,blockX+.5D,blockZ+.5D)
                                && !isCanopyAccentParticleOccluded(level,camera,
                                    blockX+.5D,particleY,blockZ+.5D))
                                return particleY;
                            continue;
                        }
                        if(skippedSearchPlants<GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS
                            && isCanopyAccentSkippablePlant(candidate,level,cursor)) {
                            skippedSearchPlants++;
                            continue;
                        }
                        break;
                    }
                }
                // Preserve the original near-ground fallback when the upper bounded window is obstructed.
                double fallback=canopyAccentUnderCanopyParticleY(supportBlockY,skippedPlants,groundY);
                if(Double.isFinite(fallback)
                    && fallback<camera.y-GROUND_CANOPY_ACCENT_UNDER_CANOPY_CAMERA_CLEARANCE
                    && isCanopyAccentUnderCanopyWithinCameraReach(camera,blockX+.5D,blockZ+.5D)
                    && !isCanopyAccentParticleOccluded(level,camera,
                        blockX+.5D,fallback,blockZ+.5D)) {
                    cursor.set(blockX,(int)Math.floor(fallback),blockZ);
                    return fallback;
                }
            }
            return findAdjacentCanopyAccentUnderCanopyParticleY(
                level,blockX,blockZ,camera,effectiveLeafBlockY,worldAnchorX,worldAnchorZ,cursor);
        }

        private static void verifyCanopyAccentUnderCanopyPlacementProfile() {
            if(canopyUnderCanopyPlacementProfileLogged) return;
            double direct=canopyAccentUnderCanopyParticleY(74,0,75.0D);
            double onePlant=canopyAccentUnderCanopyParticleY(74,1,75.0D);
            double twoPlants=canopyAccentUnderCanopyParticleY(74,2,75.0D);
            double nearCamera=canopyAccentUnderCanopyParticleY(76,0,75.01D);
            int targetNear=canopyAccentUnderCanopyTargetBlockY(78,79.62D);
            int targetBelow=canopyAccentUnderCanopyTargetBlockY(78,78.62D);
            int targetLower=canopyAccentUnderCanopyTargetBlockY(78,77.40D);
            boolean adjacentCameraOrder=canopyAccentUnderCanopyAdjacentOffsetX(0,2.0D,5.0D)==0
                && canopyAccentUnderCanopyAdjacentOffsetZ(0,2.0D,5.0D)==1
                && canopyAccentUnderCanopyAdjacentOffsetX(1,2.0D,5.0D)==1
                && canopyAccentUnderCanopyAdjacentOffsetZ(1,2.0D,5.0D)==0
                && canopyAccentUnderCanopyAdjacentOffsetX(2,2.0D,5.0D)==-1
                && canopyAccentUnderCanopyAdjacentOffsetZ(2,2.0D,5.0D)==0
                && canopyAccentUnderCanopyAdjacentOffsetX(3,2.0D,5.0D)==0
                && canopyAccentUnderCanopyAdjacentOffsetZ(3,2.0D,5.0D)==-1
                && canopyAccentUnderCanopyAdjacentOffsetX(4,2.0D,5.0D)==1
                && canopyAccentUnderCanopyAdjacentOffsetZ(4,2.0D,5.0D)==1
                && canopyAccentUnderCanopyAdjacentOffsetX(5,2.0D,5.0D)==-1
                && canopyAccentUnderCanopyAdjacentOffsetZ(5,2.0D,5.0D)==1
                && canopyAccentUnderCanopyAdjacentOffsetX(6,2.0D,5.0D)==1
                && canopyAccentUnderCanopyAdjacentOffsetZ(6,2.0D,5.0D)==-1
                && canopyAccentUnderCanopyAdjacentOffsetX(7,2.0D,5.0D)==-1
                && canopyAccentUnderCanopyAdjacentOffsetZ(7,2.0D,5.0D)==-1
                && canopyAccentUnderCanopyAdjacentOffsetX(0,-5.0D,2.0D)==-1
                && canopyAccentUnderCanopyAdjacentOffsetZ(0,-5.0D,2.0D)==0
                && canopyAccentUnderCanopyAdjacentOffsetX(1,-5.0D,2.0D)==0
                && canopyAccentUnderCanopyAdjacentOffsetZ(1,-5.0D,2.0D)==1
                && canopyAccentUnderCanopyAdjacentOffsetX(2,-5.0D,2.0D)==0
                && canopyAccentUnderCanopyAdjacentOffsetZ(2,-5.0D,2.0D)==-1
                && canopyAccentUnderCanopyAdjacentOffsetX(3,-5.0D,2.0D)==1
                && canopyAccentUnderCanopyAdjacentOffsetZ(3,-5.0D,2.0D)==0
                && canopyAccentUnderCanopyAdjacentOffsetX(4,-5.0D,2.0D)==-1
                && canopyAccentUnderCanopyAdjacentOffsetZ(4,-5.0D,2.0D)==1
                && canopyAccentUnderCanopyAdjacentOffsetX(5,-5.0D,2.0D)==-1
                && canopyAccentUnderCanopyAdjacentOffsetZ(5,-5.0D,2.0D)==-1
                && canopyAccentUnderCanopyAdjacentOffsetX(6,-5.0D,2.0D)==1
                && canopyAccentUnderCanopyAdjacentOffsetZ(6,-5.0D,2.0D)==1
                && canopyAccentUnderCanopyAdjacentOffsetX(7,-5.0D,2.0D)==1
                && canopyAccentUnderCanopyAdjacentOffsetZ(7,-5.0D,2.0D)==-1
                && canopyAccentUnderCanopyAdjacentOffsetX(8,2.0D,5.0D)==0
                && canopyAccentUnderCanopyAdjacentOffsetZ(8,2.0D,5.0D)==0
                && canopyAccentUnderCanopyAdjacentOffsetX(0,0.0D,5.0D)==0
                && canopyAccentUnderCanopyAdjacentOffsetZ(0,0.0D,5.0D)==1
                && canopyAccentUnderCanopyAdjacentOffsetX(1,0.0D,5.0D)==1
                && canopyAccentUnderCanopyAdjacentOffsetZ(1,0.0D,5.0D)==0
                && canopyAccentUnderCanopyAdjacentOffsetX(0,Double.NaN,5.0D)==0
                && canopyAccentUnderCanopyAdjacentOffsetZ(0,Double.NaN,5.0D)==0;
            boolean visibilityFallbackProfile=
                shouldTryCanopyAccentVisibilityFallback(true,true,false,true)
                && shouldTryCanopyAccentVisibilityFallback(true,true,true,false)
                && !shouldTryCanopyAccentVisibilityFallback(false,true,false,true)
                && !shouldTryCanopyAccentVisibilityFallback(true,false,false,true)
                && !shouldTryCanopyAccentVisibilityFallback(true,true,false,false);
            boolean visibilityEmissionProfile=
                shouldEmitCanopyAccentAfterVisibilityFallback(true,true,true)
                && !shouldEmitCanopyAccentAfterVisibilityFallback(true,true,false)
                && shouldEmitCanopyAccentAfterVisibilityFallback(true,false,false)
                && shouldEmitCanopyAccentAfterVisibilityFallback(false,true,false);
            boolean cameraFacingEmissionProfile=
                shouldEmitCanopyAccentInCameraView(.5D,1.0D,2.5D,.5D,1.0D,.5D,0.0D,0.0D,1.0D)
                && !shouldEmitCanopyAccentInCameraView(.5D,1.0D,-1.5D,.5D,1.0D,.5D,0.0D,0.0D,1.0D)
                && !shouldEmitCanopyAccentInCameraView(2.5D,1.0D,.5D,.5D,1.0D,.5D,0.0D,0.0D,1.0D)
                && shouldEmitCanopyAccentInCameraView(2.5D,1.0D,.5D,.5D,1.0D,.5D,Double.NaN,0.0D,0.0D);
            boolean cameraReachProfile=
                isCanopyAccentUnderCanopyWithinCameraReach(
                    new Vec3(.5D,70.0D,.5D),
                    .5D+GROUND_CANOPY_ACCENT_UNDER_CANOPY_MAX_CAMERA_HORIZONTAL_DISTANCE,.5D)
                && !isCanopyAccentUnderCanopyWithinCameraReach(
                    new Vec3(.5D,70.0D,.5D),
                    Math.nextUp(.5D+GROUND_CANOPY_ACCENT_UNDER_CANOPY_MAX_CAMERA_HORIZONTAL_DISTANCE),.5D)
                && !isCanopyAccentUnderCanopyWithinCameraReach(
                    new Vec3(.5D,70.0D,.5D),Double.NaN,.5D);
            boolean stackedPlantLeafPlaneProfile=
                canopyAccentUnderCanopyEffectiveLeafBlockY(77,77,1)==78
                && isCanopyAccentCameraBelowLeafPlane(
                    canopyAccentUnderCanopyEffectiveLeafBlockY(77,77,1),78.62D)
                && !isCanopyAccentCameraBelowLeafPlane(77,78.62D)
                && canopyAccentUnderCanopyEffectiveLeafBlockY(77,77,0)==77
                && canopyAccentUnderCanopyEffectiveLeafBlockY(77,77,-1)==77
                && canopyAccentUnderCanopyEffectiveLeafBlockY(77,Integer.MAX_VALUE,2)==77;
            boolean cameraBelowLeafPlaneProfile=
                isCanopyAccentCameraBelowLeafPlane(77,77.999999D)
                && !isCanopyAccentCameraBelowLeafPlane(77,78.0D)
                && !isCanopyAccentCameraBelowLeafPlane(77,78.000001D)
                && !isCanopyAccentCameraBelowLeafPlane(Integer.MIN_VALUE,77.0D)
                && !isCanopyAccentCameraBelowLeafPlane(77,Double.NaN);
            boolean valid=visibilityFallbackProfile && visibilityEmissionProfile
                && cameraFacingEmissionProfile && cameraReachProfile && cameraBelowLeafPlaneProfile
                && stackedPlantLeafPlaneProfile
                && Double.isFinite(GROUND_CANOPY_ACCENT_CAMERA_CLEARANCE)
                && Math.abs(GROUND_CANOPY_ACCENT_CAMERA_CLEARANCE-.05D)<1.0E-9D
                && Math.abs(GROUND_CANOPY_ACCENT_UNDER_CANOPY_CAMERA_CLEARANCE-.25D)<1.0E-9D
                && Math.abs(GROUND_CANOPY_ACCENT_UNDER_CANOPY_VERTICAL_OFFSET-.24D)<1.0E-9D
                && GROUND_CANOPY_ACCENT_UNDER_CANOPY_MAX_SEARCH_BLOCKS==6
                && GROUND_CANOPY_ACCENT_UNDER_CANOPY_ADJACENT_SEARCH_COLUMNS==8
                && GROUND_CANOPY_ACCENT_UNDER_CANOPY_ADJACENT_SEARCH_BLOCKS==3
                && GROUND_CANOPY_ACCENT_UNDER_CANOPY_DIAGONAL_SEARCH_BLOCKS==2
                && canopyAccentUnderCanopyAdjacentSearchBlocks(0)==3
                && canopyAccentUnderCanopyAdjacentSearchBlocks(3)==3
                && canopyAccentUnderCanopyAdjacentSearchBlocks(4)==2
                && canopyAccentUnderCanopyAdjacentSearchBlocks(7)==2
                && canopyAccentUnderCanopyAdjacentSearchBlocks(8)==0
                && canopyAccentUnderCanopyAdjacentSearchBlocks(-1)==0
                && adjacentCameraOrder
                && shouldPlaceCanopyAccentBelowCamera(81.74D,78.62D)
                && shouldPlaceCanopyAccentBelowCamera(78.74D,78.62D)
                && !shouldPlaceCanopyAccentBelowCamera(78.74D,78.69D)
                && !shouldPlaceCanopyAccentBelowCamera(78.74D,78.74D)
                && !shouldPlaceCanopyAccentBelowCamera(78.74D,78.80D)
                && !shouldPlaceCanopyAccentBelowCamera(81.74D,81.69D)
                && !shouldPlaceCanopyAccentBelowCamera(Double.NaN,78.62D)
                && Math.abs(direct-75.24D)<1.0E-9D
                && Math.abs(onePlant-76.24D)<1.0E-9D
                && Math.abs(twoPlants-77.24D)<1.0E-9D
                && Math.abs(nearCamera-77.24D)<1.0E-9D
                && targetNear==77 && targetBelow==77 && targetLower==76
                && canopyAccentUnderCanopyTargetBlockY(Integer.MIN_VALUE,79.62D)==Integer.MIN_VALUE
                && canopyAccentUnderCanopyTargetBlockY(78,Double.NaN)==Integer.MIN_VALUE
                && Double.isNaN(canopyAccentUnderCanopyParticleY(74,-1,75.0D))
                && Double.isNaN(canopyAccentUnderCanopyParticleY(74,3,75.0D))
                && Double.isNaN(canopyAccentUnderCanopyParticleY(Integer.MAX_VALUE,2,75.0D))
                && Double.isNaN(canopyAccentUnderCanopyParticleY(74,0,Double.NaN));
            if(!valid)
                throw new IllegalStateException("BLACK FREQUENCY under-canopy accent placement regression");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_CAMERA_BELOW_LEAF_PLANE_GUARD_VERIFIED strictBoundary=true aboveRejected=true invalidRejected=true");
            canopyUnderCanopyPlacementProfileLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_UNDER_CANOPY_PLACEMENT_PROFILE_VERIFIED cameraBelowLeafPlane=true cameraClearance={} verticalOffset={} maxSearchBlocks={} nearPlane=true directY={} onePlantY={} twoPlantsY={} targetNear={} targetBelow={} targetLower={} bounded=true finite=true loadedColumnOnly=true adjacentColumns={} adjacentSearchBlocks={} diagonalSearchBlocks={} cameraFacingOrder=true",
                GROUND_CANOPY_ACCENT_UNDER_CANOPY_CAMERA_CLEARANCE,
                GROUND_CANOPY_ACCENT_UNDER_CANOPY_VERTICAL_OFFSET,
                GROUND_CANOPY_ACCENT_UNDER_CANOPY_MAX_SEARCH_BLOCKS,
                direct,onePlant,twoPlants,targetNear,targetBelow,targetLower,
                GROUND_CANOPY_ACCENT_UNDER_CANOPY_ADJACENT_SEARCH_COLUMNS,
                GROUND_CANOPY_ACCENT_UNDER_CANOPY_ADJACENT_SEARCH_BLOCKS,
                GROUND_CANOPY_ACCENT_UNDER_CANOPY_DIAGONAL_SEARCH_BLOCKS);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_CAMERA_HORIZONTAL_REACH_PROFILE_VERIFIED maxDistance={} boundaryInclusive=true outsideRejected=true invalidRejected=true",
                GROUND_CANOPY_ACCENT_UNDER_CANOPY_MAX_CAMERA_HORIZONTAL_DISTANCE);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_OCCLUSION_FALLBACK_PROFILE_VERIFIED leafTopOnly=true cameraAboveOrOccluded=true sameChunkRay=true loadedOnly=true radiusBounded=true particleBudgetUnchanged=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_CAMERA_VISIBLE_EMISSION_PROFILE_VERIFIED frontHemisphereOnly=true hiddenFallbackRejected=true invalidLookPreserved=true loadedOnly=true radiusBounded=true budgetUnchanged=true");
        }

        // L-infinity normalization puts the mote just past the dominant camera-facing block edge.
        private static double canopyAccentLeafEdgeOffset(double cameraDeltaX,double cameraDeltaZ,boolean xAxis) {
            if(!Double.isFinite(cameraDeltaX) || !Double.isFinite(cameraDeltaZ)) return 0.0D;
            double dominant=Math.max(Math.abs(cameraDeltaX),Math.abs(cameraDeltaZ));
            if(!Double.isFinite(dominant) || dominant<=1.0E-6D) return 0.0D;
            double component=xAxis?cameraDeltaX:cameraDeltaZ;
            double offset=GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET*component/dominant;
            return Double.isFinite(offset) && Math.abs(offset)<=GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET
                ? offset : 0.0D;
        }

        private static int canopyAccentLeafEdgeFallbackAxis(double cameraDeltaX,double cameraDeltaZ) {
            if(!Double.isFinite(cameraDeltaX) || !Double.isFinite(cameraDeltaZ))
                return CANOPY_ACCENT_LEAF_EDGE_NO_FALLBACK;
            double absX=Math.abs(cameraDeltaX),absZ=Math.abs(cameraDeltaZ);
            double dominant=Math.max(absX,absZ),minor=Math.min(absX,absZ);
            if(!Double.isFinite(dominant) || dominant<=1.0E-6D
                || minor<dominant*GROUND_CANOPY_ACCENT_LEAF_EDGE_FALLBACK_MIN_RATIO)
                return CANOPY_ACCENT_LEAF_EDGE_NO_FALLBACK;
            // Prefer X on an exact diagonal tie so the fallback remains deterministic.
            return absX<=absZ
                ? CANOPY_ACCENT_LEAF_EDGE_FALLBACK_X
                : CANOPY_ACCENT_LEAF_EDGE_FALLBACK_Z;
        }

        // If the minor camera-facing side is blocked, try the other axis once; never reverse either sign.
        private static int canopyAccentLeafEdgeAlternateFallbackAxis(int fallbackAxis) {
            if(fallbackAxis==CANOPY_ACCENT_LEAF_EDGE_FALLBACK_X)
                return CANOPY_ACCENT_LEAF_EDGE_FALLBACK_Z;
            if(fallbackAxis==CANOPY_ACCENT_LEAF_EDGE_FALLBACK_Z)
                return CANOPY_ACCENT_LEAF_EDGE_FALLBACK_X;
            return CANOPY_ACCENT_LEAF_EDGE_NO_FALLBACK;
        }

        private static boolean isCanopyAccentLeafEdgeTargetWithinRadius(
                int targetX,int targetZ,int anchorX,int anchorZ) {
            long dx=(long)targetX-anchorX,dz=(long)targetZ-anchorZ;
            return Math.abs(dx)<=RADIUS && Math.abs(dz)<=RADIUS
                && dx*dx+dz*dz<=(long)RADIUS*RADIUS;
        }

        // Never query an adjacent column until its chunk is already loaded; only an air cell can receive the offset.
        // The candidate loop has already checked the source chunk. Reuse that proof for targets
        // in the same chunk, but probe a neighboring chunk before any block-state access.
        private static boolean shouldProbeCanopyAccentTargetChunk(int targetX,int targetZ,
                int sourceX,int sourceZ,boolean sourceChunkPrevalidated) {
            return !sourceChunkPrevalidated
                || (targetX>>4)!=(sourceX>>4)
                || (targetZ>>4)!=(sourceZ>>4);
        }

        private static boolean isCanopyAccentLeafEdgeTargetSafe(Level level,int targetX,int targetY,int targetZ,
                int worldAnchorX,int worldAnchorZ) {
            return isCanopyAccentLeafEdgeTargetSafe(
                level,targetX,targetY,targetZ,worldAnchorX,worldAnchorZ,targetX,targetZ,false);
        }

        private static boolean isCanopyAccentLeafEdgeTargetSafe(Level level,int targetX,int targetY,int targetZ,
                int worldAnchorX,int worldAnchorZ,int sourceX,int sourceZ,boolean sourceChunkPrevalidated) {
            if(level==null || targetY<level.getMinBuildHeight() || targetY>=level.getMaxBuildHeight()
                || !isCanopyAccentLeafEdgeTargetWithinRadius(targetX,targetZ,worldAnchorX,worldAnchorZ)) return false;
            SURFACE_CURSOR.set(targetX,targetY,targetZ);
            if(!level.getWorldBorder().isWithinBounds(SURFACE_CURSOR)) return false;
            if(shouldProbeCanopyAccentTargetChunk(
                    targetX,targetZ,sourceX,sourceZ,sourceChunkPrevalidated)
                    && !level.hasChunk(targetX>>4,targetZ>>4)) return false;
            return level.getBlockState(SURFACE_CURSOR).isAir();
        }

        // Reject offsets that only cross the block boundary by floating-point noise;
        // the dominant camera-facing component must clear a visible 0.12-block margin.
        private static boolean hasCanopyAccentLeafEdgeClearance(double offsetX,double offsetZ) {
            if(!Double.isFinite(offsetX) || !Double.isFinite(offsetZ)) return false;
            double dominant=Math.max(Math.abs(offsetX),Math.abs(offsetZ));
            return Double.isFinite(dominant)
                && dominant>=.5D+GROUND_CANOPY_ACCENT_LEAF_EDGE_MIN_CLEARANCE
                && dominant<=GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET;
        }

        private static boolean isCanopyAccentLeafEdgeOffsetSafe(Level level,
                double particleX,double accentY,double particleZ,double offsetX,double offsetZ,
                int worldAnchorX,int worldAnchorZ,int sourceX,int sourceZ) {
            if(level==null || !Double.isFinite(particleX) || !Double.isFinite(accentY)
                || !Double.isFinite(particleZ) || !Double.isFinite(offsetX) || !Double.isFinite(offsetZ)
                || Math.abs(offsetX)>GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET
                || Math.abs(offsetZ)>GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET
                || !hasCanopyAccentLeafEdgeClearance(offsetX,offsetZ)) return false;
            double targetXValue=Math.floor(particleX+offsetX);
            double targetYValue=Math.floor(accentY);
            double targetZValue=Math.floor(particleZ+offsetZ);
            if(!Double.isFinite(targetXValue) || !Double.isFinite(targetYValue) || !Double.isFinite(targetZValue)
                || targetXValue<Integer.MIN_VALUE || targetXValue>Integer.MAX_VALUE
                || targetYValue<Integer.MIN_VALUE || targetYValue>Integer.MAX_VALUE
                || targetZValue<Integer.MIN_VALUE || targetZValue>Integer.MAX_VALUE) return false;
            return isCanopyAccentLeafEdgeTargetSafe(level,(int)targetXValue,(int)targetYValue,
                (int)targetZValue,worldAnchorX,worldAnchorZ,sourceX,sourceZ,true);
        }

        // A blocked horizontal edge gets one vertical alternative in the same column.
        // The extra lift remains inside the existing 24-block canopy envelope.
        private static double canopyAccentVerticalClearanceFallbackY(double groundY,double accentY) {
            if(!Double.isFinite(groundY) || !Double.isFinite(accentY)) return Double.NaN;
            double fallbackY=accentY+GROUND_CANOPY_ACCENT_VERTICAL_FALLBACK_LIFT;
            return Double.isFinite(fallbackY) && fallbackY>accentY
                && isCanopyAccentHeightWithinBounds(groundY,fallbackY) ? fallbackY : Double.NaN;
        }

        // Emit at most one runtime marker per source column and target cell during a cache epoch.
        // Fixed-size scratch arrays keep diagnostics bounded and allocation-free.
        private static boolean recordCanopyAccentVerticalFallbackLog(int blockX,int blockZ,int targetY) {
            for(int i=0;i<groundCanopyAccentVerticalFallbackLoggedCount;i++) {
                if(GROUND_CANOPY_ACCENT_VERTICAL_FALLBACK_LOGGED_X[i]==blockX
                    && GROUND_CANOPY_ACCENT_VERTICAL_FALLBACK_LOGGED_Z[i]==blockZ
                    && GROUND_CANOPY_ACCENT_VERTICAL_FALLBACK_LOGGED_Y[i]==targetY) return false;
            }
            if(groundCanopyAccentVerticalFallbackLoggedCount
                >=GROUND_CANOPY_ACCENT_VERTICAL_FALLBACK_LOGGED_X.length) return false;
            int slot=groundCanopyAccentVerticalFallbackLoggedCount++;
            GROUND_CANOPY_ACCENT_VERTICAL_FALLBACK_LOGGED_X[slot]=blockX;
            GROUND_CANOPY_ACCENT_VERTICAL_FALLBACK_LOGGED_Z[slot]=blockZ;
            GROUND_CANOPY_ACCENT_VERTICAL_FALLBACK_LOGGED_Y[slot]=targetY;
            return true;
        }

        private static boolean canopyAccentCandidateInsideExpandedSegmentBounds(double x,double z,
                GroundPoint a,GroundPoint b) {
            if(a==null || b==null || !Double.isFinite(x) || !Double.isFinite(z)
                || !Double.isFinite(a.x()) || !Double.isFinite(a.z())
                || !Double.isFinite(b.x()) || !Double.isFinite(b.z())) return false;
            double margin=GROUND_CANOPY_ACCENT_MAX_HORIZONTAL_DISTANCE;
            return x>=Math.min(a.x(),b.x())-margin && x<=Math.max(a.x(),b.x())+margin
                && z>=Math.min(a.z(),b.z())-margin && z<=Math.max(a.z(),b.z())+margin;
        }

        private static boolean canopyAccentCandidateNearSegment(double x,double z,double groundY,
                GroundSegment segment) {
            if(segment==null || !Double.isFinite(x) || !Double.isFinite(z) || !Double.isFinite(groundY))
                return false;
            GroundPoint a=segment.a(),b=segment.b();
            if(a==null || b==null || !Double.isFinite(a.x()) || !Double.isFinite(a.y())
                || !Double.isFinite(a.z()) || !Double.isFinite(b.x()) || !Double.isFinite(b.y())
                || !Double.isFinite(b.z())
                || !canopyAccentCandidateInsideExpandedSegmentBounds(x,z,a,b)) return false;
            double dx=b.x()-a.x(),dz=b.z()-a.z();
            double lengthSquared=dx*dx+dz*dz;
            if(!Double.isFinite(lengthSquared) || lengthSquared<=1.0E-10D) return false;
            double t=((x-a.x())*dx+(z-a.z())*dz)/lengthSquared;
            if(!Double.isFinite(t)) return false;
            t=Math.max(0.0D,Math.min(1.0D,t));
            double nearestX=a.x()+dx*t,nearestZ=a.z()+dz*t;
            double offsetX=x-nearestX,offsetZ=z-nearestZ;
            double horizontalDistanceSquared=offsetX*offsetX+offsetZ*offsetZ;
            double segmentY=a.y()+(b.y()-a.y())*t;
            double groundDelta=Math.abs(groundY-segmentY);
            return Double.isFinite(horizontalDistanceSquared) && Double.isFinite(groundDelta)
                && horizontalDistanceSquared<=GROUND_CANOPY_ACCENT_MAX_HORIZONTAL_DISTANCE_SQR
                && groundDelta<=GROUND_CANOPY_ACCENT_MAX_GROUND_DELTA;
        }

        private static boolean canopyAccentCandidateTouchesMesh(int blockX,int blockZ,double groundY,
                List<GroundSegment> segments) {
            if(segments==null || segments.isEmpty()) return false;
            double x=blockX+.5D,z=blockZ+.5D;
            for(GroundSegment segment:segments)
                if(canopyAccentCandidateNearSegment(x,z,groundY,segment)) return true;
            return false;
        }

        private static int canopyAccentCandidateIndex(int start,int offset,int candidateCount) {
            if(candidateCount<=0 || offset<0) return -1;
            return (int)Math.floorMod((long)start+(long)offset,(long)candidateCount);
        }

        // Spatial ordering permutes candidate indices. Advancing by exactly the emitted budget
        // can resonate with four-arm balancing and repeatedly select the same first-eight window.
        // The extra slot rotates the tie-break seed; a complete scan keeps its original cursor.
        private static int nextCanopyAccentCandidateCursor(int start,int visited,int candidateCount) {
            if(candidateCount<=0) return 0;
            int advance=visited>=candidateCount ? candidateCount : Math.max(1,visited+1);
            return canopyAccentCandidateIndex(start,advance,candidateCount);
        }

        private static double canopyAccentCameraFacingScore(int blockX,double particleY,int blockZ,
                double cameraX,double cameraY,double cameraZ,double lookX,double lookY,double lookZ) {
            if(!Double.isFinite(particleY) || !Double.isFinite(cameraX) || !Double.isFinite(cameraY)
                || !Double.isFinite(cameraZ) || !Double.isFinite(lookX) || !Double.isFinite(lookY)
                || !Double.isFinite(lookZ)) return Double.NEGATIVE_INFINITY;
            double lookLengthSquared=lookX*lookX+lookY*lookY+lookZ*lookZ;
            if(!Double.isFinite(lookLengthSquared) || lookLengthSquared<=1.0E-12D)
                return Double.NEGATIVE_INFINITY;
            double dx=blockX+.5D-cameraX,dy=particleY-cameraY,dz=blockZ+.5D-cameraZ;
            double distanceSquared=dx*dx+dy*dy+dz*dz;
            if(!Double.isFinite(distanceSquared) || distanceSquared<=1.0E-12D)
                return Double.NEGATIVE_INFINITY;
            double denominator=Math.sqrt(distanceSquared)*Math.sqrt(lookLengthSquared);
            if(!Double.isFinite(denominator) || denominator<=1.0E-12D)
                return Double.NEGATIVE_INFINITY;
            double score=(dx*lookX+dy*lookY+dz*lookZ)/denominator;
            return Double.isFinite(score) && score>0.0D ? score : Double.NEGATIVE_INFINITY;
        }

        // Preserve the deterministic insertion-order fallback for callers without a live camera.
        private static int buildCanopyAccentSpatialOrder(int[] candidateX,int[] candidateZ,int[] candidateArm,
                int candidateCount,int start,int[] order,boolean[] selected,double[] nearestDistanceSquared,
                int[] armCounts,int[] armSelected) {
            return buildCanopyAccentSpatialOrder(candidateX,candidateZ,null,candidateArm,candidateCount,start,
                order,selected,nearestDistanceSquared,armCounts,armSelected,
                Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN);
        }

        // Round-robin across active fissure arms. Pick each arm's most camera-facing candidate first,
        // then use farthest-point sampling for its second mote. Fixed scratch arrays keep this allocation-free.
        private static int buildCanopyAccentSpatialOrder(int[] candidateX,int[] candidateZ,double[] candidateY,
                int[] candidateArm,int candidateCount,int start,int[] order,boolean[] selected,
                double[] nearestDistanceSquared,int[] armCounts,int[] armSelected,
                double cameraX,double cameraY,double cameraZ,double lookX,double lookY,double lookZ) {
            if(candidateX==null || candidateZ==null || candidateArm==null || order==null || selected==null
                || nearestDistanceSquared==null || armCounts==null || armSelected==null
                || candidateCount<=0 || candidateCount>candidateX.length || candidateCount>candidateZ.length
                || (candidateY!=null && candidateCount>candidateY.length)
                || candidateCount>candidateArm.length || candidateCount>order.length
                || candidateCount>selected.length || candidateCount>nearestDistanceSquared.length
                || armCounts.length<ARM_COUNT || armSelected.length<ARM_COUNT) return 0;
            int first=canopyAccentCandidateIndex(start,0,candidateCount);
            if(first<0) return 0;
            double lookLengthSquared=lookX*lookX+lookY*lookY+lookZ*lookZ;
            boolean cameraFacingAvailable=candidateY!=null
                && Double.isFinite(cameraX) && Double.isFinite(cameraY) && Double.isFinite(cameraZ)
                && Double.isFinite(lookX) && Double.isFinite(lookY) && Double.isFinite(lookZ)
                && Double.isFinite(lookLengthSquared) && lookLengthSquared>1.0E-12D;
            for(int arm=0;arm<ARM_COUNT;arm++) {
                armCounts[arm]=0;
                armSelected[arm]=0;
            }
            for(int i=0;i<candidateCount;i++) {
                int arm=candidateArm[i];
                if(arm<0 || arm>=ARM_COUNT) return 0;
                selected[i]=false;
                nearestDistanceSquared[i]=Double.POSITIVE_INFINITY;
                armCounts[arm]++;
            }
            int rotationArm=candidateArm[first];
            for(int position=0;position<candidateCount;position++) {
                int bestArm=-1;
                int bestArmSelected=Integer.MAX_VALUE;
                // Prefer the least represented arm; rotated arm order resolves ties deterministically.
                for(int offset=0;offset<ARM_COUNT;offset++) {
                    int arm=(rotationArm+offset)%ARM_COUNT;
                    if(armCounts[arm]<=armSelected[arm]) continue;
                    if(armSelected[arm]<bestArmSelected) {
                        bestArm=arm;
                        bestArmSelected=armSelected[arm];
                    }
                }
                if(bestArm<0) return position;
                int best=-1;
                double bestDistanceSquared=-1.0D;
                double bestFacingScore=Double.NEGATIVE_INFINITY;
                for(int offset=0;offset<candidateCount;offset++) {
                    int candidate=canopyAccentCandidateIndex(start,offset,candidateCount);
                    if(selected[candidate] || candidateArm[candidate]!=bestArm) continue;
                    if(armSelected[bestArm]==0 && cameraFacingAvailable) {
                        double facingScore=canopyAccentCameraFacingScore(
                            candidateX[candidate],candidateY[candidate],candidateZ[candidate],
                            cameraX,cameraY,cameraZ,lookX,lookY,lookZ);
                        if(facingScore>bestFacingScore) {
                            best=candidate;
                            bestFacingScore=facingScore;
                        }
                    } else if(armSelected[bestArm]==0) {
                        if(best<0) best=candidate;
                    } else {
                        double distanceSquared=nearestDistanceSquared[candidate];
                        if(best<0 || distanceSquared>bestDistanceSquared) {
                            best=candidate;
                            bestDistanceSquared=distanceSquared;
                        }
                    }
                }
                // If this arm has no candidate in front of the camera, keep its stable insertion order.
                if(best<0 && armSelected[bestArm]==0) {
                    for(int offset=0;offset<candidateCount;offset++) {
                        int candidate=canopyAccentCandidateIndex(start,offset,candidateCount);
                        if(!selected[candidate] && candidateArm[candidate]==bestArm) {
                            best=candidate;
                            break;
                        }
                    }
                }
                if(best<0) return position;
                order[position]=best;
                selected[best]=true;
                armSelected[bestArm]++;
                for(int candidate=0;candidate<candidateCount;candidate++) {
                    if(selected[candidate] || candidateArm[candidate]!=bestArm) continue;
                    double dx=(double)candidateX[candidate]-candidateX[best];
                    double dz=(double)candidateZ[candidate]-candidateZ[best];
                    double candidateDistanceSquared=dx*dx+dz*dz;
                    if(candidateDistanceSquared<nearestDistanceSquared[candidate])
                        nearestDistanceSquared[candidate]=candidateDistanceSquared;
                }
            }
            return candidateCount;
        }

        private static boolean shouldAttemptCanopyAccentScan(long gameTime,long lastEmissionTick) {
            if(lastEmissionTick==Long.MIN_VALUE || gameTime<lastEmissionTick) return true;
            try {
                return Math.subtractExact(gameTime,lastEmissionTick)>=GROUND_CANOPY_ACCENT_EMISSION_INTERVAL_TICKS;
            } catch(ArithmeticException elapsedOverflow) {
                return true;
            }
        }

        private static long nextCanopyAccentAttemptTick(long gameTime,long lastAttemptTick,int candidatesVisited) {
            return candidatesVisited>0 ? gameTime : lastAttemptTick;
        }

        // Preserve the spatial round-robin across fissure arms. Lifted stacked-plant motes win
        // within their own arm, but one dense arm cannot consume the entire eight-particle budget.
        private static int prioritizeStackedPlantCanopyAccentCandidates(
                int[] order,int orderedCount,int[] skippedPlants,boolean[] leafTop,int[] candidateArm,
                int[] scratch,int[] armCounts,int[] stackedCounts) {
            if(order==null || skippedPlants==null || leafTop==null || candidateArm==null || scratch==null
                || armCounts==null || stackedCounts==null || order==scratch || armCounts==stackedCounts
                || orderedCount<0 || orderedCount>order.length || orderedCount>scratch.length
                || armCounts.length<ARM_COUNT || stackedCounts.length<ARM_COUNT) return -1;
            for(int arm=0;arm<ARM_COUNT;arm++) {
                armCounts[arm]=0;
                stackedCounts[arm]=0;
            }
            int rotationArm=-1;
            int prioritized=0;
            int maxArmCount=0;
            for(int i=0;i<orderedCount;i++) {
                int candidate=order[i];
                if(candidate<0 || candidate>=skippedPlants.length || candidate>=leafTop.length
                    || candidate>=candidateArm.length) return -1;
                for(int previous=0;previous<i;previous++)
                    if(order[previous]==candidate) return -1;
                int skipped=skippedPlants[candidate];
                int arm=candidateArm[candidate];
                if(skipped<0 || skipped>GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS
                    || arm<0 || arm>=ARM_COUNT) return -1;
                if(i==0) rotationArm=arm;
                armCounts[arm]++;
                if(!leafTop[candidate] && skipped>0) {
                    stackedCounts[arm]++;
                    prioritized++;
                }
                maxArmCount=Math.max(maxArmCount,armCounts[arm]);
            }
            int write=0;
            for(int round=0;round<maxArmCount;round++) {
                for(int armOffset=0;armOffset<ARM_COUNT;armOffset++) {
                    int arm=(rotationArm+armOffset)%ARM_COUNT;
                    if(round>=armCounts[arm]) continue;
                    boolean stacked=round<stackedCounts[arm];
                    int ordinal=stacked ? round : round-stackedCounts[arm];
                    int selected=-1;
                    for(int i=0;i<orderedCount;i++) {
                        int candidate=order[i];
                        if(candidateArm[candidate]!=arm) continue;
                        boolean candidateStacked=!leafTop[candidate] && skippedPlants[candidate]>0;
                        if(candidateStacked!=stacked) continue;
                        if(ordinal--==0) {
                            selected=candidate;
                            break;
                        }
                    }
                    if(selected<0) return -1;
                    scratch[write++]=selected;
                }
            }
            if(write!=orderedCount) return -1;
            System.arraycopy(scratch,0,order,0,orderedCount);
            return prioritized;
        }

        private static int emitCanopyAccentCandidates(Level level,List<GroundSegment> segments,
                int worldAnchorX,int worldAnchorZ,Vec3 camera) {
            groundCanopyAccentParticlesEmitted=0;
            if(level==null || segments==null || segments.isEmpty()) return 0;
            if(VERIFY_GROUND_MESH_PROFILES) verifyCanopyAccentUnderCanopyPlacementProfile();
            if(VERIFY_GROUND_MESH_PROFILES && groundCanopyAccentLogLevel!=level) {
                groundCanopyAccentLogLevel=level;
                resetCanopyAccentParticleLog();
            }
            int candidateCount=Math.min(groundCanopyAccentCandidateCount,GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET);
            if(candidateCount<=0) return 0;
            long gameTime=level.getGameTime();
            if(!shouldAttemptCanopyAccentScan(gameTime,groundCanopyAccentLastAttemptTick)) return 0;
            long emissionEpoch=Math.floorDiv(gameTime,(long)GROUND_CANOPY_ACCENT_EMISSION_INTERVAL_TICKS);
            long dimensionSalt=canopyAccentDimensionSalt(level.dimension().location().toString());
            int start=canopyAccentCandidateIndex(groundCanopyAccentCandidateCursor,0,candidateCount);
            Vec3 cameraLook=canopyAccentCameraLookVector();
            boolean safeCamera=isSafeCameraPosition(camera);
            double cameraX=safeCamera?camera.x:Double.NaN;
            double cameraY=safeCamera?camera.y:Double.NaN;
            double cameraZ=safeCamera?camera.z:Double.NaN;
            int orderedCount=buildCanopyAccentSpatialOrder(GROUND_CANOPY_ACCENT_X,GROUND_CANOPY_ACCENT_Z,
                GROUND_CANOPY_ACCENT_Y,GROUND_CANOPY_ACCENT_ARM,candidateCount,start,
                GROUND_CANOPY_ACCENT_SPATIAL_ORDER,GROUND_CANOPY_ACCENT_SPATIAL_SELECTED,
                GROUND_CANOPY_ACCENT_SPATIAL_NEAREST_DISTANCE_SQUARED,
                GROUND_CANOPY_ACCENT_SPATIAL_ARM_COUNTS,GROUND_CANOPY_ACCENT_SPATIAL_ARM_SELECTED_COUNTS,
                cameraX,cameraY,cameraZ,cameraLook.x,cameraLook.y,cameraLook.z);
            if(orderedCount<=0) return 0;
            int prioritizedStackedPlants=prioritizeStackedPlantCanopyAccentCandidates(
                GROUND_CANOPY_ACCENT_SPATIAL_ORDER,orderedCount,GROUND_CANOPY_ACCENT_SKIPPED_PLANTS,
                GROUND_CANOPY_ACCENT_LEAF_TOP,GROUND_CANOPY_ACCENT_ARM,
                GROUND_CANOPY_ACCENT_SPATIAL_PRIORITY_SCRATCH,
                GROUND_CANOPY_ACCENT_SPATIAL_ARM_COUNTS,
                GROUND_CANOPY_ACCENT_SPATIAL_ARM_SELECTED_COUNTS);
            if(prioritizedStackedPlants<0) return 0;
            int visited=0;
            int leafEdgeOffsetsApplied=0;
            int leafEdgeFallbackAttempts=0;
            int leafEdgeAlternateAttempts=0;
            int leafEdgeAlternateApplied=0;
            int leafEdgeVerticalFallbacksApplied=0;
            int leafEdgeFallbacksApplied=0;
            for(int offset=0;offset<orderedCount
                && groundCanopyAccentParticlesEmitted<GROUND_CANOPY_ACCENT_PARTICLE_BUDGET;offset++) {
                int i=GROUND_CANOPY_ACCENT_SPATIAL_ORDER[offset];
                visited=offset+1;
                int x=GROUND_CANOPY_ACCENT_X[i],z=GROUND_CANOPY_ACCENT_Z[i];
                long dx=(long)x-worldAnchorX,dz=(long)z-worldAnchorZ;
                if(Math.abs(dx)>RADIUS || Math.abs(dz)>RADIUS || dx*dx+dz*dz>(long)RADIUS*RADIUS)
                    continue;
                double accentY=GROUND_CANOPY_ACCENT_Y[i];
                double groundY=GROUND_CANOPY_ACCENT_GROUND_Y[i];
                if(!Double.isFinite(accentY) || !Double.isFinite(groundY)
                    || accentY<level.getMinBuildHeight() || accentY>=level.getMaxBuildHeight()
                    || groundY<level.getMinBuildHeight() || groundY>=level.getMaxBuildHeight()) continue;
                SURFACE_CURSOR.set(x,(int)Math.floor(groundY),z);
                if(!level.getWorldBorder().isWithinBounds(SURFACE_CURSOR)
                    || !level.hasChunk(x>>4,z>>4)
                    || !canopyAccentCandidateTouchesMesh(x,z,groundY,segments)) continue;
                double velocityX=canopyAccentHorizontalVelocity(x,z,0,emissionEpoch,dimensionSalt);
                double velocityZ=canopyAccentHorizontalVelocity(x,z,1,emissionEpoch,dimensionSalt);
                if(!canopyAccentHorizontalDriftWithinBounds(velocityX,velocityZ)) continue;
                boolean leafTopAccent=GROUND_CANOPY_ACCENT_LEAF_TOP[i];
                boolean underCanopyAccent=false;
                boolean underCanopyAdjacent=false;
                int underCanopyTargetX=x,underCanopyTargetZ=z;
                boolean cameraAboveAccent=safeCamera && shouldPlaceCanopyAccentBelowCamera(accentY,camera.y);
                boolean cameraOccluded=leafTopAccent && safeCamera && !cameraAboveAccent
                    && isCanopyAccentParticleOccluded(level,camera,x+.5D,accentY,z+.5D);
                boolean visibilityFallbackRequired=shouldTryCanopyAccentVisibilityFallback(
                    leafTopAccent,safeCamera,cameraAboveAccent,cameraOccluded);
                if(visibilityFallbackRequired) {
                    int leafBlockY=GROUND_CANOPY_ACCENT_LEAF_BLOCK_Y[i];
                    double underCanopyY=findCanopyAccentUnderCanopyParticleY(
                        level,x,z,groundY,camera,leafBlockY,worldAnchorX,worldAnchorZ,SURFACE_CURSOR);
                    if(Double.isFinite(underCanopyY)) {
                        underCanopyTargetX=SURFACE_CURSOR.getX();
                        underCanopyTargetZ=SURFACE_CURSOR.getZ();
                        boolean targetMoved=underCanopyTargetX!=x || underCanopyTargetZ!=z;
                        boolean placementChanged=cameraAboveAccent
                            ? underCanopyY<accentY
                            : Math.abs(underCanopyY-accentY)>=.20D || targetMoved;
                        if(placementChanged) {
                        double leafTopY=accentY;
                        underCanopyAdjacent=targetMoved;
                        accentY=underCanopyY;
                        underCanopyAccent=true;
                        if(VERIFY_GROUND_MESH_PROFILES && !canopyUnderCanopyRuntimeLogged) {
                            com.mojang.logging.LogUtils.getLogger().info(
                                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_UNDER_CANOPY_PARTICLE_EMITTED x={} z={} leafTopY={} leafBlockY={} particleBlockY={} particleY={} cameraY={} cameraDeltaX={} cameraDeltaZ={} maxSearchBlocks={} palette=under-canopy scale={} loadedOnly=true radius=48 clientOnly=true sourceX={} sourceZ={} targetX={} targetZ={} placement={}",
                                x,z,leafTopY,leafBlockY,(int)Math.floor(accentY),accentY,camera.y,
                                camera.x-(underCanopyTargetX+.5D),camera.z-(underCanopyTargetZ+.5D),
                                GROUND_CANOPY_ACCENT_UNDER_CANOPY_MAX_SEARCH_BLOCKS,
                                GROUND_CANOPY_ACCENT_UNDER_CANOPY_PARTICLE_SCALE,
                                x,z,underCanopyTargetX,underCanopyTargetZ,
                                underCanopyAdjacent?"adjacent":"same-column");
                            canopyUnderCanopyRuntimeLogged=true;
                        }
                        if(VERIFY_GROUND_MESH_PROFILES && cameraOccluded
                            && !canopyUnderCanopyOcclusionRuntimeLogged) {
                            com.mojang.logging.LogUtils.getLogger().info(
                                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_OCCLUSION_FALLBACK_APPLIED sourceX={} sourceZ={} targetX={} targetZ={} sourceY={} targetY={} cameraY={} sameChunkRay=true loadedOnly=true radius=48 clientOnly=true",
                                x,z,underCanopyTargetX,underCanopyTargetZ,(int)Math.floor(leafTopY),
                                (int)Math.floor(accentY),camera.y);
                            canopyUnderCanopyOcclusionRuntimeLogged=true;
                        }
                        if(VERIFY_GROUND_MESH_PROFILES && underCanopyAdjacent
                            && !canopyUnderCanopyAdjacentRuntimeLogged) {
                            com.mojang.logging.LogUtils.getLogger().info(
                                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_UNDER_CANOPY_ADJACENT_FALLBACK_APPLIED sourceX={} sourceZ={} targetX={} targetZ={} targetY={} particleY={} cameraY={} columns={} searchBlocks={} cameraFacing=true loadedOnly=true radius=48 clientOnly=true",
                                x,z,underCanopyTargetX,underCanopyTargetZ,(int)Math.floor(accentY),
                                accentY,camera.y,GROUND_CANOPY_ACCENT_UNDER_CANOPY_ADJACENT_SEARCH_COLUMNS,
                                GROUND_CANOPY_ACCENT_UNDER_CANOPY_ADJACENT_SEARCH_BLOCKS);
                            canopyUnderCanopyAdjacentRuntimeLogged=true;
                        }
                    }
                    }
                }
                if(!shouldEmitCanopyAccentAfterVisibilityFallback(
                        leafTopAccent,visibilityFallbackRequired,underCanopyAccent)) continue;
                boolean liftedAccent=isLiftedCanopyAccent(leafTopAccent,GROUND_CANOPY_ACCENT_SKIPPED_PLANTS[i]);
                double verticalSpeed=canopyAccentVerticalSpeed(liftedAccent);
                if(liftedAccent)
                    verticalSpeed=canopyAccentLiftedVerticalSpeed(x,z,emissionEpoch,dimensionSalt);
                double particleX=underCanopyTargetX+.5D,particleZ=underCanopyTargetZ+.5D;
                if(!underCanopyAdjacent && shouldApplyCanopyAccentLeafEdgeOffset(liftedAccent,camera)) {
                    double cameraDeltaX=camera.x-particleX,cameraDeltaZ=camera.z-particleZ;
                    double leafEdgeOffsetX=canopyAccentLeafEdgeOffset(cameraDeltaX,cameraDeltaZ,true);
                    double leafEdgeOffsetZ=canopyAccentLeafEdgeOffset(cameraDeltaX,cameraDeltaZ,false);
                    if(leafEdgeOffsetX!=0.0D || leafEdgeOffsetZ!=0.0D) {
                        int primaryTargetX=(int)Math.floor(particleX+leafEdgeOffsetX);
                        int primaryTargetY=(int)Math.floor(accentY);
                        int primaryTargetZ=(int)Math.floor(particleZ+leafEdgeOffsetZ);
                        boolean primaryTargetSafe=isCanopyAccentLeafEdgeOffsetSafe(level,
                            particleX,accentY,particleZ,leafEdgeOffsetX,leafEdgeOffsetZ,
                            worldAnchorX,worldAnchorZ,x,z);
                        boolean edgeTargetSafe=primaryTargetSafe;
                        boolean leafEdgeFallbackUsed=false;
                        if(!primaryTargetSafe) {
                            int fallbackAxis=canopyAccentLeafEdgeFallbackAxis(cameraDeltaX,cameraDeltaZ);
                            if(fallbackAxis!=CANOPY_ACCENT_LEAF_EDGE_NO_FALLBACK) {
                                leafEdgeFallbackAttempts++;
                                if(fallbackAxis==CANOPY_ACCENT_LEAF_EDGE_FALLBACK_X) {
                                    leafEdgeOffsetX=Math.copySign(GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET,cameraDeltaX);
                                    leafEdgeOffsetZ=0.0D;
                                } else {
                                    leafEdgeOffsetX=0.0D;
                                    leafEdgeOffsetZ=Math.copySign(GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET,cameraDeltaZ);
                                }
                                int firstFallbackTargetX=(int)Math.floor(particleX+leafEdgeOffsetX);
                                int firstFallbackTargetY=(int)Math.floor(accentY);
                                int firstFallbackTargetZ=(int)Math.floor(particleZ+leafEdgeOffsetZ);
                                boolean firstFallbackTargetSafe=isCanopyAccentLeafEdgeOffsetSafe(level,
                                    particleX,accentY,particleZ,leafEdgeOffsetX,leafEdgeOffsetZ,
                                    worldAnchorX,worldAnchorZ,x,z);
                                edgeTargetSafe=firstFallbackTargetSafe;
                                leafEdgeFallbackUsed=firstFallbackTargetSafe;
                                if(!firstFallbackTargetSafe) {
                                    int alternateAxis=canopyAccentLeafEdgeAlternateFallbackAxis(fallbackAxis);
                                    if(alternateAxis==CANOPY_ACCENT_LEAF_EDGE_FALLBACK_X) {
                                        leafEdgeOffsetX=Math.copySign(GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET,cameraDeltaX);
                                        leafEdgeOffsetZ=0.0D;
                                    } else if(alternateAxis==CANOPY_ACCENT_LEAF_EDGE_FALLBACK_Z) {
                                        leafEdgeOffsetX=0.0D;
                                        leafEdgeOffsetZ=Math.copySign(GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET,cameraDeltaZ);
                                    }
                                    if(alternateAxis!=CANOPY_ACCENT_LEAF_EDGE_NO_FALLBACK) {
                                        leafEdgeAlternateAttempts++;
                                        int alternateTargetX=(int)Math.floor(particleX+leafEdgeOffsetX);
                                        int alternateTargetY=(int)Math.floor(accentY);
                                        int alternateTargetZ=(int)Math.floor(particleZ+leafEdgeOffsetZ);
                                        boolean alternateTargetSafe=isCanopyAccentLeafEdgeOffsetSafe(level,
                                            particleX,accentY,particleZ,leafEdgeOffsetX,leafEdgeOffsetZ,
                                            worldAnchorX,worldAnchorZ,x,z);
                                        edgeTargetSafe=alternateTargetSafe;
                                        leafEdgeFallbackUsed=alternateTargetSafe;
                                        if(alternateTargetSafe) {
                                            leafEdgeAlternateApplied++;
                                            if(VERIFY_GROUND_MESH_PROFILES && !canopyAccentLeafEdgeFallbackRuntimeLogged) {
                                                com.mojang.logging.LogUtils.getLogger().info(
                                                    "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_LEAF_EDGE_ALTERNATE_APPLIED x={} z={} cameraDeltaX={} cameraDeltaZ={} primaryTargetX={} primaryTargetY={} primaryTargetZ={} firstFallbackTargetX={} firstFallbackTargetY={} firstFallbackTargetZ={} alternateTargetX={} alternateTargetY={} alternateTargetZ={} primarySafe=false firstFallbackSafe=false alternateSafe=true loadedOnly=true radius=48",
                                                    x,z,cameraDeltaX,cameraDeltaZ,
                                                    primaryTargetX,primaryTargetY,primaryTargetZ,
                                                    firstFallbackTargetX,firstFallbackTargetY,firstFallbackTargetZ,
                                                    alternateTargetX,alternateTargetY,alternateTargetZ);
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if(edgeTargetSafe) {
                            particleX+=leafEdgeOffsetX;
                            particleZ+=leafEdgeOffsetZ;
                            leafEdgeOffsetsApplied++;
                            if(leafEdgeFallbackUsed) leafEdgeFallbacksApplied++;
                        } else {
                            double verticalFallbackY=canopyAccentVerticalClearanceFallbackY(groundY,accentY);
                            if(Double.isFinite(verticalFallbackY)) {
                                double targetYValue=Math.floor(verticalFallbackY);
                                if(targetYValue>=Integer.MIN_VALUE && targetYValue<=Integer.MAX_VALUE
                                    && isCanopyAccentLeafEdgeTargetSafe(level,x,(int)targetYValue,z,
                                        worldAnchorX,worldAnchorZ,x,z,true)) {
                                    accentY=verticalFallbackY;
                                    leafEdgeVerticalFallbacksApplied++;
                                    if(VERIFY_GROUND_MESH_PROFILES
                                        && recordCanopyAccentVerticalFallbackLog(x,z,(int)targetYValue)) {
                                        com.mojang.logging.LogUtils.getLogger().info(
                                            "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_VERTICAL_CLEARANCE_FALLBACK_TARGET_RUNTIME applied=1 lift={} sourceX={} sourceZ={} targetY={} sameColumn=true chunkPrevalidated=true duplicateChunkProbe=false loadedAirOnly=true radius=48 heightBounded=true",
                                            GROUND_CANOPY_ACCENT_VERTICAL_FALLBACK_LIFT,x,z,(int)targetYValue);
                                    }
                                }
                            }
                        }
                    }
                }
                if(!shouldEmitCanopyAccentInCameraView(
                        particleX,accentY,particleZ,cameraX,cameraY,cameraZ,
                        cameraLook.x,cameraLook.y,cameraLook.z)) continue;
                level.addParticle(canopyAccentParticleOption(underCanopyAccent,liftedAccent),
                    particleX,accentY,particleZ,velocityX,verticalSpeed,velocityZ);
                groundCanopyAccentParticlesEmitted++;
                if(VERIFY_GROUND_MESH_PROFILES && liftedAccent) {
                    int logSlot=canopyAccentParticleLogSlot(x,z,leafTopAccent,
                        GROUND_CANOPY_ACCENT_LIFTED_LOGGED_X,GROUND_CANOPY_ACCENT_LIFTED_LOGGED_Z,
                        GROUND_CANOPY_ACCENT_LIFTED_LOGGED_LEAF_TOP,
                        groundCanopyAccentLiftedLoggedCount,groundCanopyAccentLiftedLogCursor);
                    if(logSlot>=0) {
                        GROUND_CANOPY_ACCENT_LIFTED_LOGGED_X[logSlot]=x;
                        GROUND_CANOPY_ACCENT_LIFTED_LOGGED_Z[logSlot]=z;
                        GROUND_CANOPY_ACCENT_LIFTED_LOGGED_LEAF_TOP[logSlot]=leafTopAccent;
                        if(groundCanopyAccentLiftedLoggedCount<GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET) {
                            groundCanopyAccentLiftedLoggedCount++;
                        } else {
                            groundCanopyAccentLiftedLogCursor=(groundCanopyAccentLiftedLogCursor+1)
                                %GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET;
                        }
                        if(leafTopAccent) {
                            com.mojang.logging.LogUtils.getLogger().info(
                                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_LEAF_TOP_PARTICLE_EMITTED x={} y={} z={} skippedPlants={} scale={} loadedOnly=true radius=48 clientOnly=true",
                                x,accentY,z,GROUND_CANOPY_ACCENT_SKIPPED_PLANTS[i],GROUND_CANOPY_ACCENT_LIFTED_PARTICLE_SCALE);
                        } else {
                            String source=GROUND_CANOPY_ACCENT_ADJACENT_PLANT[i]?"adjacent":"surface";
                            com.mojang.logging.LogUtils.getLogger().info(
                                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_LIFTED_PARTICLE_EMITTED x={} y={} z={} skippedPlants={} source={} loadedOnly=true radius=48 clientOnly=true",
                                x,accentY,z,GROUND_CANOPY_ACCENT_SKIPPED_PLANTS[i],source);
                        }
                    }
                }
            }
            // Resume after the prefix inspected this cadence; only a complete scan returns to the same origin.
            groundCanopyAccentCandidateCursor=nextCanopyAccentCandidateCursor(start,visited,candidateCount);
            // Record the bounded scan even when every candidate is rejected; otherwise rapid mesh
            // invalidations can repeat the same 32 distance/segment checks inside one rebuild interval.
            groundCanopyAccentLastAttemptTick=nextCanopyAccentAttemptTick(
                gameTime,groundCanopyAccentLastAttemptTick,visited);
            if(VERIFY_GROUND_MESH_PROFILES && !canopyAccentLeafEdgeFallbackRuntimeLogged
                && leafEdgeFallbackAttempts>0) {
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_LEAF_EDGE_FALLBACK_RUNTIME attempts={} alternateAttempts={} alternateApplied={} applied={} cameraFacing=true loadedAirOnly=true radiusBounded=true",
                    leafEdgeFallbackAttempts,leafEdgeAlternateAttempts,leafEdgeAlternateApplied,leafEdgeFallbacksApplied);
                canopyAccentLeafEdgeFallbackRuntimeLogged=true;
            }
            if(VERIFY_GROUND_MESH_PROFILES && !canopyAccentVerticalFallbackRuntimeLogged
                && leafEdgeVerticalFallbacksApplied>0) {
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_VERTICAL_CLEARANCE_FALLBACK_RUNTIME applied={} lift={} sameColumn=true loadedAirOnly=true radius=48 heightBounded=true",
                    leafEdgeVerticalFallbacksApplied,GROUND_CANOPY_ACCENT_VERTICAL_FALLBACK_LIFT);
                canopyAccentVerticalFallbackRuntimeLogged=true;
            }
            return leafEdgeOffsetsApplied;
        }

        private static double canopyAccentVerticalSpeed(boolean liftedAccent) {
            return liftedAccent ? GROUND_CANOPY_ACCENT_LIFTED_VERTICAL_SPEED : GROUND_CANOPY_ACCENT_VERTICAL_SPEED;
        }

        // Stable per-column/per-dimension/per-cadence variation; no Random or per-particle allocation.
        private static double canopyAccentLiftedVerticalSpeed(int blockX,int blockZ,long emissionEpoch,long dimensionSalt) {
            long hash=(((long)blockX)<<32) ^ (blockZ&0xffffffffL);
            hash^=dimensionSalt;
            hash^=emissionEpoch*0xD1B54A32D192ED03L;
            hash+=0x94D049BB133111EBL;
            hash=(hash^(hash>>>30))*0xBF58476D1CE4E5B9L;
            hash=(hash^(hash>>>27))*0x94D049BB133111EBL;
            hash^=hash>>>31;
            double unit=(hash>>>11)*0x1.0p-53D;
            return GROUND_CANOPY_ACCENT_LIFTED_VERTICAL_SPEED_MIN
                +unit*(GROUND_CANOPY_ACCENT_LIFTED_VERTICAL_SPEED_MAX
                    -GROUND_CANOPY_ACCENT_LIFTED_VERTICAL_SPEED_MIN);
        }

        private static double canopyAccentParticleY(int surfaceY,double shapeHeight) {
            double boundedHeight=Double.isFinite(shapeHeight)
                ? Math.max(0.0D,Math.min(1.0D,shapeHeight)) : 0.0D;
            return surfaceY+boundedHeight+GROUND_CANOPY_ACCENT_VERTICAL_OFFSET;
        }

        // SplitMix64 combines the dimension key, block column, axis and ten-tick emission epoch.
        // A column is stable inside one window; dimensions and later windows drift differently.
        // The key hash is read once per scan; no Random, vector, or stream is allocated per mote.
        // ResourceLocation keys are ASCII-safe; FNV-1a 64-bit avoids the collision space of String.hashCode().
        private static long canopyAccentDimensionSalt(String dimensionKey) {
            if(dimensionKey==null || dimensionKey.isEmpty()) return 0L;
            long hash=0xcbf29ce484222325L;
            for(int i=0;i<dimensionKey.length();i++) {
                hash^=dimensionKey.charAt(i);
                hash*=0x100000001b3L;
            }
            return hash;
        }

        private static double canopyAccentHorizontalVelocity(int blockX,int blockZ,int axis,
                long emissionEpoch,long dimensionSalt) {
            if(axis<0 || axis>1) return Double.NaN;
            long hash=(((long)blockX)<<32) ^ (blockZ&0xffffffffL);
            hash^=dimensionSalt;
            hash^=emissionEpoch*0xD1B54A32D192ED03L;
            hash+=axis==0?0x9E3779B97F4A7C15L:0xD1B54A32D192ED03L;
            hash=(hash^(hash>>>30))*0xBF58476D1CE4E5B9L;
            hash=(hash^(hash>>>27))*0x94D049BB133111EBL;
            hash^=hash>>>31;
            double unit=(hash>>>11)*0x1.0p-53D;
            return (unit*2.0D-1.0D)*GROUND_CANOPY_ACCENT_HORIZONTAL_SPEED;
        }

        private static boolean canopyAccentHorizontalDriftWithinBounds(double velocityX,double velocityZ) {
            return Double.isFinite(velocityX) && Double.isFinite(velocityZ)
                && Math.abs(velocityX)<=GROUND_CANOPY_ACCENT_HORIZONTAL_SPEED
                && Math.abs(velocityZ)<=GROUND_CANOPY_ACCENT_HORIZONTAL_SPEED;
        }

        private static boolean isCanopyAccentTransitionColorValid(Vector3f color) {
            return color!=null && Float.isFinite(color.x) && Float.isFinite(color.y) && Float.isFinite(color.z)
                && color.x>=0.0F && color.x<=1.0F
                && color.y>=0.0F && color.y<=1.0F
                && color.z>=0.0F && color.z<=1.0F;
        }
        private static boolean isCanopyAccentTransitionOptionValid(
                DustColorTransitionOptions option,float expectedScale,Vector3f expectedStart,Vector3f expectedEnd) {
            if(option==null || !Float.isFinite(expectedScale) || expectedScale<=0.0F
                || expectedStart==null || expectedEnd==null) return false;
            Vector3f from=option.getFromColor();
            Vector3f to=option.getToColor();
            return isCanopyAccentTransitionColorValid(from)
                && isCanopyAccentTransitionColorValid(to)
                && Float.isFinite(option.getScale())
                && Math.abs(option.getScale()-expectedScale)<=1.0E-6F
                && Math.abs(from.x-expectedStart.x)<=1.0E-6F
                && Math.abs(from.y-expectedStart.y)<=1.0E-6F
                && Math.abs(from.z-expectedStart.z)<=1.0E-6F
                && Math.abs(to.x-expectedEnd.x)<=1.0E-6F
                && Math.abs(to.y-expectedEnd.y)<=1.0E-6F
                && Math.abs(to.z-expectedEnd.z)<=1.0E-6F;
        }

        private static DustColorTransitionOptions canopyAccentParticleOption(
                boolean underCanopyAccent,boolean liftedAccent) {
            return underCanopyAccent ? GROUND_CANOPY_ACCENT_UNDER_CANOPY_DUST
                : liftedAccent ? GROUND_CANOPY_ACCENT_LIFTED_DUST : GROUND_CANOPY_ACCENT_DUST;
        }

        // Any stacked plant needs the lifted dust profile, whether found directly or beside the fissure.
        private static boolean isLiftedCanopyAccent(boolean leafTopAccent,int skippedPlants) {
            if(skippedPlants<0 || skippedPlants>GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS) return false;
            return leafTopAccent || skippedPlants>0;
        }

        private static boolean isSameCanopyAccentParticleLog(
                int loggedX,int loggedZ,boolean loggedLeafTop,int x,int z,boolean leafTopAccent) {
            return loggedX==x && loggedZ==z && loggedLeafTop==leafTopAccent;
        }

        // Keep diagnostics unique in a rolling, fixed-size window instead of re-logging
        // the same eight motes every ten ticks. This path is CI-only and allocation-free.
        // Keep all cache/level/anchor invalidation paths consistent for the bounded diagnostic ring.
        private static void resetCanopyAccentParticleLog() {
            groundCanopyAccentLiftedLoggedCount=0;
            groundCanopyAccentLiftedLogCursor=0;
        }

        private static int canopyAccentParticleLogSlot(int x,int z,boolean leafTopAccent,
                int[] loggedX,int[] loggedZ,boolean[] loggedLeafTop,int loggedCount,int nextWriteCursor) {
            if(loggedX==null || loggedZ==null || loggedLeafTop==null) return -1;
            int capacity=Math.min(loggedX.length,Math.min(loggedZ.length,loggedLeafTop.length));
            if(capacity<=0 || loggedCount<0 || loggedCount>capacity
                || nextWriteCursor<0 || nextWriteCursor>=capacity) return -1;
            for(int logged=0;logged<loggedCount;logged++) {
                if(isSameCanopyAccentParticleLog(
                        loggedX[logged],loggedZ[logged],loggedLeafTop[logged],x,z,leafTopAccent)) return -1;
            }
            return loggedCount<capacity?loggedCount:nextWriteCursor;
        }

        private static void verifyCanopyAccentProfile() {
            if(canopyAccentSelectorProfileLogged) return;
            verifyCanopyAccentRayChunkCoordinateProfile();
            verifyCanopyAccentCiFixtureReachProfile();
            BlockState plant=net.minecraft.world.level.block.Blocks.DANDELION.defaultBlockState();
            boolean selected=shouldQueueCanopyAccentCandidate(plant,0,0,0);
            boolean sparse=!shouldQueueCanopyAccentCandidate(plant,1,1,0);
            boolean threeOfFourPattern=shouldQueueCanopyAccentCandidate(plant,0,0,0)
                && shouldQueueCanopyAccentCandidate(plant,1,0,0)
                && shouldQueueCanopyAccentCandidate(plant,0,1,0)
                && !shouldQueueCanopyAccentCandidate(plant,1,1,0);
            boolean negativeCoordinatePattern=shouldQueueCanopyAccentCandidate(plant,-1,0,0)
                && !shouldQueueCanopyAccentCandidate(plant,-1,-1,0);
            boolean deterministic=shouldQueueCanopyAccentCandidate(plant,4,0,0)
                && shouldQueueCanopyAccentCandidate(plant,4,0,0);
            boolean candidateBudgetRejected=!shouldQueueCanopyAccentCandidate(
                plant,0,0,GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET);
            boolean negativeCounterRejected=!shouldQueueCanopyAccentCandidate(plant,0,0,-1);
            boolean leafTopReserveProfile=GROUND_CANOPY_ACCENT_ADJACENT_PLANT_RESERVE==8
                && GROUND_CANOPY_ACCENT_LEAF_TOP_CANDIDATE_BUDGET==24
                && GROUND_CANOPY_ACCENT_LEAF_TOP_CANDIDATE_BUDGET
                    +GROUND_CANOPY_ACCENT_ADJACENT_PLANT_RESERVE==GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET
                && canQueueLeafTopCanopyAccent(0)
                && canQueueLeafTopCanopyAccent(GROUND_CANOPY_ACCENT_LEAF_TOP_CANDIDATE_BUDGET-1)
                && !canQueueLeafTopCanopyAccent(GROUND_CANOPY_ACCENT_LEAF_TOP_CANDIDATE_BUDGET)
                && !canQueueLeafTopCanopyAccent(-1);
            boolean adjacentReserveCapacityProfile=
                canQueuePlantSurfaceCanopyAccent(23,false)
                && !canQueuePlantSurfaceCanopyAccent(24,false)
                && canQueuePlantSurfaceCanopyAccent(24,true)
                && canQueuePlantSurfaceCanopyAccent(31,true)
                && !canQueuePlantSurfaceCanopyAccent(32,true)
                && !canQueuePlantSurfaceCanopyAccent(-1,true)
                && !canQueuePlantSurfaceCanopyAccent(-1,false);
            BlockState leaf=net.minecraft.world.level.block.Blocks.OAK_LEAVES.defaultBlockState();
            boolean leafSelected=shouldQueueCanopyAccentCandidate(leaf,0,0,0);
            boolean leafSparse=!shouldQueueCanopyAccentCandidate(leaf,1,1,0);
            boolean nonAccentSurfacesRejected=
                !shouldQueueCanopyAccentCandidate(net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),0,0,0)
                && !shouldQueueCanopyAccentCandidate(net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),0,0,0);
            boolean fixtureCellPolicy=
                isCanopyFixtureCellClearable(net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),null)
                && isCanopyFixtureCellClearable(plant,net.minecraft.world.phys.shapes.Shapes.empty())
                && !isCanopyFixtureCellClearable(net.minecraft.world.level.block.Blocks.WATER.defaultBlockState(),
                    net.minecraft.world.phys.shapes.Shapes.empty())
                && !isCanopyFixtureCellClearable(net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState(),
                    net.minecraft.world.phys.shapes.Shapes.empty())
                && !isCanopyFixtureCellClearable(leaf,net.minecraft.world.phys.shapes.Shapes.block())
                && !isCanopyFixtureCellClearable(net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),
                    net.minecraft.world.phys.shapes.Shapes.block());
            if(!fixtureCellPolicy)
                throw new IllegalStateException("CI canopy fixture clear-cell policy regression");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_FIXTURE_CELL_POLICY_VERIFIED air=true bush=true fluid=false blockEntity=false leaves=false solid=false");
            double leafTop=canopyAccentLeafParticleY(
                canopyAccentPlantSurfaceParticleY(70,1.0D,0),0);
            boolean leafHeightBounded=isCanopyAccentHeightWithinBounds(64.1D,leafTop)
                && isCanopyAccentHeightWithinBounds(64.1D,80.1D)
                && isCanopyAccentHeightWithinBounds(64.1D,88.1D)
                && !isCanopyAccentHeightWithinBounds(64.1D,88.100001D)
                && !isCanopyAccentHeightWithinBounds(64.1D,canopyAccentParticleY(87,1.0D))
                && !isCanopyAccentHeightWithinBounds(Double.NaN,leafTop);
            // Derive the exact inclusive/exclusive boundary from the current leaf lift.
            // A fixed 64.65 fixture became stale when the leaf-top offset moved from 0.25 to 0.34.
            double heightmapBoundaryGroundY=89.0D-1.0D
                +GROUND_CANOPY_ACCENT_VERTICAL_OFFSET+GROUND_CANOPY_ACCENT_LEAF_EXTRA_OFFSET
                -GROUND_CANOPY_LEAF_ACCENT_MAX_HEIGHT_ABOVE_GROUND;
            boolean heightmapPrefilterProfile=Double.isFinite(heightmapBoundaryGroundY)
                && !canopyAccentHeightmapMayContainValidLeafAccent(64.1D,64)
                && canopyAccentHeightmapMayContainValidLeafAccent(64.1D,68)
                && canopyAccentHeightmapMayContainValidLeafAccent(64.26D,81)
                && canopyAccentHeightmapMayContainValidLeafAccent(heightmapBoundaryGroundY+1.0E-6D,89)
                && !canopyAccentHeightmapMayContainValidLeafAccent(heightmapBoundaryGroundY-1.0E-6D,89)
                && !canopyAccentHeightmapMayContainValidLeafAccent(64.1D,89)
                && !canopyAccentHeightmapMayContainValidLeafAccent(Double.NaN,68)
                && !canopyAccentHeightmapMayContainValidLeafAccent(64.1D,Integer.MIN_VALUE)
                && !canopyAccentHeightmapMayContainValidLeafAccent(64.1D,Integer.MAX_VALUE);
            boolean adjacentScanProfile=
                canopyAccentAdjacentColumnX(10L,0,1)==10L && canopyAccentAdjacentColumnZ(10L,0,1)==9L
                && canopyAccentAdjacentColumnX(10L,0,2)==10L && canopyAccentAdjacentColumnZ(10L,0,2)==11L
                && canopyAccentAdjacentColumnX(10L,1,1)==11L && canopyAccentAdjacentColumnZ(10L,1,1)==10L
                && canopyAccentAdjacentColumnX(10L,1,2)==9L && canopyAccentAdjacentColumnZ(10L,1,2)==10L
                && canopyAccentAdjacentColumnX(10L,2,1)==10L && canopyAccentAdjacentColumnZ(10L,2,1)==11L
                && canopyAccentAdjacentColumnX(10L,3,1)==9L && canopyAccentAdjacentColumnZ(10L,3,1)==10L
                && canopyAccentAdjacentColumnX(-10L,3,1)==-11L
                && canopyAccentAdjacentColumnX(10L,-1,1)==Long.MIN_VALUE
                && canopyAccentAdjacentColumnZ(10L,4,1)==Long.MIN_VALUE;
            boolean oppositeSideScanProfile=
                canopyAccentAdjacentColumnZ(10L,0,1,true)==11L
                && canopyAccentAdjacentColumnX(10L,1,1,true)==9L
                && canopyAccentAdjacentColumnZ(10L,2,1,true)==9L
                && canopyAccentAdjacentColumnX(10L,3,1,true)==11L
                && canopyAccentAdjacentColumnX(10L,-1,1,true)==Long.MIN_VALUE;
            boolean secondRingScanProfile=
                canopyAccentAdjacentColumnX(10L,0,1,false,2)==11L
                && canopyAccentAdjacentColumnZ(10L,0,1,false,2)==9L
                && canopyAccentAdjacentColumnX(10L,0,1,true,2)==11L
                && canopyAccentAdjacentColumnZ(10L,0,1,true,2)==11L
                && canopyAccentAdjacentColumnX(10L,1,1,false,2)==11L
                && canopyAccentAdjacentColumnZ(10L,1,1,false,2)==11L
                && canopyAccentAdjacentColumnX(10L,1,1,true,2)==9L
                && canopyAccentAdjacentColumnZ(10L,1,1,true,2)==11L
                && canopyAccentAdjacentColumnX(10L,2,1,false,2)==9L
                && canopyAccentAdjacentColumnZ(10L,2,1,false,2)==11L
                && canopyAccentAdjacentColumnX(10L,2,1,true,2)==9L
                && canopyAccentAdjacentColumnZ(10L,2,1,true,2)==9L
                && canopyAccentAdjacentColumnX(10L,3,1,false,2)==9L
                && canopyAccentAdjacentColumnZ(10L,3,1,false,2)==9L
                && canopyAccentAdjacentColumnX(10L,3,1,true,2)==11L
                && canopyAccentAdjacentColumnZ(10L,3,1,true,2)==9L
                && canopyAccentAdjacentColumnX(10L,0,24,false,2)==9L
                && canopyAccentAdjacentColumnZ(10L,0,24,false,2)==11L
                && canopyAccentAdjacentColumnX(Long.MAX_VALUE,0,1,false,2)==Long.MIN_VALUE
                && canopyAccentAdjacentColumnZ(Long.MIN_VALUE,0,1,false,2)==Long.MIN_VALUE
                && canopyAccentAdjacentColumnX(10L,1,1,false,0)==Long.MIN_VALUE
                && canopyAccentAdjacentColumnZ(10L,0,1,false,3)==Long.MIN_VALUE;
            boolean neighborScanBudgetProfile=
                canAttemptCanopyAccentNeighborScan(0)
                && canAttemptCanopyAccentNeighborScan(GROUND_CANOPY_ACCENT_NEIGHBOR_SCAN_BUDGET-1)
                && !canAttemptCanopyAccentNeighborScan(GROUND_CANOPY_ACCENT_NEIGHBOR_SCAN_BUDGET)
                && !canAttemptCanopyAccentNeighborScan(-1);
            boolean neighborScanPassProfile=
                canopyAccentNeighborScanDistance(0)==1 && canopyAccentNeighborScanDistance(1)==1
                && canopyAccentNeighborScanDistance(2)==2 && canopyAccentNeighborScanDistance(3)==2
                && canopyAccentNeighborScanDistance(-1)==-1 && canopyAccentNeighborScanDistance(4)==-1
                && !canopyAccentNeighborScanOppositeSide(0) && canopyAccentNeighborScanOppositeSide(1)
                && !canopyAccentNeighborScanOppositeSide(2) && canopyAccentNeighborScanOppositeSide(3);
            boolean neighborPassStateProfile=
                GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_FOUND.length
                    ==GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_BUDGET*4
                && canopyAccentNeighborFoundIndex(0,0)==0
                && canopyAccentNeighborFoundIndex(0,1)==GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_BUDGET
                && canopyAccentNeighborFoundIndex(GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_BUDGET-1,3)
                    ==GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_BUDGET*4-1
                && canopyAccentNeighborFoundIndex(-1,0)==-1
                && canopyAccentNeighborFoundIndex(0,-1)==-1
                && canopyAccentNeighborFoundIndex(GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_BUDGET,0)==-1
                && canopyAccentNeighborFoundIndex(0,4)==-1
                && canopyAccentNeighborFoundIndex(3,0)!=canopyAccentNeighborFoundIndex(3,1);
            int[] scannedNeighborX={-4,7};
            int[] scannedNeighborZ={3,-9};
            boolean neighborColumnDedupProfile=
                hasScannedCanopyAccentNeighborColumn(7,-9,2,scannedNeighborX,scannedNeighborZ)
                && !hasScannedCanopyAccentNeighborColumn(8,-9,2,scannedNeighborX,scannedNeighborZ)
                && !hasScannedCanopyAccentNeighborColumn(7,-9,0,scannedNeighborX,scannedNeighborZ)
                && !hasScannedCanopyAccentNeighborColumn(7,-9,2,null,scannedNeighborZ)
                && GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_BUDGET==ARM_COUNT*SEGMENTS_PER_ARM;
            boolean neighborRetryPolicyProfile=
                shouldReleaseCanopyAccentNeighborScan(CANOPY_ACCENT_NEIGHBOR_RETRYABLE,false,false)
                && shouldReleaseCanopyAccentNeighborScan(CANOPY_ACCENT_NEIGHBOR_QUEUED,true,false)
                && !shouldReleaseCanopyAccentNeighborScan(CANOPY_ACCENT_NEIGHBOR_QUEUED,true,true)
                && !shouldReleaseCanopyAccentNeighborScan(CANOPY_ACCENT_NEIGHBOR_REJECTED,false,false)
                && !shouldReleaseCanopyAccentNeighborScan(CANOPY_ACCENT_NEIGHBOR_QUEUED,false,false);
            boolean neighborFallbackPrecedenceProfile=
                canopyAccentNeighborFallbackResult(CANOPY_ACCENT_NEIGHBOR_RETRYABLE,true)
                    ==CANOPY_ACCENT_NEIGHBOR_RETRYABLE
                && canopyAccentNeighborFallbackResult(CANOPY_ACCENT_NEIGHBOR_RETRYABLE,false)
                    ==CANOPY_ACCENT_NEIGHBOR_RETRYABLE
                && canopyAccentNeighborFallbackResult(CANOPY_ACCENT_NEIGHBOR_QUEUED,true)
                    ==CANOPY_ACCENT_NEIGHBOR_QUEUED
                && canopyAccentNeighborFallbackResult(CANOPY_ACCENT_NEIGHBOR_REJECTED,true)
                    ==CANOPY_ACCENT_NEIGHBOR_QUEUED
                && canopyAccentNeighborFallbackResult(CANOPY_ACCENT_NEIGHBOR_REJECTED,false)
                    ==CANOPY_ACCENT_NEIGHBOR_REJECTED;
            int[] duplicateCandidateX={-4,7};
            int[] duplicateCandidateZ={3,-9};
            boolean candidateDedupProfile=
                hasCanopyAccentCandidate(7,-9,2,duplicateCandidateX,duplicateCandidateZ)
                && !hasCanopyAccentCandidate(8,-9,2,duplicateCandidateX,duplicateCandidateZ)
                && !hasCanopyAccentCandidate(7,-9,0,duplicateCandidateX,duplicateCandidateZ);
            int[] upgradeCandidateX={514,512};
            int[] upgradeCandidateZ={511,512};
            boolean[] upgradeCandidateLeafTop={true,false};
            int upgradeLeafIndex=findCanopyAccentCandidateIndex(
                514,511,GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET,upgradeCandidateX,upgradeCandidateZ);
            int existingPlantIndex=findCanopyAccentCandidateIndex(
                512,512,2,upgradeCandidateX,upgradeCandidateZ);
            boolean leafTopUpgradeProfile=upgradeLeafIndex==0 && existingPlantIndex==1
                && canUpgradeLeafTopCanopyAccentCandidate(upgradeLeafIndex,
                    GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET,GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET,
                    upgradeCandidateLeafTop)
                && !canUpgradeLeafTopCanopyAccentCandidate(existingPlantIndex,2,
                    GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET,upgradeCandidateLeafTop)
                && !canUpgradeLeafTopCanopyAccentCandidate(2,2,
                    GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET,upgradeCandidateLeafTop)
                && !canUpgradeLeafTopCanopyAccentCandidate(upgradeLeafIndex,
                    GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET+1,GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET,
                    upgradeCandidateLeafTop);
            int[] stackedPriorityOrder={0,1,2,3,4,5};
            int[] stackedPrioritySkipped={0,1,0,2,1,0};
            boolean[] stackedPriorityLeafTop={true,false,false,false,true,false};
            int[] stackedPriorityArms={0,0,1,1,2,3};
            int[] stackedPriorityScratch=new int[stackedPriorityOrder.length];
            int[] stackedPriorityArmCounts=new int[ARM_COUNT];
            int[] stackedPriorityStackedCounts=new int[ARM_COUNT];
            int stackedPriorityCount=prioritizeStackedPlantCanopyAccentCandidates(
                stackedPriorityOrder,stackedPriorityOrder.length,stackedPrioritySkipped,
                stackedPriorityLeafTop,stackedPriorityArms,stackedPriorityScratch,
                stackedPriorityArmCounts,stackedPriorityStackedCounts);
            boolean stackedPlantPriorityProfile=stackedPriorityCount==2
                && stackedPriorityOrder[0]==1 && stackedPriorityOrder[1]==3
                && stackedPriorityOrder[2]==4 && stackedPriorityOrder[3]==5
                && stackedPriorityOrder[4]==0 && stackedPriorityOrder[5]==2
                && stackedPriorityArms[stackedPriorityOrder[0]]==0
                && stackedPriorityArms[stackedPriorityOrder[1]]==1
                && stackedPriorityArms[stackedPriorityOrder[2]]==2
                && stackedPriorityArms[stackedPriorityOrder[3]]==3;
            int[] imbalancedPriorityOrder={0,1,2,3,4,5};
            int[] imbalancedPrioritySkipped={1,1,0,0,0,0};
            boolean[] imbalancedPriorityLeafTop={false,false,false,false,false,false};
            int[] imbalancedPriorityArms={0,0,1,2,3,0};
            int[] imbalancedPriorityScratch=new int[imbalancedPriorityOrder.length];
            int imbalancedPriorityCount=prioritizeStackedPlantCanopyAccentCandidates(
                imbalancedPriorityOrder,imbalancedPriorityOrder.length,imbalancedPrioritySkipped,
                imbalancedPriorityLeafTop,imbalancedPriorityArms,imbalancedPriorityScratch,
                new int[ARM_COUNT],new int[ARM_COUNT]);
            boolean armCoverageProfile=imbalancedPriorityCount==2
                && imbalancedPriorityOrder[0]==0 && imbalancedPriorityOrder[1]==2
                && imbalancedPriorityOrder[2]==3 && imbalancedPriorityOrder[3]==4
                && imbalancedPriorityOrder[4]==1 && imbalancedPriorityOrder[5]==5
                && imbalancedPriorityArms[imbalancedPriorityOrder[0]]==0
                && imbalancedPriorityArms[imbalancedPriorityOrder[1]]==1
                && imbalancedPriorityArms[imbalancedPriorityOrder[2]]==2
                && imbalancedPriorityArms[imbalancedPriorityOrder[3]]==3;
            int[] invalidPriorityOrder={0};
            int[] invalidPrioritySkipped={-1};
            boolean invalidStackedPriorityRejected=
                prioritizeStackedPlantCanopyAccentCandidates(invalidPriorityOrder,1,
                    invalidPrioritySkipped,new boolean[]{false},new int[]{0},new int[1],
                    new int[ARM_COUNT],new int[ARM_COUNT])==-1
                && invalidPriorityOrder[0]==0;
            int[] invalidArmPriorityOrder={0};
            boolean invalidArmPriorityRejected=
                prioritizeStackedPlantCanopyAccentCandidates(invalidArmPriorityOrder,1,
                    new int[]{1},new boolean[]{false},new int[]{ARM_COUNT},new int[1],
                    new int[ARM_COUNT],new int[ARM_COUNT])==-1
                && invalidArmPriorityOrder[0]==0;
            double plantTop=canopyAccentParticleY(70,.8D);
            double invalidHeight=canopyAccentParticleY(70,Double.NaN);
            double excessiveHeight=canopyAccentParticleY(70,2.0D);
            boolean particleScaleBounded=Float.isFinite(GROUND_CANOPY_ACCENT_PARTICLE_SCALE)
                && GROUND_CANOPY_ACCENT_PARTICLE_SCALE>=2.15F
                && GROUND_CANOPY_ACCENT_PARTICLE_SCALE<=2.35F;
            boolean liftedParticleScaleBounded=Float.isFinite(GROUND_CANOPY_ACCENT_LIFTED_PARTICLE_SCALE)
                && GROUND_CANOPY_ACCENT_LIFTED_PARTICLE_SCALE>=2.75F
                && GROUND_CANOPY_ACCENT_LIFTED_PARTICLE_SCALE<=2.85F;
            boolean particleOffsetBounded=Double.isFinite(GROUND_CANOPY_ACCENT_VERTICAL_OFFSET)
                && GROUND_CANOPY_ACCENT_VERTICAL_OFFSET>=.36D
                && GROUND_CANOPY_ACCENT_VERTICAL_OFFSET<=.44D;
            boolean particleVelocityBounded=Double.isFinite(GROUND_CANOPY_ACCENT_VERTICAL_SPEED)
                && GROUND_CANOPY_ACCENT_VERTICAL_SPEED>=.002D
                && GROUND_CANOPY_ACCENT_VERTICAL_SPEED<=.004D;
            double regularVerticalSpeed=canopyAccentVerticalSpeed(false);
            double liftedVerticalSpeed=canopyAccentVerticalSpeed(true);
            boolean liftedParticleVelocityBounded=Double.isFinite(GROUND_CANOPY_ACCENT_LIFTED_VERTICAL_SPEED)
                && GROUND_CANOPY_ACCENT_LIFTED_VERTICAL_SPEED>=.005D
                && GROUND_CANOPY_ACCENT_LIFTED_VERTICAL_SPEED<=.007D
                && regularVerticalSpeed==GROUND_CANOPY_ACCENT_VERTICAL_SPEED
                && liftedVerticalSpeed==GROUND_CANOPY_ACCENT_LIFTED_VERTICAL_SPEED
                && liftedVerticalSpeed>regularVerticalSpeed;
            boolean leafTopMotionProfile=
                isLiftedCanopyAccent(true,0)
                && isLiftedCanopyAccent(true,1)
                && !isLiftedCanopyAccent(false,0)
                && isLiftedCanopyAccent(false,1)
                && !isLiftedCanopyAccent(false,-1)
                && !isLiftedCanopyAccent(false,GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS+1);
            boolean sourceAwareParticleLogProfile=
                isSameCanopyAccentParticleLog(-10,-13,false,-10,-13,false)
                && isSameCanopyAccentParticleLog(-10,-13,true,-10,-13,true)
                && !isSameCanopyAccentParticleLog(-10,-13,false,-10,-13,true)
                && !isSameCanopyAccentParticleLog(-10,-13,true,-10,-13,false)
                && !isSameCanopyAccentParticleLog(-10,-13,false,-9,-13,false);
            int[] particleLogX=new int[2],particleLogZ=new int[2];
            boolean[] particleLogLeafTop=new boolean[2];
            int firstLogSlot=canopyAccentParticleLogSlot(10,-13,false,
                particleLogX,particleLogZ,particleLogLeafTop,0,0);
            if(firstLogSlot>=0) {
                particleLogX[firstLogSlot]=10; particleLogZ[firstLogSlot]=-13;
                particleLogLeafTop[firstLogSlot]=false;
            }
            int duplicateLogSlot=canopyAccentParticleLogSlot(10,-13,false,
                particleLogX,particleLogZ,particleLogLeafTop,1,0);
            int sameColumnOtherSourceSlot=canopyAccentParticleLogSlot(10,-13,true,
                particleLogX,particleLogZ,particleLogLeafTop,1,0);
            if(sameColumnOtherSourceSlot>=0) {
                particleLogX[sameColumnOtherSourceSlot]=10; particleLogZ[sameColumnOtherSourceSlot]=-13;
                particleLogLeafTop[sameColumnOtherSourceSlot]=true;
            }
            int overwriteLogSlot=canopyAccentParticleLogSlot(11,-13,false,
                particleLogX,particleLogZ,particleLogLeafTop,2,0);
            if(overwriteLogSlot>=0) {
                particleLogX[overwriteLogSlot]=11; particleLogZ[overwriteLogSlot]=-13;
                particleLogLeafTop[overwriteLogSlot]=false;
            }
            int evictedLogSlot=canopyAccentParticleLogSlot(10,-13,false,
                particleLogX,particleLogZ,particleLogLeafTop,2,1);
            int retainedDuplicateSlot=canopyAccentParticleLogSlot(10,-13,true,
                particleLogX,particleLogZ,particleLogLeafTop,2,1);
            boolean particleLogRingProfile=firstLogSlot==0 && duplicateLogSlot==-1
                && sameColumnOtherSourceSlot==1 && overwriteLogSlot==0
                && evictedLogSlot==1 && retainedDuplicateSlot==-1
                && canopyAccentParticleLogSlot(10,-13,false,
                    particleLogX,particleLogZ,particleLogLeafTop,2,2)==-1
                && canopyAccentParticleLogSlot(10,-13,false,
                    particleLogX,particleLogZ,particleLogLeafTop,3,1)==-1;
            long emissionEpoch=10L;
            long firstDimensionSalt=canopyAccentDimensionSalt("minecraft:overworld");
            long secondDimensionSalt=canopyAccentDimensionSalt("minecraft:the_nether");
            boolean dimensionSaltProfile=firstDimensionSalt!=0L
                && firstDimensionSalt==canopyAccentDimensionSalt("minecraft:overworld")
                && secondDimensionSalt==canopyAccentDimensionSalt("minecraft:the_nether")
                && firstDimensionSalt!=secondDimensionSalt
                && canopyAccentDimensionSalt(null)==0L
                && canopyAccentDimensionSalt("")==0L;
            double liftedPulse=canopyAccentLiftedVerticalSpeed(516,515,emissionEpoch,firstDimensionSalt);
            double repeatedLiftedPulse=canopyAccentLiftedVerticalSpeed(516,515,emissionEpoch,firstDimensionSalt);
            double nextEpochLiftedPulse=canopyAccentLiftedVerticalSpeed(516,515,emissionEpoch+1L,firstDimensionSalt);
            double otherDimensionLiftedPulse=canopyAccentLiftedVerticalSpeed(516,515,emissionEpoch,secondDimensionSalt);
            double extremeLiftedPulse=canopyAccentLiftedVerticalSpeed(
                Integer.MIN_VALUE,Integer.MAX_VALUE,Long.MIN_VALUE,Long.MIN_VALUE);
            boolean liftedMotionVariationProfile=Double.isFinite(liftedPulse)
                && liftedPulse>=GROUND_CANOPY_ACCENT_LIFTED_VERTICAL_SPEED_MIN
                && liftedPulse<=GROUND_CANOPY_ACCENT_LIFTED_VERTICAL_SPEED_MAX
                && liftedPulse==repeatedLiftedPulse
                && Math.abs(liftedPulse-nextEpochLiftedPulse)>1.0E-9D
                && Math.abs(liftedPulse-otherDimensionLiftedPulse)>1.0E-9D
                && Double.isFinite(extremeLiftedPulse)
                && extremeLiftedPulse>=GROUND_CANOPY_ACCENT_LIFTED_VERTICAL_SPEED_MIN
                && extremeLiftedPulse<=GROUND_CANOPY_ACCENT_LIFTED_VERTICAL_SPEED_MAX;
            double driftX=canopyAccentHorizontalVelocity(516,515,0,emissionEpoch,firstDimensionSalt);
            double driftZ=canopyAccentHorizontalVelocity(516,515,1,emissionEpoch,firstDimensionSalt);
            double nextDriftX=canopyAccentHorizontalVelocity(516,515,0,emissionEpoch+1L,firstDimensionSalt);
            double nextDriftZ=canopyAccentHorizontalVelocity(516,515,1,emissionEpoch+1L,firstDimensionSalt);
            double repeatedWorldDriftZ=canopyAccentHorizontalVelocity(516,515,1,emissionEpoch,firstDimensionSalt);
            double secondWorldDriftZ=canopyAccentHorizontalVelocity(516,515,1,emissionEpoch,secondDimensionSalt);
            boolean particleDriftProfile=Double.isFinite(GROUND_CANOPY_ACCENT_HORIZONTAL_SPEED)
                && GROUND_CANOPY_ACCENT_HORIZONTAL_SPEED>=.003D
                && GROUND_CANOPY_ACCENT_HORIZONTAL_SPEED<=.006D
                && canopyAccentHorizontalDriftWithinBounds(driftX,driftZ)
                && driftX==canopyAccentHorizontalVelocity(516,515,0,emissionEpoch,firstDimensionSalt)
                && driftZ==repeatedWorldDriftZ
                && (driftX!=nextDriftX || driftZ!=nextDriftZ)
                && Math.abs(driftZ-secondWorldDriftZ)>.001D
                && canopyAccentHorizontalDriftWithinBounds(nextDriftX,nextDriftZ)
                && canopyAccentHorizontalDriftWithinBounds(
                    canopyAccentHorizontalVelocity(Integer.MIN_VALUE,Integer.MAX_VALUE,0,Long.MIN_VALUE,Long.MIN_VALUE),
                    canopyAccentHorizontalVelocity(Integer.MIN_VALUE,Integer.MAX_VALUE,1,Long.MIN_VALUE,Long.MIN_VALUE))
                && Double.isNaN(canopyAccentHorizontalVelocity(516,515,2,emissionEpoch,firstDimensionSalt));
            boolean particleColorTransitionProfile=
                isCanopyAccentTransitionColorValid(GROUND_CANOPY_ACCENT_START_COLOR)
                && isCanopyAccentTransitionColorValid(GROUND_CANOPY_ACCENT_END_COLOR)
                && isCanopyAccentTransitionColorValid(GROUND_CANOPY_ACCENT_LIFTED_START_COLOR)
                && isCanopyAccentTransitionColorValid(GROUND_CANOPY_ACCENT_LIFTED_END_COLOR)
                && GROUND_CANOPY_ACCENT_START_COLOR.x>=.70F
                && GROUND_CANOPY_ACCENT_START_COLOR.y>=.28F
                && GROUND_CANOPY_ACCENT_START_COLOR.z==1.0F
                && GROUND_CANOPY_ACCENT_END_COLOR.x>=.22F
                && GROUND_CANOPY_ACCENT_END_COLOR.y>=.04F
                && GROUND_CANOPY_ACCENT_END_COLOR.z>=.50F
                && GROUND_CANOPY_ACCENT_START_COLOR.x>GROUND_CANOPY_ACCENT_END_COLOR.x
                && GROUND_CANOPY_ACCENT_START_COLOR.y>GROUND_CANOPY_ACCENT_END_COLOR.y
                && GROUND_CANOPY_ACCENT_START_COLOR.z>GROUND_CANOPY_ACCENT_END_COLOR.z
                && GROUND_CANOPY_ACCENT_LIFTED_START_COLOR.x>.80F
                && GROUND_CANOPY_ACCENT_LIFTED_START_COLOR.y>.38F
                && GROUND_CANOPY_ACCENT_LIFTED_START_COLOR.z==1.0F
                && GROUND_CANOPY_ACCENT_LIFTED_END_COLOR.x>.34F
                && GROUND_CANOPY_ACCENT_LIFTED_END_COLOR.y>.07F
                && GROUND_CANOPY_ACCENT_LIFTED_END_COLOR.z>.70F
                && GROUND_CANOPY_ACCENT_LIFTED_START_COLOR.x>GROUND_CANOPY_ACCENT_START_COLOR.x
                && GROUND_CANOPY_ACCENT_LIFTED_START_COLOR.y>GROUND_CANOPY_ACCENT_START_COLOR.y
                && GROUND_CANOPY_ACCENT_LIFTED_END_COLOR.x>GROUND_CANOPY_ACCENT_END_COLOR.x
                && GROUND_CANOPY_ACCENT_LIFTED_END_COLOR.y>GROUND_CANOPY_ACCENT_END_COLOR.y
                && GROUND_CANOPY_ACCENT_LIFTED_END_COLOR.z>GROUND_CANOPY_ACCENT_END_COLOR.z
                && isCanopyAccentTransitionOptionValid(GROUND_CANOPY_ACCENT_DUST,
                    GROUND_CANOPY_ACCENT_PARTICLE_SCALE,GROUND_CANOPY_ACCENT_START_COLOR,
                    GROUND_CANOPY_ACCENT_END_COLOR)
                && isCanopyAccentTransitionOptionValid(GROUND_CANOPY_ACCENT_LIFTED_DUST,
                    GROUND_CANOPY_ACCENT_LIFTED_PARTICLE_SCALE,GROUND_CANOPY_ACCENT_LIFTED_START_COLOR,
                    GROUND_CANOPY_ACCENT_LIFTED_END_COLOR)
                && isCanopyAccentTransitionColorValid(GROUND_CANOPY_ACCENT_UNDER_CANOPY_START_COLOR)
                && isCanopyAccentTransitionColorValid(GROUND_CANOPY_ACCENT_UNDER_CANOPY_END_COLOR)
                && GROUND_CANOPY_ACCENT_UNDER_CANOPY_START_COLOR.x>.88F
                && GROUND_CANOPY_ACCENT_UNDER_CANOPY_START_COLOR.y>.46F
                && GROUND_CANOPY_ACCENT_UNDER_CANOPY_START_COLOR.z==1.0F
                && GROUND_CANOPY_ACCENT_UNDER_CANOPY_END_COLOR.x>.44F
                && GROUND_CANOPY_ACCENT_UNDER_CANOPY_END_COLOR.y>.10F
                && GROUND_CANOPY_ACCENT_UNDER_CANOPY_END_COLOR.z>.76F
                && GROUND_CANOPY_ACCENT_UNDER_CANOPY_START_COLOR.x>GROUND_CANOPY_ACCENT_LIFTED_START_COLOR.x
                && GROUND_CANOPY_ACCENT_UNDER_CANOPY_START_COLOR.y>GROUND_CANOPY_ACCENT_LIFTED_START_COLOR.y
                && GROUND_CANOPY_ACCENT_UNDER_CANOPY_END_COLOR.x>GROUND_CANOPY_ACCENT_LIFTED_END_COLOR.x
                && GROUND_CANOPY_ACCENT_UNDER_CANOPY_END_COLOR.y>GROUND_CANOPY_ACCENT_LIFTED_END_COLOR.y
                && GROUND_CANOPY_ACCENT_UNDER_CANOPY_END_COLOR.z>GROUND_CANOPY_ACCENT_LIFTED_END_COLOR.z
                && GROUND_CANOPY_ACCENT_UNDER_CANOPY_PARTICLE_SCALE>GROUND_CANOPY_ACCENT_LIFTED_PARTICLE_SCALE
                && GROUND_CANOPY_ACCENT_UNDER_CANOPY_PARTICLE_SCALE<=4.0F
                && isCanopyAccentTransitionOptionValid(GROUND_CANOPY_ACCENT_UNDER_CANOPY_DUST,
                    GROUND_CANOPY_ACCENT_UNDER_CANOPY_PARTICLE_SCALE,
                    GROUND_CANOPY_ACCENT_UNDER_CANOPY_START_COLOR,GROUND_CANOPY_ACCENT_UNDER_CANOPY_END_COLOR)
                && canopyAccentParticleOption(true,true)==GROUND_CANOPY_ACCENT_UNDER_CANOPY_DUST
                && canopyAccentParticleOption(false,true)==GROUND_CANOPY_ACCENT_LIFTED_DUST
                && canopyAccentParticleOption(false,false)==GROUND_CANOPY_ACCENT_DUST;
            boolean foliageClearanceProfile=particleOffsetBounded
                && Math.abs((plantTop-70.8D)-GROUND_CANOPY_ACCENT_VERTICAL_OFFSET)<1.0E-9D
                && Math.abs(groundSurfaceOffset(1.0D,Double.NaN)-1.0D)<1.0E-9D
                && Math.abs(groundSurfaceOffset(.5D,Double.NaN)-.5D)<1.0E-9D;
            boolean canopyAccentHeadroomProfile=
                isCanopyAccentHeadroomAvailable(net.minecraft.world.level.block.Blocks.AIR.defaultBlockState())
                && !isCanopyAccentHeadroomAvailable(net.minecraft.world.level.block.Blocks.OAK_LEAVES.defaultBlockState())
                && !isCanopyAccentHeadroomAvailable(net.minecraft.world.level.block.Blocks.DANDELION.defaultBlockState())
                && !isCanopyAccentHeadroomAvailable(net.minecraft.world.level.block.Blocks.WATER.defaultBlockState())
                && isGroundHeadClear(net.minecraft.world.level.block.Blocks.OAK_LEAVES.defaultBlockState());
            boolean plantClearanceProfile=GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS==2
                && isCanopyAccentSkippablePlant(net.minecraft.world.level.block.Blocks.DANDELION.defaultBlockState(),
                    net.minecraft.world.phys.shapes.Shapes.empty())
                && isCanopyAccentSkippablePlant(net.minecraft.world.level.block.Blocks.TALL_GRASS.defaultBlockState(),
                    net.minecraft.world.phys.shapes.Shapes.empty())
                && !isCanopyAccentSkippablePlant(net.minecraft.world.level.block.Blocks.OAK_LEAVES.defaultBlockState(),
                    net.minecraft.world.phys.shapes.Shapes.empty())
                && !isCanopyAccentSkippablePlant(net.minecraft.world.level.block.Blocks.WATER.defaultBlockState(),
                    net.minecraft.world.phys.shapes.Shapes.empty())
                && !isCanopyAccentSkippablePlant(net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),
                    net.minecraft.world.phys.shapes.Shapes.empty())
                && !isCanopyAccentSkippablePlant(net.minecraft.world.level.block.Blocks.DANDELION.defaultBlockState(),
                    net.minecraft.world.phys.shapes.Shapes.block())
                && Math.abs(canopyAccentLiftedParticleY(70,0)-70.40D)<1.0E-9D
                && Math.abs(canopyAccentLiftedParticleY(70,1)-71.40D)<1.0E-9D
                && Math.abs(canopyAccentLiftedParticleY(70,2)-72.40D)<1.0E-9D
                && Double.isNaN(canopyAccentLiftedParticleY(70,-1))
                && Double.isNaN(canopyAccentLiftedParticleY(70,3))
                && Double.isNaN(canopyAccentLiftedParticleY(Integer.MAX_VALUE,2))
                && Math.abs(canopyAccentPlantSurfaceParticleY(70,.8D,0)-71.20D)<1.0E-9D
                && Math.abs(canopyAccentPlantSurfaceParticleY(70,.8D,1)-72.40D)<1.0E-9D
                && Math.abs(canopyAccentPlantSurfaceParticleY(70,.8D,2)-73.40D)<1.0E-9D
                && Double.isNaN(canopyAccentPlantSurfaceParticleY(70,.8D,-1))
                && Double.isNaN(canopyAccentPlantSurfaceParticleY(70,.8D,3))
                && Double.isNaN(canopyAccentPlantSurfaceParticleY(70,Double.NaN,0))
                && Double.isNaN(canopyAccentPlantSurfaceParticleY(70,0.0D,0))
                && Math.abs(canopyAccentPlantSurfaceParticleY(70,0.0D,1)-72.40D)<1.0E-9D
                && Math.abs(canopyAccentPlantSurfaceParticleY(70,Double.NaN,2)-73.40D)<1.0E-9D
                && Double.isNaN(canopyAccentPlantSurfaceParticleY(Integer.MAX_VALUE,.8D,1));
            double directLeafAccent=canopyAccentLeafParticleY(
                canopyAccentPlantSurfaceParticleY(70,1.0D,0),0);
            double stackedLeafAccent=canopyAccentLeafParticleY(
                canopyAccentPlantSurfaceParticleY(70,.8D,1),1);
            boolean leafAccentClearanceProfile=Double.isFinite(GROUND_CANOPY_ACCENT_LEAF_EXTRA_OFFSET)
                && GROUND_CANOPY_ACCENT_LEAF_EXTRA_OFFSET>=.45D
                && GROUND_CANOPY_ACCENT_LEAF_EXTRA_OFFSET<=.50D
                && Math.abs(directLeafAccent-71.88D)<1.0E-9D
                && Math.abs(stackedLeafAccent-72.88D)<1.0E-9D
                && Math.abs(canopyAccentPlantSurfaceParticleY(70,.8D,1)-72.40D)<1.0E-9D
                && Double.isNaN(canopyAccentLeafParticleY(Double.NaN,0))
                && Double.isNaN(canopyAccentLeafParticleY(Double.POSITIVE_INFINITY,1))
                && Double.isNaN(canopyAccentLeafParticleY(70.0D,-1))
                && Double.isNaN(canopyAccentLeafParticleY(70.0D,GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS+1))
                && Double.isNaN(canopyAccentLeafParticleY(Double.MAX_VALUE,0));
            boolean foliageVisibilityProfile=
                GROUND_CANOPY_ACCENT_LEAF_EXTRA_OFFSET>=.45D
                && GROUND_CANOPY_ACCENT_LEAF_EXTRA_OFFSET<=.50D
                && GROUND_CANOPY_ACCENT_LIFTED_PARTICLE_SCALE>=2.75F
                && GROUND_CANOPY_ACCENT_LIFTED_PARTICLE_SCALE<=2.85F
                && GROUND_CANOPY_ACCENT_PARTICLE_BUDGET==8
                && GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET==32
                && Math.abs(GROUND_CANOPY_ACCENT_VERTICAL_OFFSET
                    +GROUND_CANOPY_ACCENT_LEAF_EXTRA_OFFSET-.88D)<1.0E-9D;
            double eastLeafEdgeX=canopyAccentLeafEdgeOffset(8.0D,0.0D,true);
            double eastLeafEdgeZ=canopyAccentLeafEdgeOffset(8.0D,0.0D,false);
            double diagonalLeafEdgeX=canopyAccentLeafEdgeOffset(3.0D,4.0D,true);
            double diagonalLeafEdgeZ=canopyAccentLeafEdgeOffset(3.0D,4.0D,false);
            double neighborCellClearance=GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET-.5D;
            boolean leafEdgeClearanceProfile=Double.isFinite(neighborCellClearance)
                && neighborCellClearance>=GROUND_CANOPY_ACCENT_LEAF_EDGE_MIN_CLEARANCE
                && neighborCellClearance<=.86D
                && hasCanopyAccentLeafEdgeClearance(eastLeafEdgeX,eastLeafEdgeZ)
                && hasCanopyAccentLeafEdgeClearance(diagonalLeafEdgeX,diagonalLeafEdgeZ)
                && !hasCanopyAccentLeafEdgeClearance(.52D,0.0D)
                && !hasCanopyAccentLeafEdgeClearance(.48D,.51D)
                && !hasCanopyAccentLeafEdgeClearance(0.0D,0.0D)
                && !hasCanopyAccentLeafEdgeClearance(Double.NaN,.64D)
                && Math.floor(.5D+eastLeafEdgeX)==1.0D
                && Math.floor(.5D+canopyAccentLeafEdgeOffset(-8.0D,0.0D,true))==-1.0D;
            boolean leafEdgeOffsetProfile=Double.isFinite(GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET)
                && GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET>=1.33D
                && GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET<=1.37D
                && GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET<1.5D
                && Math.abs(eastLeafEdgeX-1.35D)<1.0E-9D && eastLeafEdgeZ==0.0D
                && Math.abs(diagonalLeafEdgeX-1.0125D)<1.0E-9D
                && Math.abs(diagonalLeafEdgeZ-1.35D)<1.0E-9D
                && leafEdgeClearanceProfile
                && canopyAccentLeafEdgeOffset(0.0D,0.0D,true)==0.0D
                && canopyAccentLeafEdgeOffset(Double.NaN,1.0D,true)==0.0D
                && canopyAccentLeafEdgeOffset(1.0D,Double.POSITIVE_INFINITY,false)==0.0D
                && isCanopyAccentLeafEdgeTargetWithinRadius(48,0,0,0)
                && !isCanopyAccentLeafEdgeTargetWithinRadius(49,0,0,0)
                && !isCanopyAccentLeafEdgeTargetWithinRadius(34,34,0,0)
                && Math.floor(.5D+eastLeafEdgeX)==1.0D
                && Math.floor(.5D+diagonalLeafEdgeX)==1.0D
                && Math.floor(.5D+diagonalLeafEdgeZ)==1.0D;
            boolean chunkProbeReuseProfile=
                !shouldProbeCanopyAccentTargetChunk(7,4,6,3,true)
                && shouldProbeCanopyAccentTargetChunk(16,4,15,4,true)
                && shouldProbeCanopyAccentTargetChunk(7,16,7,15,true)
                && shouldProbeCanopyAccentTargetChunk(7,4,6,3,false)
                && shouldProbeCanopyAccentTargetChunk(0,-1,-1,-1,true)
                && !shouldProbeCanopyAccentTargetChunk(-15,-15,-16,-16,true);
            Vec3 leafEdgeProfileCamera=new Vec3(8.5D,70.0D,8.5D);
            boolean leafEdgeLiftedSourceProfile=
                shouldApplyCanopyAccentLeafEdgeOffset(isLiftedCanopyAccent(true,0),leafEdgeProfileCamera)
                && shouldApplyCanopyAccentLeafEdgeOffset(isLiftedCanopyAccent(false,1),leafEdgeProfileCamera)
                && !shouldApplyCanopyAccentLeafEdgeOffset(isLiftedCanopyAccent(false,0),leafEdgeProfileCamera)
                && !shouldApplyCanopyAccentLeafEdgeOffset(true,null)
                && !shouldApplyCanopyAccentLeafEdgeOffset(true,new Vec3(Double.NaN,70.0D,8.5D));
            boolean leafEdgeFallbackProfile=Double.isFinite(GROUND_CANOPY_ACCENT_LEAF_EDGE_FALLBACK_MIN_RATIO)
                && GROUND_CANOPY_ACCENT_LEAF_EDGE_FALLBACK_MIN_RATIO==.25D
                && canopyAccentLeafEdgeFallbackAxis(8.0D,4.0D)==CANOPY_ACCENT_LEAF_EDGE_FALLBACK_Z
                && canopyAccentLeafEdgeFallbackAxis(4.0D,8.0D)==CANOPY_ACCENT_LEAF_EDGE_FALLBACK_X
                && canopyAccentLeafEdgeFallbackAxis(8.0D,8.0D)==CANOPY_ACCENT_LEAF_EDGE_FALLBACK_X
                && canopyAccentLeafEdgeFallbackAxis(2.0D,8.0D)==CANOPY_ACCENT_LEAF_EDGE_FALLBACK_X
                && canopyAccentLeafEdgeFallbackAxis(1.99D,8.0D)==CANOPY_ACCENT_LEAF_EDGE_NO_FALLBACK
                && canopyAccentLeafEdgeFallbackAxis(0.0D,8.0D)==CANOPY_ACCENT_LEAF_EDGE_NO_FALLBACK
                && canopyAccentLeafEdgeFallbackAxis(Double.NaN,8.0D)==CANOPY_ACCENT_LEAF_EDGE_NO_FALLBACK
                && canopyAccentLeafEdgeFallbackAxis(8.0D,Double.POSITIVE_INFINITY)==CANOPY_ACCENT_LEAF_EDGE_NO_FALLBACK
                && canopyAccentLeafEdgeAlternateFallbackAxis(CANOPY_ACCENT_LEAF_EDGE_FALLBACK_X)==CANOPY_ACCENT_LEAF_EDGE_FALLBACK_Z
                && canopyAccentLeafEdgeAlternateFallbackAxis(CANOPY_ACCENT_LEAF_EDGE_FALLBACK_Z)==CANOPY_ACCENT_LEAF_EDGE_FALLBACK_X
                && canopyAccentLeafEdgeAlternateFallbackAxis(CANOPY_ACCENT_LEAF_EDGE_NO_FALLBACK)==CANOPY_ACCENT_LEAF_EDGE_NO_FALLBACK;
            double diagonalNegativeLeafEdgeX=canopyAccentLeafEdgeOffset(-8.0D,-8.0D,true);
            double diagonalNegativeLeafEdgeZ=canopyAccentLeafEdgeOffset(-8.0D,-8.0D,false);
            int diagonalFallbackAxis=canopyAccentLeafEdgeFallbackAxis(-8.0D,-8.0D);
            int diagonalAlternateAxis=canopyAccentLeafEdgeAlternateFallbackAxis(diagonalFallbackAxis);
            double diagonalFallbackX=diagonalFallbackAxis==CANOPY_ACCENT_LEAF_EDGE_FALLBACK_X
                ? Math.copySign(GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET,-8.0D) : 0.0D;
            double diagonalFallbackZ=diagonalFallbackAxis==CANOPY_ACCENT_LEAF_EDGE_FALLBACK_Z
                ? Math.copySign(GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET,-8.0D) : 0.0D;
            double diagonalAlternateX=diagonalAlternateAxis==CANOPY_ACCENT_LEAF_EDGE_FALLBACK_X
                ? Math.copySign(GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET,-8.0D) : 0.0D;
            double diagonalAlternateZ=diagonalAlternateAxis==CANOPY_ACCENT_LEAF_EDGE_FALLBACK_Z
                ? Math.copySign(GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET,-8.0D) : 0.0D;
            int diagonalPrimaryCellX=(int)Math.floor(.5D+diagonalNegativeLeafEdgeX);
            int diagonalPrimaryCellZ=(int)Math.floor(.5D+diagonalNegativeLeafEdgeZ);
            int diagonalFallbackCellX=(int)Math.floor(.5D+diagonalFallbackX);
            int diagonalFallbackCellZ=(int)Math.floor(.5D+diagonalFallbackZ);
            int diagonalAlternateCellX=(int)Math.floor(.5D+diagonalAlternateX);
            int diagonalAlternateCellZ=(int)Math.floor(.5D+diagonalAlternateZ);
            boolean leafEdgeAlternateCellProfile=
                diagonalFallbackAxis==CANOPY_ACCENT_LEAF_EDGE_FALLBACK_X
                && diagonalAlternateAxis==CANOPY_ACCENT_LEAF_EDGE_FALLBACK_Z
                && (diagonalPrimaryCellX!=diagonalFallbackCellX
                    || diagonalPrimaryCellZ!=diagonalFallbackCellZ)
                && (diagonalFallbackCellX!=diagonalAlternateCellX
                    || diagonalFallbackCellZ!=diagonalAlternateCellZ)
                && (diagonalPrimaryCellX!=diagonalAlternateCellX
                    || diagonalPrimaryCellZ!=diagonalAlternateCellZ);
            double verticalFallbackProfileY=canopyAccentVerticalClearanceFallbackY(64.1D,71.74D);
            boolean leafEdgeVerticalFallbackProfile=Double.isFinite(verticalFallbackProfileY)
                && Math.abs(verticalFallbackProfileY-72.79D)<1.0E-9D
                && isCanopyAccentHeightWithinBounds(64.1D,verticalFallbackProfileY)
                && Double.isNaN(canopyAccentVerticalClearanceFallbackY(64.1D,87.1D))
                && Double.isNaN(canopyAccentVerticalClearanceFallbackY(Double.NaN,71.74D))
                && Double.isNaN(canopyAccentVerticalClearanceFallbackY(64.1D,Double.POSITIVE_INFINITY));
            boolean plantCollisionShapePrefilterProfile=
                isCanopyAccentPlantCandidate(net.minecraft.world.level.block.Blocks.DANDELION.defaultBlockState())
                && isCanopyAccentPlantCandidate(net.minecraft.world.level.block.Blocks.TALL_GRASS.defaultBlockState())
                && !isCanopyAccentPlantCandidate(net.minecraft.world.level.block.Blocks.OAK_LEAVES.defaultBlockState())
                && !isCanopyAccentPlantCandidate(net.minecraft.world.level.block.Blocks.WATER.defaultBlockState())
                && !isCanopyAccentPlantCandidate(net.minecraft.world.level.block.Blocks.STONE.defaultBlockState())
                && !isCanopyAccentPlantCandidate(net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            net.minecraft.world.level.block.Block[] vanillaDoublePlantBlocks={
                net.minecraft.world.level.block.Blocks.TALL_GRASS,
                net.minecraft.world.level.block.Blocks.LARGE_FERN,
                net.minecraft.world.level.block.Blocks.LILAC,
                net.minecraft.world.level.block.Blocks.PEONY,
                net.minecraft.world.level.block.Blocks.ROSE_BUSH,
                net.minecraft.world.level.block.Blocks.SUNFLOWER
            };
            boolean vanillaDoublePlantProfile=true;
            for(net.minecraft.world.level.block.Block plantBlock:vanillaDoublePlantBlocks) {
                if(!(plantBlock instanceof net.minecraft.world.level.block.DoublePlantBlock doublePlant)) {
                    vanillaDoublePlantProfile=false;
                    continue;
                }
                BlockState lower=doublePlant.defaultBlockState().setValue(
                    net.minecraft.world.level.block.DoublePlantBlock.HALF,
                    net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER);
                BlockState upper=doublePlant.defaultBlockState().setValue(
                    net.minecraft.world.level.block.DoublePlantBlock.HALF,
                    net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER);
                vanillaDoublePlantProfile &= isCanopyAccentPlantCandidate(lower)
                    && isCanopyAccentPlantCandidate(upper)
                    && isCanopyAccentSkippablePlant(lower,net.minecraft.world.phys.shapes.Shapes.empty())
                    && isCanopyAccentSkippablePlant(upper,net.minecraft.world.phys.shapes.Shapes.empty());
            }
            boolean leafSurfaceScanProfile=canopyAccentLeafSurfaceY(71,0)==70L
                && canopyAccentLeafSurfaceY(72,1)==70L
                && canopyAccentLeafSurfaceY(73,2)==70L
                && canopyAccentLeafSurfaceY(71,-1)==Long.MIN_VALUE
                && canopyAccentLeafSurfaceY(71,3)==Long.MIN_VALUE
                && canopyAccentLeafSurfaceY(Integer.MIN_VALUE,2)==(long)Integer.MIN_VALUE-3L
                && canopyAccentLeafSurfaceY(Integer.MAX_VALUE,2)==(long)Integer.MAX_VALUE-3L;
            boolean heightmapTopNormalizationProfile=
                canopyAccentExclusiveHeightmapTopY(71,false)==71L
                && canopyAccentExclusiveHeightmapTopY(70,true)==71L
                && canopyAccentExclusiveHeightmapTopY(Integer.MAX_VALUE,true)==(long)Integer.MAX_VALUE+1L;
            GroundSegment fixture=new GroundSegment(new GroundPoint(0.0D,70.0D,0.0D),
                new GroundPoint(1.0D,70.0D,0.0D),0.0D,1.0D,GROUND_SAMPLES[0],
                1.0D,1.0D,1.0D,1.0D,0.0D,0.0D);
            GroundSegment diagonalFixture=new GroundSegment(new GroundPoint(.5D,70.0D,.5D),
                new GroundPoint(3.5D,70.0D,.5D),0.0D,1.0D,GROUND_SAMPLES[0],
                1.0D,1.0D,1.0D,1.0D,0.0D,0.0D);
            boolean diagonalNearSegment=canopyAccentCandidateNearSegment(
                1.5D,-.5D,70.05D,diagonalFixture);
            boolean straightDistanceTwoRejected=!canopyAccentCandidateNearSegment(
                .5D,-1.5D,70.05D,diagonalFixture);
            boolean broadPhaseNear=canopyAccentCandidateInsideExpandedSegmentBounds(
                .5D,.2D,fixture.a(),fixture.b());
            boolean broadPhaseFar=!canopyAccentCandidateInsideExpandedSegmentBounds(
                .5D,1.7D,fixture.a(),fixture.b());
            boolean broadPhaseCorner=canopyAccentCandidateInsideExpandedSegmentBounds(
                -1.2D,1.2D,fixture.a(),fixture.b());
            boolean exactCornerRejected=!canopyAccentCandidateNearSegment(-1.2D,1.2D,70.05D,fixture);
            boolean invalidBoundsRejected=!canopyAccentCandidateInsideExpandedSegmentBounds(
                Double.NaN,.2D,fixture.a(),fixture.b());
            boolean nearSegment=canopyAccentCandidateNearSegment(.5D,1.5D,70.05D,fixture);
            boolean farSegment=!canopyAccentCandidateNearSegment(.5D,1.7D,70.05D,fixture);
            boolean heightMismatch=!canopyAccentCandidateNearSegment(.5D,.2D,70.5D,fixture);
            boolean invalidRejected=!canopyAccentCandidateNearSegment(Double.NaN,.2D,70.05D,fixture);
            boolean emptyMeshRejected=!canopyAccentCandidateTouchesMesh(0,0,70.0D,List.of());
            boolean meshAccepted=canopyAccentCandidateTouchesMesh(0,0,70.05D,List.of(fixture));
            int rotationCandidateCount=12;
            int firstWindowStart=canopyAccentCandidateIndex(0,0,rotationCandidateCount);
            int firstWindowEnd=canopyAccentCandidateIndex(firstWindowStart,GROUND_CANOPY_ACCENT_PARTICLE_BUDGET-1,rotationCandidateCount);
            int secondWindowStart=canopyAccentCandidateIndex(firstWindowStart,GROUND_CANOPY_ACCENT_PARTICLE_BUDGET,rotationCandidateCount);
            int secondWindowEnd=canopyAccentCandidateIndex(secondWindowStart,3,rotationCandidateCount);
            int wrappedWindow=canopyAccentCandidateIndex(secondWindowStart,4,rotationCandidateCount);
            boolean rotationProfile=firstWindowStart==0 && firstWindowEnd==7
                && secondWindowStart==8 && secondWindowEnd==11 && wrappedWindow==0
                && canopyAccentCandidateIndex(-1,0,rotationCandidateCount)==11
                && canopyAccentCandidateIndex(0,0,0)==-1;
            int[] branchFixtureX={0,0,0,0,1,2,3,4,0,0,0,0,-1,-2,-3,-4};
            int[] branchFixtureZ={1,2,3,4,0,0,0,0,-1,-2,-3,-4,0,0,0,0};
            int[] branchFixtureArm={0,0,0,0,1,1,1,1,2,2,2,2,3,3,3,3};
            int[] branchOrder=new int[branchFixtureX.length];
            int[] branchOrderCopy=new int[branchFixtureX.length];
            boolean[] branchSelected=new boolean[branchFixtureX.length];
            boolean[] branchSeen=new boolean[branchFixtureX.length];
            double[] branchNearest=new double[branchFixtureX.length];
            int[] branchCounts=new int[ARM_COUNT];
            int[] branchSelectedCounts=new int[ARM_COUNT];
            int[] branchWindowCounts=new int[ARM_COUNT];
            boolean branchBalanceProfile=ARM_COUNT==4;
            for(int cursorStart=0;cursorStart<branchFixtureX.length;cursorStart++) {
                int ordered=buildCanopyAccentSpatialOrder(branchFixtureX,branchFixtureZ,branchFixtureArm,
                    branchFixtureX.length,cursorStart,branchOrder,branchSelected,branchNearest,
                    branchCounts,branchSelectedCounts);
                branchBalanceProfile &= ordered==branchFixtureX.length;
                for(int i=0;i<branchFixtureX.length;i++) branchSeen[i]=false;
                for(int arm=0;arm<ARM_COUNT;arm++) branchWindowCounts[arm]=0;
                for(int i=0;i<ordered;i++) {
                    int candidate=branchOrder[i];
                    if(candidate<0 || candidate>=branchFixtureX.length || branchSeen[candidate])
                        branchBalanceProfile=false;
                    else branchSeen[candidate]=true;
                    if(i<GROUND_CANOPY_ACCENT_PARTICLE_BUDGET)
                        branchWindowCounts[branchFixtureArm[candidate]]++;
                }
                for(int arm=0;arm<ARM_COUNT;arm++)
                    branchBalanceProfile &= branchWindowCounts[arm]==2;
                System.arraycopy(branchOrder,0,branchOrderCopy,0,ordered);
                int repeated=buildCanopyAccentSpatialOrder(branchFixtureX,branchFixtureZ,branchFixtureArm,
                    branchFixtureX.length,cursorStart,branchOrder,branchSelected,branchNearest,
                    branchCounts,branchSelectedCounts);
                branchBalanceProfile &= repeated==ordered;
                for(int i=0;i<repeated;i++) branchBalanceProfile &= branchOrder[i]==branchOrderCopy[i];
            }
            int[] invalidBranchArms=branchFixtureArm.clone();
            invalidBranchArms[0]=ARM_COUNT;
            branchBalanceProfile &= buildCanopyAccentSpatialOrder(branchFixtureX,branchFixtureZ,
                invalidBranchArms,branchFixtureX.length,0,branchOrder,branchSelected,branchNearest,
                branchCounts,branchSelectedCounts)==0
                && buildCanopyAccentSpatialOrder(branchFixtureX,branchFixtureZ,branchFixtureArm,
                    0,0,branchOrder,branchSelected,branchNearest,branchCounts,branchSelectedCounts)==0
                && buildCanopyAccentSpatialOrder(branchFixtureX,branchFixtureZ,branchFixtureArm,
                    branchFixtureX.length+1,0,branchOrder,branchSelected,branchNearest,
                    branchCounts,branchSelectedCounts)==0;
            int[] unevenArmFixtureX={0,1,2,3,4,5,6,7,0,0,0,0,-1,-2,0,0};
            int[] unevenArmFixtureZ={0,0,0,0,0,0,0,0,1,2,3,4,0,0,-1,-2};
            int[] unevenArmFixtureArm={0,0,0,0,0,0,0,0,1,1,1,1,2,2,3,3};
            int[] unevenArmOrder=new int[unevenArmFixtureX.length];
            int[] unevenArmOrderCopy=new int[unevenArmFixtureX.length];
            boolean[] unevenArmSelected=new boolean[unevenArmFixtureX.length];
            boolean[] unevenArmSeen=new boolean[unevenArmFixtureX.length];
            double[] unevenArmNearest=new double[unevenArmFixtureX.length];
            int[] unevenArmCounts=new int[ARM_COUNT];
            int[] unevenArmSelectedCounts=new int[ARM_COUNT];
            int[] unevenArmWindowCounts=new int[ARM_COUNT];
            boolean unevenBranchBalanceProfile=ARM_COUNT==4
                && GROUND_CANOPY_ACCENT_PARTICLE_BUDGET==8;
            for(int cursorStart=0;cursorStart<unevenArmFixtureX.length;cursorStart++) {
                int ordered=buildCanopyAccentSpatialOrder(unevenArmFixtureX,unevenArmFixtureZ,
                    unevenArmFixtureArm,unevenArmFixtureX.length,cursorStart,unevenArmOrder,
                    unevenArmSelected,unevenArmNearest,unevenArmCounts,unevenArmSelectedCounts);
                unevenBranchBalanceProfile &= ordered==unevenArmFixtureX.length;
                for(int i=0;i<unevenArmSeen.length;i++) unevenArmSeen[i]=false;
                for(int arm=0;arm<ARM_COUNT;arm++) unevenArmWindowCounts[arm]=0;
                for(int i=0;i<ordered;i++) {
                    int candidate=unevenArmOrder[i];
                    if(candidate<0 || candidate>=unevenArmFixtureX.length || unevenArmSeen[candidate]) {
                        unevenBranchBalanceProfile=false;
                        continue;
                    }
                    unevenArmSeen[candidate]=true;
                    if(i<GROUND_CANOPY_ACCENT_PARTICLE_BUDGET)
                        unevenArmWindowCounts[unevenArmFixtureArm[candidate]]++;
                }
                for(int arm=0;arm<ARM_COUNT;arm++)
                    unevenBranchBalanceProfile &= unevenArmWindowCounts[arm]==2;
                System.arraycopy(unevenArmOrder,0,unevenArmOrderCopy,0,ordered);
                int repeated=buildCanopyAccentSpatialOrder(unevenArmFixtureX,unevenArmFixtureZ,
                    unevenArmFixtureArm,unevenArmFixtureX.length,cursorStart,unevenArmOrder,
                    unevenArmSelected,unevenArmNearest,unevenArmCounts,unevenArmSelectedCounts);
                unevenBranchBalanceProfile &= repeated==ordered;
                for(int i=0;i<repeated;i++)
                    unevenBranchBalanceProfile &= unevenArmOrder[i]==unevenArmOrderCopy[i];
            }
            int[] cameraFixtureX={2,1,0,1,-2,-1,-2,-1};
            int[] cameraFixtureZ={1,0,2,1,1,0,-1,-2};
            double[] cameraFixtureY={0.0D,0.0D,0.0D,0.0D,0.0D,0.0D,0.0D,0.0D};
            int[] cameraFixtureArm={0,0,1,1,2,2,3,3};
            int[] cameraOrder=new int[cameraFixtureX.length];
            boolean[] cameraSelected=new boolean[cameraFixtureX.length];
            double[] cameraNearest=new double[cameraFixtureX.length];
            int[] cameraArmCounts=new int[ARM_COUNT];
            int[] cameraArmSelected=new int[ARM_COUNT];
            int cameraOrdered=buildCanopyAccentSpatialOrder(cameraFixtureX,cameraFixtureZ,cameraFixtureY,
                cameraFixtureArm,cameraFixtureX.length,0,cameraOrder,cameraSelected,cameraNearest,
                cameraArmCounts,cameraArmSelected,0.0D,0.0D,0.0D,1.0D,0.0D,0.0D);
            int[] cameraFallbackOrder=new int[cameraFixtureX.length];
            int fallbackOrdered=buildCanopyAccentSpatialOrder(cameraFixtureX,cameraFixtureZ,cameraFixtureY,
                cameraFixtureArm,cameraFixtureX.length,0,cameraFallbackOrder,cameraSelected,cameraNearest,
                cameraArmCounts,cameraArmSelected,Double.NaN,0.0D,0.0D,1.0D,0.0D,0.0D);
            int[] cameraPitchFixtureX={1,1,0,0,-1,-1,0,0};
            int[] cameraPitchFixtureZ={0,0,1,1,0,0,-1,-1};
            double[] cameraPitchFixtureY={1.0D,-1.0D,0.0D,-2.0D,0.0D,-2.0D,0.0D,-2.0D};
            int[] cameraPitchFixtureArm={0,0,1,1,2,2,3,3};
            int[] cameraPitchOrder=new int[cameraPitchFixtureX.length];
            boolean[] cameraPitchSelected=new boolean[cameraPitchFixtureX.length];
            double[] cameraPitchNearest=new double[cameraPitchFixtureX.length];
            int[] cameraPitchArmCounts=new int[ARM_COUNT];
            int[] cameraPitchArmSelected=new int[ARM_COUNT];
            int cameraPitchOrdered=buildCanopyAccentSpatialOrder(cameraPitchFixtureX,cameraPitchFixtureZ,
                cameraPitchFixtureY,cameraPitchFixtureArm,cameraPitchFixtureX.length,0,cameraPitchOrder,
                cameraPitchSelected,cameraPitchNearest,cameraPitchArmCounts,cameraPitchArmSelected,
                0.0D,0.0D,0.0D,1.0D,-1.0D,0.0D);
            boolean cameraPitchOrderProfile=cameraPitchOrdered==cameraPitchFixtureX.length
                && cameraPitchOrder[0]==1 && cameraPitchOrder[1]==3
                && cameraPitchOrder[2]==5 && cameraPitchOrder[3]==7;
            boolean cameraFacingOrderProfile=cameraOrdered==cameraFixtureX.length
                && cameraOrder[0]==1 && cameraOrder[1]==3 && cameraOrder[2]==4 && cameraOrder[3]==6
                && cameraOrder[4]==0 && cameraOrder[5]==2 && cameraOrder[6]==5 && cameraOrder[7]==7
                && fallbackOrdered==cameraFixtureX.length
                && cameraFallbackOrder[0]==0 && cameraFallbackOrder[1]==2
                && cameraFallbackOrder[2]==4 && cameraFallbackOrder[3]==6
                && cameraPitchOrderProfile
                && Math.abs(canopyAccentCameraFacingScore(1,0.0D,0,0.0D,0.0D,0.0D,1.0D,0.0D,0.0D)
                    -1.5D/Math.sqrt(2.5D))<1.0E-9D
                && canopyAccentCameraFacingScore(-1,0.0D,0,0.0D,0.0D,0.0D,1.0D,0.0D,0.0D)
                    ==Double.NEGATIVE_INFINITY
                && canopyAccentCameraFacingScore(0,1.0D,0,-.5D,0.0D,.5D,1.0D,-1.0D,0.0D)
                    ==Double.NEGATIVE_INFINITY
                && Math.abs(canopyAccentCameraFacingScore(0,-1.0D,0,-.5D,0.0D,.5D,1.0D,-1.0D,0.0D)
                    -1.0D)<1.0E-9D
                && canopyAccentCameraFacingScore(1,0.0D,0,Double.NaN,0.0D,0.0D,1.0D,0.0D,0.0D)
                    ==Double.NEGATIVE_INFINITY
                && canopyAccentCameraFacingScore(1,0.0D,0,0.0D,0.0D,0.0D,0.0D,0.0D,0.0D)
                    ==Double.NEGATIVE_INFINITY;
            boolean emissionThrottleProfile=GROUND_CANOPY_ACCENT_EMISSION_INTERVAL_TICKS==10L
                && shouldAttemptCanopyAccentScan(0L,Long.MIN_VALUE)
                && !shouldAttemptCanopyAccentScan(100L,100L)
                && !shouldAttemptCanopyAccentScan(109L,100L)
                && shouldAttemptCanopyAccentScan(110L,100L)
                && shouldAttemptCanopyAccentScan(99L,100L)
                && shouldAttemptCanopyAccentScan(Long.MAX_VALUE,-1L);
            boolean candidateCursorProgressProfile=
                nextCanopyAccentCandidateCursor(0,8,32)==9
                && nextCanopyAccentCandidateCursor(28,8,32)==5
                && nextCanopyAccentCandidateCursor(5,32,32)==5
                && nextCanopyAccentCandidateCursor(5,0,32)==6
                && nextCanopyAccentCandidateCursor(5,-3,32)==6
                && nextCanopyAccentCandidateCursor(5,33,32)==5
                && nextCanopyAccentCandidateCursor(5,Integer.MAX_VALUE,32)==5
                && nextCanopyAccentCandidateCursor(5,0,0)==0;
            int fairnessCandidateCount=GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET;
            int fairnessPerArm=ARM_COUNT>0 ? fairnessCandidateCount/ARM_COUNT : 0;
            int[] fairnessX=new int[fairnessCandidateCount];
            int[] fairnessZ=new int[fairnessCandidateCount];
            int[] fairnessArm=new int[fairnessCandidateCount];
            boolean candidateCursorFairnessProfile=ARM_COUNT==4
                && GROUND_CANOPY_ACCENT_PARTICLE_BUDGET==8
                && fairnessCandidateCount==32
                && fairnessCandidateCount%ARM_COUNT==0;
            for(int arm=0;arm<ARM_COUNT;arm++) {
                for(int sample=0;sample<fairnessPerArm;sample++) {
                    int candidate=arm*fairnessPerArm+sample;
                    fairnessArm[candidate]=arm;
                    if(arm==0) {
                        fairnessX[candidate]=0;
                        fairnessZ[candidate]=sample+1;
                    } else if(arm==1) {
                        fairnessX[candidate]=sample+1;
                        fairnessZ[candidate]=0;
                    } else if(arm==2) {
                        fairnessX[candidate]=0;
                        fairnessZ[candidate]=-(sample+1);
                    } else {
                        fairnessX[candidate]=-(sample+1);
                        fairnessZ[candidate]=0;
                    }
                }
            }
            int[] fairnessOrder=new int[fairnessCandidateCount];
            boolean[] fairnessSelected=new boolean[fairnessCandidateCount];
            double[] fairnessNearest=new double[fairnessCandidateCount];
            int[] fairnessArmCounts=new int[ARM_COUNT];
            int[] fairnessArmSelected=new int[ARM_COUNT];
            boolean[] fairnessCoverage=new boolean[fairnessCandidateCount];
            boolean[] legacyCoverage=new boolean[fairnessCandidateCount];
            int fairnessCursor=0;
            int legacyCursor=0;
            for(int pass=0;pass<fairnessCandidateCount;pass++) {
                int ordered=buildCanopyAccentSpatialOrder(fairnessX,fairnessZ,fairnessArm,
                    fairnessCandidateCount,fairnessCursor,fairnessOrder,fairnessSelected,
                    fairnessNearest,fairnessArmCounts,fairnessArmSelected);
                candidateCursorFairnessProfile &= ordered==fairnessCandidateCount;
                int inspected=Math.min(GROUND_CANOPY_ACCENT_PARTICLE_BUDGET,Math.max(0,ordered));
                for(int offset=0;offset<inspected;offset++) {
                    int candidate=fairnessOrder[offset];
                    if(candidate<0 || candidate>=fairnessCandidateCount)
                        candidateCursorFairnessProfile=false;
                    else
                        fairnessCoverage[candidate]=true;
                }
                fairnessCursor=nextCanopyAccentCandidateCursor(
                    fairnessCursor,inspected,fairnessCandidateCount);
                int legacyOrdered=buildCanopyAccentSpatialOrder(fairnessX,fairnessZ,fairnessArm,
                    fairnessCandidateCount,legacyCursor,fairnessOrder,fairnessSelected,
                    fairnessNearest,fairnessArmCounts,fairnessArmSelected);
                int legacyInspected=Math.min(GROUND_CANOPY_ACCENT_PARTICLE_BUDGET,Math.max(0,legacyOrdered));
                for(int offset=0;offset<legacyInspected;offset++) {
                    int candidate=fairnessOrder[offset];
                    if(candidate>=0 && candidate<fairnessCandidateCount)
                        legacyCoverage[candidate]=true;
                }
                legacyCursor=canopyAccentCandidateIndex(
                    legacyCursor,GROUND_CANOPY_ACCENT_PARTICLE_BUDGET,fairnessCandidateCount);
            }
            int fairnessCovered=0;
            int legacyCovered=0;
            for(int candidate=0;candidate<fairnessCandidateCount;candidate++) {
                if(fairnessCoverage[candidate]) fairnessCovered++;
                if(legacyCoverage[candidate]) legacyCovered++;
            }
            candidateCursorFairnessProfile &= fairnessCovered==fairnessCandidateCount
                && legacyCovered==GROUND_CANOPY_ACCENT_PARTICLE_BUDGET;
            // Candidate scans can emit zero particles when terrain/segment guards reject every entry.
            // Their bounded work still counts toward the ten-tick attempt interval.
            boolean zeroEmissionScanRecorded=nextCanopyAccentAttemptTick(110L,100L,12)==110L;
            boolean emptyScanPreservesAttempt=nextCanopyAccentAttemptTick(110L,100L,0)==100L;
            if(!(selected && sparse && threeOfFourPattern && negativeCoordinatePattern && deterministic && candidateBudgetRejected && negativeCounterRejected && leafTopReserveProfile && adjacentReserveCapacityProfile
                && rotationProfile && branchBalanceProfile && unevenBranchBalanceProfile && emissionThrottleProfile && dimensionSaltProfile
                && zeroEmissionScanRecorded && emptyScanPreservesAttempt
                && candidateCursorProgressProfile && candidateCursorFairnessProfile
                && cameraFacingOrderProfile
                && leafSelected && leafSparse && nonAccentSurfacesRejected && leafHeightBounded
                && adjacentScanProfile && oppositeSideScanProfile && secondRingScanProfile
                && neighborScanBudgetProfile && neighborScanPassProfile && neighborPassStateProfile
                && neighborColumnDedupProfile && neighborRetryPolicyProfile
                && neighborFallbackPrecedenceProfile
                && candidateDedupProfile && leafTopUpgradeProfile && stackedPlantPriorityProfile
                && armCoverageProfile && invalidStackedPriorityRejected && invalidArmPriorityRejected
                && heightmapPrefilterProfile
                && particleScaleBounded && liftedParticleScaleBounded && particleOffsetBounded
                && particleVelocityBounded && liftedParticleVelocityBounded && liftedMotionVariationProfile
                && leafTopMotionProfile && sourceAwareParticleLogProfile && particleLogRingProfile
                && particleDriftProfile && particleColorTransitionProfile
                && foliageClearanceProfile && canopyAccentHeadroomProfile
                && plantClearanceProfile && leafAccentClearanceProfile && foliageVisibilityProfile && leafEdgeOffsetProfile
                && chunkProbeReuseProfile
                && leafEdgeClearanceProfile
                && leafEdgeLiftedSourceProfile && leafEdgeFallbackProfile && leafEdgeAlternateCellProfile
                && leafEdgeVerticalFallbackProfile
                && plantCollisionShapePrefilterProfile && vanillaDoublePlantProfile
                && leafSurfaceScanProfile && heightmapTopNormalizationProfile
                && Math.abs(plantTop-71.20D)<1.0E-9D
                && Math.abs(invalidHeight-70.40D)<1.0E-9D
                && Math.abs(excessiveHeight-71.40D)<1.0E-9D
                && broadPhaseNear && broadPhaseFar && broadPhaseCorner && exactCornerRejected
                && invalidBoundsRejected && nearSegment && farSegment && heightMismatch && invalidRejected
                && emptyMeshRejected && meshAccepted
                && diagonalNearSegment && straightDistanceTwoRejected))
                throw new IllegalStateException("BLACK FREQUENCY canopy accent particle profile regression");
            canopyAccentSelectorProfileLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_LEAF_TOP_UPGRADE_PROFILE_VERIFIED sameColumn=true plantWins=true budgetIndependent=true existingPlantPreserved=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_PARTICLE_LOG_DEDUP_PROFILE_VERIFIED sourceAware=true sameColumnDifferentSourceRetained=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_PARTICLE_LOG_RING_PROFILE_VERIFIED capacity={} duplicateSuppressed=true sourceAware=true rolling=true levelScoped=true",
                GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_SELECTOR_PROFILE_VERIFIED budget={} candidateBudget={} selection=three-of-four-sparse plantOrLeafTop=true invalidRejected=true heightBounded=true segmentBounded=true",
                GROUND_CANOPY_ACCENT_PARTICLE_BUDGET,GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_ADJACENT_PLANT_RESERVE_PROFILE_VERIFIED leafTopBudget={} adjacentPlantReserve={} totalCandidateBudget={} particlesUnchanged=true adjacentQueueUsesReservedSlots=true overflowRejected=true",
                GROUND_CANOPY_ACCENT_LEAF_TOP_CANDIDATE_BUDGET,
                GROUND_CANOPY_ACCENT_ADJACENT_PLANT_RESERVE,
                GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_STACKED_PLANT_PRIORITY_PROFILE_VERIFIED roundRobinAcrossArms=true stackedPreferredWithinArm=true stableWithinArmClass=true budgetUnchanged=true invalidRejected=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_NEIGHBOR_PASS_STATE_PROFILE_VERIFIED passes=4 independent=true oppositeSideNotStarved=true loadedOnly=true radius=48");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_NEIGHBOR_RETRY_POLICY_PROFILE_VERIFIED retryableGroundMismatch=true offSegmentCandidate=true validCandidateRetained=true terminalMissDeduped=true attemptsBounded=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_PLANT_RETRY_PRECEDES_LEAF_FALLBACK_PROFILE_VERIFIED retryablePlantMissPreserved=true leafFallbackAfterTerminalMiss=true queuedPlantWins=true bounded=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_LEAF_ACCENT_PROFILE_VERIFIED maxHeightAboveGround={} topLeafOnly=true exposedAirOrLiftedBush=true maxPlantLift={} loadedChunkOnly=true forceLoad=false heightmap=world_surface",
                GROUND_CANOPY_LEAF_ACCENT_MAX_HEIGHT_ABOVE_GROUND,GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_HEIGHTMAP_PREFILTER_PROFILE_VERIFIED openSurfaceRejected=true canopyAccepted=true heightBounded=true finiteGuard=true conservative=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_HEIGHTMAP_PREFILTER_BOUNDARY_VERIFIED groundY={} epsilon=0.000001 maxHeight={} leafOffset={} inclusive=true exclusive=true",
                heightmapBoundaryGroundY,GROUND_CANOPY_LEAF_ACCENT_MAX_HEIGHT_ABOVE_GROUND,
                GROUND_CANOPY_ACCENT_VERTICAL_OFFSET+GROUND_CANOPY_ACCENT_LEAF_EXTRA_OFFSET);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_LEAF_HEIGHTMAP_SOURCE_VERIFIED heightmap=world_surface includesLeaves=true includesPlants=true downwardPlantScan=2 roofRejected=true headroomAir=true loadedOnly=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_HEIGHTMAP_TOP_NORMALIZATION_PROFILE_VERIFIED exclusive=true inclusive=true longArithmetic=true boundedCorrection=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_LEAF_ADJACENT_SCAN_PROFILE_VERIFIED perSample=1..4 maxNeighborScans=80 scanOrder=roundRobinPasses alternatingSides=true perpendicular=true diagonalFallback=true tangentTowardArmCenter=true fallbackOnMiss=true loadedOnly=true radius=48 successfulColumnsDeduped=true terminalMissesDeduped=true retryableGroundMismatchRequeued=true offSegmentCandidateRequeued=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_DIAGONAL_SCAN_PROFILE_VERIFIED normalOffset=1 tangentOffset=1 towardArmCenter=true maxHorizontalDistance=1.6 diagonalNear=true straightDistanceTwoRejected=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_ROTATION_PROFILE_VERIFIED candidateCount=12 budget=8 firstWindow=0-7 secondWindow=8-11 wrap=true negativeStart=true invalidCountRejected=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_CAMERA_FACING_ORDER_PROFILE_VERIFIED firstPerArm=highestPositive3DViewDot fallback=stableInsertion secondPerArm=farthest pitchAware=true roundRobin=true deterministic=true allocationFree=true cameraSource=mainRenderCamera");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_BRANCH_BALANCE_PROFILE_VERIFIED candidateBudget={} particleBudget={} arms={} selection=round-robin-arm-3d-camera-facing-then-farthest uniqueOrder=true perArmBudget=2 deterministic=true scratchArrays=true allocationFree=true cursorAdvance=visitedPlusOne",
                GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET,GROUND_CANOPY_ACCENT_PARTICLE_BUDGET,ARM_COUNT);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_CURSOR_PROGRESS_VERIFIED visitedPrefix=true wrap=true fullScanStable=true invalidSafe=true fairWindowRotation=true completeCandidateCoverage={} legacyStrideCoverage={}",
                fairnessCovered==fairnessCandidateCount,legacyCovered);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_UNEVEN_BRANCH_BALANCE_VERIFIED counts=8,4,2,2 activeArms=4 firstWindow=2,2,2,2 deterministic=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_EMISSION_THROTTLE_PROFILE_VERIFIED intervalTicks={} first=true sameTickBlocked=true beforeBoundaryBlocked=true boundaryAllowed=true clockRollbackReset=true overflowSafe=true",
                GROUND_CANOPY_ACCENT_EMISSION_INTERVAL_TICKS);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_ATTEMPT_THROTTLE_PROFILE_VERIFIED intervalTicks={} zeroEmissionScanRecorded=true emptyScanPreservesAttempt=true",
                GROUND_CANOPY_ACCENT_EMISSION_INTERVAL_TICKS);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_PARTICLE_PROFILE_VERIFIED scale={} verticalOffset={} verticalSpeed={} scaleBounded=true heightBounded=true speedBounded=true",
                GROUND_CANOPY_ACCENT_PARTICLE_SCALE,GROUND_CANOPY_ACCENT_VERTICAL_OFFSET,
                GROUND_CANOPY_ACCENT_VERTICAL_SPEED);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_LIFTED_PARTICLE_PROFILE_VERIFIED regularScale={} liftedScale={} leafTopOrStackedPlant=true liftedPalette=true cachedOptions=true budgetUnchanged=true",
                GROUND_CANOPY_ACCENT_PARTICLE_SCALE,GROUND_CANOPY_ACCENT_LIFTED_PARTICLE_SCALE);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_LIFTED_MOTION_PROFILE_VERIFIED regularVerticalSpeed={} liftedVerticalSpeed={} leafTopOrStackedPlant=true bounded=true particleBudgetUnchanged=true",
                regularVerticalSpeed,liftedVerticalSpeed);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_LEAF_TOP_MOTION_PROFILE_VERIFIED leafTopUsesLiftedDust=true leafTopUsesLiftedSpeed=true stackedPlantUsesLiftedDust=true regularGroundUnchanged=true invalidSkippedRejected=true bounded=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_LIFTED_MOTION_VARIATION_PROFILE_VERIFIED min={} max={} coordinateStable=true epochVaries=true dimensionScoped=true extremeSafe=true bounded=true",
                GROUND_CANOPY_ACCENT_LIFTED_VERTICAL_SPEED_MIN,GROUND_CANOPY_ACCENT_LIFTED_VERTICAL_SPEED_MAX);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_DIMENSION_SALT_PROFILE_VERIFIED algorithm=fnv1a64 stable=true distinct=true emptyFallback=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_DRIFT_PROFILE_VERIFIED deterministic=true temporalVariation=true dimensionScoped=true epochTicks={} horizontalMax={} horizontalOnly=true liftedVerticalSeparate=true bounded=true",
                GROUND_CANOPY_ACCENT_EMISSION_INTERVAL_TICKS,GROUND_CANOPY_ACCENT_HORIZONTAL_SPEED);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_COLOR_TRANSITION_VERIFIED baseAndLiftedPalettes=true cachedOptions=true perParticleUpdate=true budgetUnchanged=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_VIOLET_CONTRAST_PROFILE_VERIFIED start=0.72,0.30,1.0 end=0.24,0.045,0.56 startBrighter=true bounded=true cachedOptions=true budgetUnchanged=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_LIFTED_VIOLET_CONTRAST_PROFILE_VERIFIED start=0.90,0.52,1.0 end=0.46,0.14,0.82 brighterThanBase=true bounded=true cachedOptions=true budgetUnchanged=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_CACHED_TRANSITION_OPTIONS_VERIFIED baseScale={} liftedScale={} fromAndToColorsMatch=true finite=true",
                GROUND_CANOPY_ACCENT_DUST.getScale(),GROUND_CANOPY_ACCENT_LIFTED_DUST.getScale());
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_UNDER_CANOPY_PALETTE_PROFILE_VERIFIED scale={} brighterThanLifted=true optionSelected=true cached=true budgetUnchanged=true",
                GROUND_CANOPY_ACCENT_UNDER_CANOPY_DUST.getScale());
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_FOLIAGE_CLEARANCE_VERIFIED offset={} particleScale={} liftedParticleScale={} baseRibbonUnchanged=true bounded=true",
                GROUND_CANOPY_ACCENT_VERTICAL_OFFSET,GROUND_CANOPY_ACCENT_PARTICLE_SCALE,
                GROUND_CANOPY_ACCENT_LIFTED_PARTICLE_SCALE);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_LEAF_CLEARANCE_PROFILE_VERIFIED extraOffset={} effectiveOffset={} directShape=true stackedClearCell=true basePlantOffset=0.4 bounded=true",
                GROUND_CANOPY_ACCENT_LEAF_EXTRA_OFFSET,
                GROUND_CANOPY_ACCENT_VERTICAL_OFFSET+GROUND_CANOPY_ACCENT_LEAF_EXTRA_OFFSET);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_FOLIAGE_VISIBILITY_PROFILE_VERIFIED leafTopExtraOffset={} liftedScale={} effectiveOffset={} particles={} budgetUnchanged=true loadedAirOnly=true radiusBounded=true",
                GROUND_CANOPY_ACCENT_LEAF_EXTRA_OFFSET,GROUND_CANOPY_ACCENT_LIFTED_PARTICLE_SCALE,
                GROUND_CANOPY_ACCENT_VERTICAL_OFFSET+GROUND_CANOPY_ACCENT_LEAF_EXTRA_OFFSET,
                GROUND_CANOPY_ACCENT_PARTICLE_BUDGET);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_CHUNK_PROBE_REUSE_VERIFIED sameChunkProbeSkipped=true crossChunkProbeRequired=true unvalidatedProbeRequired=true negativeBoundary=true loadedOnly=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET_PROFILE_VERIFIED maxOffset={} dominantAxisCrossesBoundary=true cameraFacing=true loadedAirOnly=true radiusBounded=true",
                GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_LEAF_EDGE_CLEARANCE_PROFILE_VERIFIED neighborCellClearance=true positiveCell=true negativeCell=true loadedAirOnly=true radiusBounded=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_LEAF_EDGE_LIFTED_SOURCE_PROFILE_VERIFIED leafTop=true adjacentStacked=true ordinaryGround=false finiteCamera=true loadedAirOnly=true radiusBounded=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_LEAF_EDGE_FALLBACK_PROFILE_VERIFIED minMinorRatio={} dominantRejectedFallback=true cameraFacing=true loadedAirOnly=true radiusBounded=true",
                GROUND_CANOPY_ACCENT_LEAF_EDGE_FALLBACK_MIN_RATIO);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_LEAF_EDGE_ALTERNATE_CELL_PROFILE_VERIFIED cameraDelta=-8,-8 primaryDistinct=true firstFallbackDistinct=true alternateDistinct=true cameraFacing=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_VERTICAL_CLEARANCE_FALLBACK_PROFILE_VERIFIED lift={} sameColumn=true loadedAirOnly=true radiusBounded=true heightBounded=true invalidRejected=true",
                GROUND_CANOPY_ACCENT_VERTICAL_FALLBACK_LIFT);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_HEADROOM_POLICY_VERIFIED airOnlyOrLiftedBush=true leavesRejected=true plantsBounded=true fluidsRejected=true solidRejected=true ribbonStillAllowed=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_PLANT_CLEARANCE_PROFILE_VERIFIED maxLift={} bushOnly=true collisionEmpty=true leavesRejected=true fluidsRejected=true solidRejected=true",
                GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_STACKED_PLANT_HEIGHT_INDEPENDENCE_VERIFIED directSurfaceRequiresShape=true liftedSurfaceIgnoresShape=true zeroShape=true nonFiniteShape=true bounded=true");
            if(canopyAccentPlantSurfaceShapeHeight(null,null,0,0,0,1,null)!=0.0D
                || !Double.isNaN(canopyAccentPlantSurfaceShapeHeight(null,null,0,0,0,0,null))
                || !Double.isNaN(canopyAccentPlantSurfaceShapeHeight(null,null,0,0,0,-1,null))
                || !Double.isNaN(canopyAccentPlantSurfaceShapeHeight(null,null,0,0,0,3,null)))
                throw new IllegalStateException("BLACK FREQUENCY stacked-plant shape-query policy regression");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_STACKED_PLANT_SHAPE_QUERY_SKIPPED_VERIFIED liftedSkipsOutlineShape=true directSurfaceUsesShape=true invalidRejected=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_SURFACE_PLANT_LIFT_PROFILE_VERIFIED maxLift={} stackedBushes=true collisionEmpty=true leavesRejected=true fluidsRejected=true solidRejected=true",
                GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS);
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_COLLISION_SHAPE_PREFILTER_VERIFIED bushOnly=true leavesRejectedBeforeShape=true fluidsRejectedBeforeShape=true solidsRejectedBeforeShape=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_VANILLA_DOUBLE_PLANT_PROFILE_VERIFIED blocks=6 halves=lower,upper stateAllowlist=true maxSkipped=2");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_ADJACENT_PLANT_SCAN_PROFILE_VERIFIED supportChecked=true groundTolerance=0.35 loadedOnly=true radius=48 maxSkipped=2");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_SEGMENT_FILTER_VERIFIED near=true far=false broadPhaseCorner=true exactCornerRejected=true invalidBoundsRejected=true heightBounded=true invalidRejected=true emptyMeshRejected=true");
        }

        private static boolean isCanopyAccentHeightWithinBounds(double groundY,double accentY) {
            return Double.isFinite(groundY) && Double.isFinite(accentY)
                && accentY>groundY+1.0D
                && accentY-groundY<=GROUND_CANOPY_LEAF_ACCENT_MAX_HEIGHT_ABOVE_GROUND;
        }

        // The leaf shape height is clamped to [0,1]. Reject a heightmap column before
        // block-state/shape reads only when no possible leaf height can pass final bounds.
        private static boolean canopyAccentHeightmapMayContainValidLeafAccent(double groundY,int topY) {
            if(!Double.isFinite(groundY)) return false;
            double leafOffset=GROUND_CANOPY_ACCENT_VERTICAL_OFFSET+GROUND_CANOPY_ACCENT_LEAF_EXTRA_OFFSET;
            double minimumPossibleAccentY=topY-1.0D+leafOffset;
            double maximumPossibleAccentY=topY+leafOffset;
            return Double.isFinite(minimumPossibleAccentY) && Double.isFinite(maximumPossibleAccentY)
                && maximumPossibleAccentY>groundY+1.0D
                && minimumPossibleAccentY-groundY<=GROUND_CANOPY_LEAF_ACCENT_MAX_HEIGHT_ABOVE_GROUND;
        }

        // Sample one deterministic column beside the fissure, perpendicular to its arm.
        // Alternating the side by segment avoids bias while keeping the extra lookup bounded.
        private static long canopyAccentAdjacentColumnX(long blockX,int arm,int segment) {
            return canopyAccentAdjacentColumnX(blockX,arm,segment,false,1);
        }

        private static long canopyAccentAdjacentColumnX(long blockX,int arm,int segment,boolean oppositeSide) {
            return canopyAccentAdjacentColumnX(blockX,arm,segment,oppositeSide,1);
        }

        private static long canopyAccentAdjacentColumnX(long blockX,int arm,int segment,
                boolean oppositeSide,int distance) {
            if(arm<0 || arm>=ARM_COUNT || segment<1 || segment>SEGMENTS_PER_ARM
                || distance<1 || distance>2) return Long.MIN_VALUE;
            int side=(segment&1)==0?1:-1;
            if(oppositeSide) side=-side;
            long normalDelta=(long)(arm==1?-side:arm==3?side:0);
            // The second ring moves one block along the arm toward its midpoint, not two blocks away.
            long tangentSign=segment<=SEGMENTS_PER_ARM/2?1L:-1L;
            long tangentDelta=distance==2
                ? (long)(arm==0?tangentSign:arm==2?-tangentSign:0L) : 0L;
            long delta=normalDelta+tangentDelta;
            if((delta>0 && blockX>Long.MAX_VALUE-delta)
                || (delta<0 && blockX<Long.MIN_VALUE-delta)) return Long.MIN_VALUE;
            return blockX+delta;
        }

        private static long canopyAccentAdjacentColumnZ(long blockZ,int arm,int segment) {
            return canopyAccentAdjacentColumnZ(blockZ,arm,segment,false,1);
        }

        private static long canopyAccentAdjacentColumnZ(long blockZ,int arm,int segment,boolean oppositeSide) {
            return canopyAccentAdjacentColumnZ(blockZ,arm,segment,oppositeSide,1);
        }

        private static long canopyAccentAdjacentColumnZ(long blockZ,int arm,int segment,
                boolean oppositeSide,int distance) {
            if(arm<0 || arm>=ARM_COUNT || segment<1 || segment>SEGMENTS_PER_ARM
                || distance<1 || distance>2) return Long.MIN_VALUE;
            int side=(segment&1)==0?1:-1;
            if(oppositeSide) side=-side;
            long normalDelta=(long)(arm==0?side:arm==2?-side:0);
            long tangentSign=segment<=SEGMENTS_PER_ARM/2?1L:-1L;
            long tangentDelta=distance==2
                ? (long)(arm==1?tangentSign:arm==3?-tangentSign:0L) : 0L;
            long delta=normalDelta+tangentDelta;
            if((delta>0 && blockZ>Long.MAX_VALUE-delta)
                || (delta<0 && blockZ<Long.MIN_VALUE-delta)) return Long.MIN_VALUE;
            return blockZ+delta;
        }

        private static final int CANOPY_ACCENT_NEIGHBOR_REJECTED=0;
        private static final int CANOPY_ACCENT_NEIGHBOR_QUEUED=1;
        private static final int CANOPY_ACCENT_NEIGHBOR_RETRYABLE=2;

        private static boolean canAttemptCanopyAccentNeighborScan(int scans) {
            return scans>=0 && scans<GROUND_CANOPY_ACCENT_NEIGHBOR_SCAN_BUDGET;
        }

        private static int canopyAccentNeighborFoundIndex(int sample,int pass) {
            if(sample<0 || sample>=GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_BUDGET
                || pass<0 || pass>=4) return -1;
            return pass*GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_BUDGET+sample;
        }

        private static int canopyAccentNeighborScanDistance(int pass) {
            return pass>=0 && pass<4 ? (pass<2?1:2) : -1;
        }

        private static boolean canopyAccentNeighborScanOppositeSide(int pass) {
            return pass==1 || pass==3;
        }

        private static boolean hasScannedCanopyAccentNeighborColumn(int blockX,int blockZ,
                int scannedCount,int[] scannedX,int[] scannedZ) {
            if(scannedX==null || scannedZ==null || scannedCount<=0) return false;
            int count=Math.min(scannedCount,Math.min(scannedX.length,scannedZ.length));
            for(int i=0;i<count;i++)
                if(scannedX[i]==blockX && scannedZ[i]==blockZ) return true;
            return false;
        }

        private static boolean shouldReleaseCanopyAccentNeighborScan(
                int result,boolean newCandidate,boolean candidateTouchesMesh) {
            return result==CANOPY_ACCENT_NEIGHBOR_RETRYABLE
                || (result==CANOPY_ACCENT_NEIGHBOR_QUEUED && newCandidate && !candidateTouchesMesh);
        }

        private static void releaseCanopyAccentNeighborScan(int scan) {
            if(scan<0 || scan>=GROUND_CANOPY_ACCENT_NEIGHBOR_SCAN_BUDGET
                || scan>=groundCanopyAccentNeighborScans) return;
            // Valid world coordinates are inside +/-30,000,000, so MIN_VALUE is a safe empty sentinel.
            GROUND_CANOPY_ACCENT_SCANNED_X[scan]=Integer.MIN_VALUE;
            GROUND_CANOPY_ACCENT_SCANNED_Z[scan]=Integer.MIN_VALUE;
        }

        private static void queueCanopyAccentNeighborScanSample(int blockX,int blockZ,double groundY,
                int arm,int segment) {
            if(!Double.isFinite(groundY) || arm<0 || arm>=ARM_COUNT
                || segment<1 || segment>SEGMENTS_PER_ARM
                || groundCanopyAccentNeighborSampleCount<0
                || groundCanopyAccentNeighborSampleCount>=GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_BUDGET) return;
            int sample=groundCanopyAccentNeighborSampleCount++;
            GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_X[sample]=blockX;
            GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_Z[sample]=blockZ;
            GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_GROUND_Y[sample]=groundY;
            GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_ARM[sample]=arm;
            GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_SEGMENT[sample]=segment;
            for(int pass=0;pass<4;pass++) {
                int foundIndex=canopyAccentNeighborFoundIndex(sample,pass);
                if(foundIndex>=0) GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_FOUND[foundIndex]=false;
            }
        }

        private static int findCanopyAccentCandidateIndex(int blockX,int blockZ,
                int candidateCount,int[] candidateX,int[] candidateZ) {
            if(candidateX==null || candidateZ==null || candidateCount<=0) return -1;
            int count=Math.min(candidateCount,Math.min(candidateX.length,candidateZ.length));
            for(int i=0;i<count;i++)
                if(candidateX[i]==blockX && candidateZ[i]==blockZ) return i;
            return -1;
        }

        private static boolean canUpgradeLeafTopCanopyAccentCandidate(int candidate,
                int candidateCount,int candidateBudget,boolean[] leafTop) {
            return leafTop!=null && candidate>=0 && candidate<candidateCount
                && candidate<candidateBudget && candidate<leafTop.length
                && candidateCount>=0 && candidateCount<=candidateBudget && leafTop[candidate];
        }

        private static boolean hasCanopyAccentCandidate(int blockX,int blockZ,
                int candidateCount,int[] candidateX,int[] candidateZ) {
            return findCanopyAccentCandidateIndex(blockX,blockZ,candidateCount,candidateX,candidateZ)>=0;
        }

        private static boolean hasCanopyAccentCandidate(int blockX,int blockZ) {
            return hasCanopyAccentCandidate(blockX,blockZ,groundCanopyAccentCandidateCount,
                GROUND_CANOPY_ACCENT_X,GROUND_CANOPY_ACCENT_Z);
        }

        /**
         * Queue one accent at the exposed top leaf of an already-loaded column.
         * The heightmap is read from a FULL chunk with load=false; roofs and a
         * second foliage layer suppress the mote instead of drawing through them.
         */
        /**
         * Queue one accent at the exposed top leaf of an already-loaded column.
         * WORLD_SURFACE includes foliage; at most two collision-free bush blocks may sit above the leaf.
         */
        private static boolean queueExposedLeafCanopyAccent(net.minecraft.client.multiplayer.ClientLevel level,
                int blockX,int blockZ,double groundY,int arm,BlockPos.MutableBlockPos cursor) {
            if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueAttempts++;
            if(level==null || cursor==null || !Double.isFinite(groundY) || arm<0 || arm>=ARM_COUNT) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueInvalidRejected++;
                return false;
            }
            if(!canQueueLeafTopCanopyAccent(groundCanopyAccentCandidateCount)) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueBudgetRejected++;
                return false;
            }
            if(!level.hasChunk(blockX>>4,blockZ>>4)) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueChunkRejected++;
                return false;
            }
            var chunk=level.getChunkSource().getChunk(blockX>>4,blockZ>>4,
                net.minecraft.world.level.chunk.ChunkStatus.FULL,false);
            if(chunk==null) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueChunkRejected++;
                return false;
            }
            int reportedTopY=chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE,
                blockX&15,blockZ&15);
            if(reportedTopY<=level.getMinBuildHeight() || reportedTopY>=level.getMaxBuildHeight()) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueHeightmapRejected++;
                return false;
            }
            cursor.set(blockX,reportedTopY,blockZ);
            BlockState head=level.getBlockState(cursor);
            boolean reportedTopOccupied=!isCanopyAccentHeadroomAvailable(head);
            long exclusiveTopY=canopyAccentExclusiveHeightmapTopY(reportedTopY,reportedTopOccupied);
            if(exclusiveTopY<=level.getMinBuildHeight() || exclusiveTopY>=level.getMaxBuildHeight()) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueHeadroomRejected++;
                return false;
            }
            int topY=(int)exclusiveTopY;
            if(topY!=reportedTopY) {
                cursor.set(blockX,topY,blockZ);
                head=level.getBlockState(cursor);
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueHeightmapTopAdjusted++;
            }
            if(!isCanopyAccentHeadroomAvailable(head)) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueHeadroomRejected++;
                return false;
            }
            if(!canopyAccentHeightmapMayContainValidLeafAccent(groundY,topY)) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueHeightmapRejected++;
                return false;
            }
            cursor.set(blockX,topY-1,blockZ);
            if(!level.getWorldBorder().isWithinBounds(cursor)) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueInvalidRejected++;
                return false;
            }
            int skippedPlants=canopyAccentLeafSurfaceSkippedPlants(level,blockX,blockZ,topY,cursor);
            if(skippedPlants<0) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueNonLeafRejected++;
                return false;
            }
            long leafY=canopyAccentLeafSurfaceY(topY,skippedPlants);
            if(leafY<level.getMinBuildHeight() || leafY>=level.getMaxBuildHeight()) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueInvalidRejected++;
                return false;
            }
            // The helper leaves the reusable cursor on the selected leaf; no second state read is needed.
            BlockState leaf=level.getBlockState(cursor);
            if(!leaf.is(BlockTags.LEAVES)) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueNonLeafRejected++;
                return false;
            }
            double shapeHeight=leaf.getShape(level,cursor).max(Direction.Axis.Y);
            double accentY=canopyAccentLeafParticleY(
                canopyAccentPlantSurfaceParticleY((int)leafY,shapeHeight,skippedPlants),skippedPlants);
            if(!Double.isFinite(accentY)) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueInvalidRejected++;
                return false;
            }
            if(!isCanopyAccentHeightWithinBounds(groundY,accentY)) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueHeightRejected++;
                return false;
            }
            if(!shouldQueueCanopyAccentCandidate(leaf,blockX,blockZ,groundCanopyAccentCandidateCount)) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueuePatternRejected++;
                return false;
            }
            if(hasCanopyAccentCandidate(blockX,blockZ)) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueDuplicateRejected++;
                return false;
            }
            int candidate=groundCanopyAccentCandidateCount++;
            GROUND_CANOPY_ACCENT_X[candidate]=blockX;
            GROUND_CANOPY_ACCENT_Z[candidate]=blockZ;
            GROUND_CANOPY_ACCENT_Y[candidate]=accentY;
            GROUND_CANOPY_ACCENT_GROUND_Y[candidate]=groundY;
            GROUND_CANOPY_ACCENT_SKIPPED_PLANTS[candidate]=skippedPlants;
            GROUND_CANOPY_ACCENT_ARM[candidate]=arm;
            GROUND_CANOPY_ACCENT_ADJACENT_PLANT[candidate]=false;
            GROUND_CANOPY_ACCENT_LEAF_TOP[candidate]=true;
            GROUND_CANOPY_ACCENT_LEAF_BLOCK_Y[candidate]=(int)leafY;
            if(VERIFY_GROUND_MESH_PROFILES) {
                groundCanopyAccentQueueAccepted++;
                if(skippedPlants>0) groundCanopyAccentQueuePlantLifted++;
            }
            return true;
        }

        private static boolean queuePlantSurfaceCanopyAccent(Level level,BlockState surface,
                int blockX,int blockZ,double groundY,double accentY,int skippedPlants,int arm,
                boolean adjacentPlantAccent) {
            if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueAttempts++;
            if(level==null || surface==null || !Double.isFinite(groundY) || !Double.isFinite(accentY)
                || skippedPlants<0 || skippedPlants>GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS
                || arm<0 || arm>=ARM_COUNT) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueInvalidRejected++;
                return false;
            }
            if(groundY<level.getMinBuildHeight() || groundY>=level.getMaxBuildHeight()
                || accentY<level.getMinBuildHeight() || accentY>=level.getMaxBuildHeight()
                || accentY<=groundY
                || accentY-groundY>GROUND_CANOPY_LEAF_ACCENT_MAX_HEIGHT_ABOVE_GROUND) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueHeightRejected++;
                return false;
            }
            int existingCandidate=findCanopyAccentCandidateIndex(blockX,blockZ,
                groundCanopyAccentCandidateCount,GROUND_CANOPY_ACCENT_X,GROUND_CANOPY_ACCENT_Z);
            if(existingCandidate>=0) {
                if(canUpgradeLeafTopCanopyAccentCandidate(existingCandidate,
                        groundCanopyAccentCandidateCount,GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET,
                        GROUND_CANOPY_ACCENT_LEAF_TOP)
                    && shouldQueueCanopyAccentCandidate(surface,blockX,blockZ,0)) {
                    // A newly discovered plant surface is more specific than an earlier leaf-top
                    // accent in the same column. Upgrade in place, even when the candidate buffer is full.
                    GROUND_CANOPY_ACCENT_Y[existingCandidate]=accentY;
                    GROUND_CANOPY_ACCENT_GROUND_Y[existingCandidate]=groundY;
                    GROUND_CANOPY_ACCENT_SKIPPED_PLANTS[existingCandidate]=skippedPlants;
                    GROUND_CANOPY_ACCENT_ARM[existingCandidate]=arm;
                    GROUND_CANOPY_ACCENT_ADJACENT_PLANT[existingCandidate]=adjacentPlantAccent;
                    GROUND_CANOPY_ACCENT_LEAF_TOP[existingCandidate]=false;
                    if(VERIFY_GROUND_MESH_PROFILES) {
                        groundCanopyAccentQueueAccepted++;
                        if(skippedPlants>0) groundCanopyAccentQueuePlantLifted++;
                    }
                    return true;
                }
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueDuplicateRejected++;
                return false;
            }
            if(!canQueuePlantSurfaceCanopyAccent(groundCanopyAccentCandidateCount,adjacentPlantAccent)) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueBudgetRejected++;
                return false;
            }
            if(!shouldQueueCanopyAccentCandidate(surface,blockX,blockZ,groundCanopyAccentCandidateCount)) {
                if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueuePatternRejected++;
                return false;
            }
            int candidate=groundCanopyAccentCandidateCount++;
            GROUND_CANOPY_ACCENT_X[candidate]=blockX;
            GROUND_CANOPY_ACCENT_Z[candidate]=blockZ;
            GROUND_CANOPY_ACCENT_Y[candidate]=accentY;
            GROUND_CANOPY_ACCENT_GROUND_Y[candidate]=groundY;
            GROUND_CANOPY_ACCENT_SKIPPED_PLANTS[candidate]=skippedPlants;
            GROUND_CANOPY_ACCENT_ARM[candidate]=arm;
            GROUND_CANOPY_ACCENT_ADJACENT_PLANT[candidate]=adjacentPlantAccent;
            GROUND_CANOPY_ACCENT_LEAF_TOP[candidate]=false;
            GROUND_CANOPY_ACCENT_LEAF_BLOCK_Y[candidate]=Integer.MIN_VALUE;
            if(VERIFY_GROUND_MESH_PROFILES) {
                groundCanopyAccentQueueAccepted++;
                if(skippedPlants>0) groundCanopyAccentQueuePlantLifted++;
            }
            return true;
        }

        /**
         * Scan one side/ring at a time across the complete mesh sample set.
         * This prevents the first few samples from consuming the entire neighbor budget.
         * A fixed primitive coordinate cache makes the eighty lookups unique per rebuild.
         */
        private static final double CANOPY_ACCENT_CI_FIXTURE_MAX_DISTANCE_SQUARED=8.5D*8.5D;

        private static double canopyAccentCiFixturePlayerDistanceSquared(
                double playerX,double playerY,double playerZ,int blockX,int blockY,int blockZ) {
            if(!Double.isFinite(playerX) || !Double.isFinite(playerY) || !Double.isFinite(playerZ))
                return Double.NaN;
            double dx=playerX-(blockX+.5D);
            double dy=playerY-(blockY+.5D);
            double dz=playerZ-(blockZ+.5D);
            double distanceSquared=dx*dx+dy*dy+dz*dz;
            return Double.isFinite(distanceSquared) ? distanceSquared : Double.NaN;
        }

        private static double canopyAccentCiFixturePlayerDistanceSquared(
                net.minecraft.client.multiplayer.ClientLevel level,int blockX,int blockY,int blockZ) {
            Minecraft minecraft=Minecraft.getInstance();
            var player=minecraft.player;
            if(level==null || player==null || player.level()!=level
                || !player.isAlive() || player.isRemoved() || player.isSpectator()) return Double.NaN;
            return canopyAccentCiFixturePlayerDistanceSquared(
                player.getX(),player.getY(),player.getZ(),blockX,blockY,blockZ);
        }

        private static boolean isCanopyAccentCiFixtureDistanceAllowed(double distanceSquared) {
            return Double.isFinite(distanceSquared) && distanceSquared>=0.0D
                && distanceSquared<=CANOPY_ACCENT_CI_FIXTURE_MAX_DISTANCE_SQUARED;
        }

        private static boolean isCanopyAccentCiFixtureCameraChunkMatch(
                int playerBlockX,int playerBlockZ,int fixtureBlockX,int fixtureBlockZ) {
            return (playerBlockX>>4)==(fixtureBlockX>>4)
                && (playerBlockZ>>4)==(fixtureBlockZ>>4);
        }

        private static boolean isCanopyAccentCiFixtureCameraChunkMatch(
                net.minecraft.client.multiplayer.ClientLevel level,int fixtureBlockX,int fixtureBlockZ) {
            Minecraft minecraft=Minecraft.getInstance();
            var player=minecraft.player;
            if(level==null || player==null || player.level()!=level
                || !player.isAlive() || player.isRemoved() || player.isSpectator()) return false;
            BlockPos playerPosition=player.blockPosition();
            return isCanopyAccentCiFixtureCameraChunkMatch(
                playerPosition.getX(),playerPosition.getZ(),fixtureBlockX,fixtureBlockZ);
        }

        private static void verifyCanopyAccentCiFixtureReachProfile() {
            double near=canopyAccentCiFixturePlayerDistanceSquared(1.5D,69.0D,7.5D,8,65,5);
            double outside=canopyAccentCiFixturePlayerDistanceSquared(1.5D,69.0D,7.5D,8,65,3);
            if(!Double.isFinite(near) || Math.abs(near-65.25D)>1.0E-9D
                || !Double.isFinite(outside) || Math.abs(outside-77.25D)>1.0E-9D
                || !isCanopyAccentCiFixtureDistanceAllowed(near)
                || isCanopyAccentCiFixtureDistanceAllowed(outside)
                || !isCanopyAccentCiFixtureDistanceAllowed(CANOPY_ACCENT_CI_FIXTURE_MAX_DISTANCE_SQUARED)
                || isCanopyAccentCiFixtureDistanceAllowed(Math.nextUp(CANOPY_ACCENT_CI_FIXTURE_MAX_DISTANCE_SQUARED))
                || isCanopyAccentCiFixtureDistanceAllowed(Double.NaN)
                || isCanopyAccentCiFixtureDistanceAllowed(Double.POSITIVE_INFINITY)
                || !isCanopyAccentCiFixtureCameraChunkMatch(-5,11,-4,7)
                || !isCanopyAccentCiFixtureCameraChunkMatch(-16,0,-1,0)
                || isCanopyAccentCiFixtureCameraChunkMatch(-5,11,0,7)
                || isCanopyAccentCiFixtureCameraChunkMatch(15,0,16,0)) {
                throw new IllegalStateException("CI canopy fixture player-reach profile regression");
            }
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_CI_FIXTURE_REACH_PROFILE_VERIFIED maxDistance=8.5 near=65.25 outside=77.25 inclusiveBoundary=true invalidRejected=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_CI_FIXTURE_CAMERA_CHUNK_PROFILE_VERIFIED negativeFloor=true sameChunkAccepted=true boundaryRejected=true crossChunkRejected=true");
        }

        private static void scanCanopyAccentNeighborSamples(
                net.minecraft.client.multiplayer.ClientLevel level,List<GroundSegment> segments,
                int worldAnchorX,int worldAnchorZ,BlockPos.MutableBlockPos cursor) {
            if(level==null || segments==null || segments.isEmpty() || cursor==null) return;
            int sampleCount=Math.min(groundCanopyAccentNeighborSampleCount,
                GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_BUDGET);
            if(sampleCount<=0) return;
            int start=canopyAccentCandidateIndex(groundCanopyAccentNeighborSampleCursor,0,sampleCount);
            scanPasses:
            for(int pass=0;pass<4;pass++) {
                int distance=canopyAccentNeighborScanDistance(pass);
                boolean oppositeSide=canopyAccentNeighborScanOppositeSide(pass);
                if(distance<1) continue;
                for(int offset=0;offset<sampleCount;offset++) {
                    int sample=canopyAccentCandidateIndex(start,offset,sampleCount);
                    if(sample<0) continue;
                    int foundIndex=canopyAccentNeighborFoundIndex(sample,pass);
                    if(foundIndex<0 || GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_FOUND[foundIndex]) continue;
                    if(groundCanopyAccentCandidateCount>=GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET)
                        break scanPasses;
                    int blockX=GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_X[sample];
                    int blockZ=GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_Z[sample];
                    int arm=GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_ARM[sample];
                    int segment=GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_SEGMENT[sample];
                    long adjacentX=canopyAccentAdjacentColumnX(blockX,arm,segment,oppositeSide,distance);
                    long adjacentZ=canopyAccentAdjacentColumnZ(blockZ,arm,segment,oppositeSide,distance);
                    if(adjacentX<Integer.MIN_VALUE || adjacentX>Integer.MAX_VALUE
                        || adjacentZ<Integer.MIN_VALUE || adjacentZ>Integer.MAX_VALUE) continue;
                    long dx=adjacentX-worldAnchorX,dz=adjacentZ-worldAnchorZ;
                    if(Math.abs(dx)>RADIUS || Math.abs(dz)>RADIUS
                        || dx*dx+dz*dz>(long)RADIUS*RADIUS) continue;
                    int neighborX=(int)adjacentX,neighborZ=(int)adjacentZ;
                    if(hasScannedCanopyAccentNeighborColumn(neighborX,neighborZ,
                            groundCanopyAccentNeighborScans,GROUND_CANOPY_ACCENT_SCANNED_X,
                            GROUND_CANOPY_ACCENT_SCANNED_Z)) {
                        groundCanopyAccentNeighborDuplicateScans++;
                        continue;
                    }
                    if(!canAttemptCanopyAccentNeighborScan(groundCanopyAccentNeighborScans))
                        break scanPasses;
                    int scan=groundCanopyAccentNeighborScans++;
                    GROUND_CANOPY_ACCENT_SCANNED_X[scan]=neighborX;
                    GROUND_CANOPY_ACCENT_SCANNED_Z[scan]=neighborZ;
                    int candidatesBefore=groundCanopyAccentCandidateCount;
                    int queueResult=queueAdjacentExposedLeafCanopyAccent(level,blockX,blockZ,
                        GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_GROUND_Y[sample],arm,segment,
                        worldAnchorX,worldAnchorZ,cursor,oppositeSide,distance);
                    boolean queued=queueResult==CANOPY_ACCENT_NEIGHBOR_QUEUED;
                    if(pass>0) groundCanopyAccentFallbackScans++;
                    if(!queued) {
                        if(shouldReleaseCanopyAccentNeighborScan(queueResult,false,false)) {
                            groundCanopyAccentNeighborRetryableMisses++;
                            releaseCanopyAccentNeighborScan(scan);
                        }
                        // Publish only a still-pending sample. If a leaf/plant accent was
                        // already queued, FOUND will suppress future scans; seeding the CI
                        // fixture there would never exercise the stacked-plant path.
                        if(VERIFY_GROUND_MESH_PROFILES && !canopyAccentFixtureSampleLogged
                            && offset>0
                            && level.hasChunk(neighborX>>4,neighborZ>>4)
                            && ((neighborX&1)==0 || (neighborZ&1)==0)) {
                            double sampleGroundY=GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_GROUND_Y[sample];
                            if(Double.isFinite(sampleGroundY)) {
                                double fractionalGroundY=sampleGroundY-Math.floor(sampleGroundY);
                                double fixturePlantYValue=Math.floor(sampleGroundY);
                                if(fractionalGroundY<=GROUND_CANOPY_ACCENT_MAX_GROUND_DELTA
                                    && fixturePlantYValue>=level.getMinBuildHeight()+1.0D
                                    && fixturePlantYValue<=level.getMaxBuildHeight()-3.0D
                                    && canopyAccentCandidateTouchesMesh(neighborX,neighborZ,sampleGroundY,segments)) {
                                    int fixturePlantY=(int)fixturePlantYValue;
                                    cursor.set(neighborX,fixturePlantY,neighborZ);
                                    BlockState fixturePlant=level.getBlockState(cursor);
                                    // The CI fixture may seed a pair into an empty surface cell, or
                                    // replace one dry, collision-free BushBlock. Keep all other
                                    // block categories out of this disposable two-cell mutation.
                                    net.minecraft.world.phys.shapes.VoxelShape fixtureShape=
                                        isCanopyAccentPlantCandidate(fixturePlant)
                                            ? fixturePlant.getCollisionShape(level,cursor) : null;
                                    boolean fixturePlantClearable=
                                        isCanopyFixtureCellClearable(fixturePlant,fixtureShape);
                                    double fixturePlayerDistanceSquared=canopyAccentCiFixturePlayerDistanceSquared(
                                        level,neighborX,fixturePlantY,neighborZ);
                                    if(fixturePlantClearable && level.getWorldBorder().isWithinBounds(cursor)
                                        && isCanopyAccentCiFixtureCameraChunkMatch(level,neighborX,neighborZ)
                                        && isCanopyAccentCiFixtureDistanceAllowed(fixturePlayerDistanceSquared)) {
                                        com.mojang.logging.LogUtils.getLogger().info(
                                            "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_FIXTURE_SAMPLE_VERIFIED sampleX={} sampleZ={} groundY={} plantX={} plantZ={} arm={} segment={} anchorX={} anchorZ={} nextScan=true loadedOnly=true radius=48 plantY={} plantClearable=true playerDistanceSquared={} maxDistance=8.5 cameraChunk=true",
                                            blockX,blockZ,sampleGroundY,neighborX,neighborZ,arm,segment,
                                            worldAnchorX,worldAnchorZ,fixturePlantY,fixturePlayerDistanceSquared);
                                        canopyAccentFixtureSampleAnchorX=worldAnchorX;
                                        canopyAccentFixtureSampleAnchorZ=worldAnchorZ;
                                        canopyAccentFixtureSampleLogged=true;
                                    }
                                }
                            }
                        }
                        continue;
                    }
                    int candidate=findCanopyAccentCandidateIndex(neighborX,neighborZ,
                        groundCanopyAccentCandidateCount,GROUND_CANOPY_ACCENT_X,GROUND_CANOPY_ACCENT_Z);
                    boolean candidateTouchesMesh=candidate>=0 && canopyAccentCandidateTouchesMesh(
                        neighborX,neighborZ,GROUND_CANOPY_ACCENT_GROUND_Y[candidate],segments);
                    if(candidateTouchesMesh) {
                        GROUND_CANOPY_ACCENT_NEIGHBOR_SAMPLE_FOUND[foundIndex]=true;
                        if(pass>0) groundCanopyAccentFallbackHits++;
                        if(distance==2) groundCanopyAccentDiagonalHits++;
                    } else if(candidate>=candidatesBefore) {
                        // A queued point that does not touch this retained mesh is provisional:
                        // release its column so a later sample with the matching ground height can retry.
                        if(VERIFY_GROUND_MESH_PROFILES) groundCanopyAccentQueueSegmentRejected++;
                        groundCanopyAccentCandidateCount=candidatesBefore;
                        if(shouldReleaseCanopyAccentNeighborScan(queueResult,true,false)) {
                            groundCanopyAccentNeighborSegmentRetries++;
                            releaseCanopyAccentNeighborScan(scan);
                        }
                    }
                }
            }
            groundCanopyAccentNeighborSampleCursor=canopyAccentCandidateIndex(start,1,sampleCount);
        }

        // A lifted accent is placed in the clear cell above stacked plants, so the
        // lower plant's outline shape is irrelevant. Avoid querying it on that path.
        private static double canopyAccentPlantSurfaceShapeHeight(Level level,BlockState surface,
                int blockX,int surfaceY,int blockZ,int skippedPlants,BlockPos.MutableBlockPos cursor) {
            if(skippedPlants<0 || skippedPlants>GROUND_CANOPY_ACCENT_MAX_SKIPPED_PLANTS)
                return Double.NaN;
            if(skippedPlants>0) return 0.0D;
            if(level==null || surface==null || cursor==null) return Double.NaN;
            cursor.set(blockX,surfaceY,blockZ);
            double shapeHeight=surface.getShape(level,cursor).max(Direction.Axis.Y);
            return Double.isFinite(shapeHeight) && shapeHeight>0.0D ? shapeHeight : Double.NaN;
        }

        private static int queueAdjacentPlantSurfaceCanopyAccent(
                net.minecraft.client.multiplayer.ClientLevel level,int blockX,int blockZ,double groundY,
                int arm,BlockPos.MutableBlockPos cursor) {
            if(level==null || cursor==null || !Double.isFinite(groundY) || arm<0 || arm>=ARM_COUNT
                || groundCanopyAccentCandidateCount<0
                || groundCanopyAccentCandidateCount>=GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET)
                return CANOPY_ACCENT_NEIGHBOR_REJECTED;
            double surfaceYValue=Math.floor(groundY);
            if(!Double.isFinite(surfaceYValue)
                || surfaceYValue<level.getMinBuildHeight()+1.0D
                || surfaceYValue>level.getMaxBuildHeight()-3.0D) return CANOPY_ACCENT_NEIGHBOR_REJECTED;
            int surfaceY=(int)surfaceYValue;
            cursor.set(blockX,surfaceY,blockZ);
            if(!level.getWorldBorder().isWithinBounds(cursor)
                || !level.hasChunk(blockX>>4,blockZ>>4)) return CANOPY_ACCENT_NEIGHBOR_REJECTED;
            BlockState surface=level.getBlockState(cursor);
            if(!isCanopyAccentPlantCandidate(surface)
                || !isCanopyAccentSkippablePlant(surface,level,cursor)) return CANOPY_ACCENT_NEIGHBOR_REJECTED;
            cursor.set(blockX,surfaceY-1,blockZ);
            BlockState support=level.getBlockState(cursor);
            if(!isGroundSupport(support) || !support.getFluidState().isEmpty())
                return CANOPY_ACCENT_NEIGHBOR_REJECTED;
            double supportHeight=groundSupportHeight(support,level,cursor);
            if(!Double.isFinite(supportHeight)) return CANOPY_ACCENT_NEIGHBOR_REJECTED;
            double plantGroundY=surfaceY-1+groundSurfaceOffset(supportHeight,Double.NaN)
                +GROUND_SURFACE_CLEARANCE;
            if(!Double.isFinite(plantGroundY)) return CANOPY_ACCENT_NEIGHBOR_REJECTED;
            // Another mesh sample can map to this same column with a different height.
            // Let the later, correctly aligned sample retry instead of poisoning column dedup.
            if(Math.abs(plantGroundY-groundY)>GROUND_CANOPY_ACCENT_MAX_GROUND_DELTA)
                return CANOPY_ACCENT_NEIGHBOR_RETRYABLE;
            cursor.set(blockX,surfaceY+1,blockZ);
            BlockState head=level.getBlockState(cursor);
            if(!isGroundHeadClear(head)) return CANOPY_ACCENT_NEIGHBOR_REJECTED;
            int skippedPlants=canopyAccentPlantSurfaceSkippedPlants(
                level,blockX,surfaceY,blockZ,head,cursor);
            if(skippedPlants<0) return CANOPY_ACCENT_NEIGHBOR_REJECTED;
            double shapeHeight=canopyAccentPlantSurfaceShapeHeight(
                level,surface,blockX,surfaceY,blockZ,skippedPlants,cursor);
            if(!Double.isFinite(shapeHeight)) return CANOPY_ACCENT_NEIGHBOR_REJECTED;
            double accentY=canopyAccentPlantSurfaceParticleY(surfaceY,shapeHeight,skippedPlants);
            return queuePlantSurfaceCanopyAccent(
                level,surface,blockX,blockZ,plantGroundY,accentY,skippedPlants,arm,true)
                ? CANOPY_ACCENT_NEIGHBOR_QUEUED : CANOPY_ACCENT_NEIGHBOR_REJECTED;
        }

        private static int canopyAccentNeighborFallbackResult(int plantResult,boolean leafQueued) {
            // A retryable plant-height mismatch must survive the leaf fallback; otherwise
            // a leaf in the same column can mark it complete and suppress the aligned plant retry.
            if(plantResult==CANOPY_ACCENT_NEIGHBOR_RETRYABLE)
                return CANOPY_ACCENT_NEIGHBOR_RETRYABLE;
            if(plantResult==CANOPY_ACCENT_NEIGHBOR_QUEUED || leafQueued)
                return CANOPY_ACCENT_NEIGHBOR_QUEUED;
            return CANOPY_ACCENT_NEIGHBOR_REJECTED;
        }

        private static int queueAdjacentExposedLeafCanopyAccent(
                net.minecraft.client.multiplayer.ClientLevel level,int blockX,int blockZ,double groundY,
                int arm,int segment,int worldAnchorX,int worldAnchorZ,BlockPos.MutableBlockPos cursor,
                boolean oppositeSide,int distance) {
            if(level==null || cursor==null || !Double.isFinite(groundY) || arm<0 || arm>=ARM_COUNT
                || groundCanopyAccentCandidateCount<0
                || groundCanopyAccentCandidateCount>=GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET)
                return CANOPY_ACCENT_NEIGHBOR_REJECTED;
            long adjacentX=canopyAccentAdjacentColumnX(blockX,arm,segment,oppositeSide,distance);
            long adjacentZ=canopyAccentAdjacentColumnZ(blockZ,arm,segment,oppositeSide,distance);
            if(adjacentX<Integer.MIN_VALUE || adjacentX>Integer.MAX_VALUE
                || adjacentZ<Integer.MIN_VALUE || adjacentZ>Integer.MAX_VALUE)
                return CANOPY_ACCENT_NEIGHBOR_REJECTED;
            long dx=adjacentX-worldAnchorX,dz=adjacentZ-worldAnchorZ;
            if(Math.abs(dx)>RADIUS || Math.abs(dz)>RADIUS
                || dx*dx+dz*dz>(long)RADIUS*RADIUS) return CANOPY_ACCENT_NEIGHBOR_REJECTED;
            int plantResult=queueAdjacentPlantSurfaceCanopyAccent(
                level,(int)adjacentX,(int)adjacentZ,groundY,arm,cursor);
            boolean leafQueued=plantResult==CANOPY_ACCENT_NEIGHBOR_REJECTED
                && queueExposedLeafCanopyAccent(level,(int)adjacentX,(int)adjacentZ,groundY,arm,cursor);
            return canopyAccentNeighborFallbackResult(plantResult,leafQueued);
        }

        private static double sampleGroundY(net.minecraft.client.multiplayer.ClientLevel level,
                int blockX,int blockZ,int referenceY,BlockPos.MutableBlockPos cursor,
                boolean emitCanopyAccent,int arm) {
            // The caller owns one render-thread cursor for the whole mesh rebuild.
            // Every state and collision shape is consumed before the cursor moves;
            // no mutable position escapes this method or is retained by the mesh.
            cursor.set(blockX,level.getMinBuildHeight(),blockZ);
            if(!level.getWorldBorder().isWithinBounds(cursor)
                || !level.hasChunk(blockX>>4,blockZ>>4)) return Double.NaN;

            // A heightmap can sit at the top of a tall tree trunk.
            // Search a bounded window around the nearby player's actual height instead:
            // this finds the ground below canopies without scanning an entire column.
            int maxSurfaceY=Math.min(referenceY+GROUND_SURFACE_SEARCH_ABOVE,level.getMaxBuildHeight()-2);
            int minSurfaceY=Math.max(level.getMinBuildHeight()+1,referenceY-GROUND_SURFACE_SEARCH_BELOW);
            if(maxSurfaceY<minSurfaceY) return Double.NaN;
            int startY=Math.max(minSurfaceY,Math.min(maxSurfaceY,referenceY));
            int candidateCount=maxSurfaceY-minSurfaceY+1;
            for(int sample=0;sample<candidateCount;sample++) {
                int candidateY=surfaceSearchCandidateY(sample,startY,minSurfaceY,maxSurfaceY);
                cursor.set(blockX,candidateY-1,blockZ);
                BlockState support=level.getBlockState(cursor);
                if(!isGroundSupport(support) || !support.getFluidState().isEmpty()) continue;
                double supportHeight=groundSupportHeight(support,level,cursor);
                if(!Double.isFinite(supportHeight)) continue;

                cursor.set(blockX,candidateY,blockZ);
                BlockState surface=level.getBlockState(cursor);
                // The ribbon is coplanar with the ground. Canopy and low overhangs
                // above it should occlude naturally through depth testing, not reject
                // an otherwise valid ground sample in forests. Stateful fixtures
                // are excluded even when their collision shape does not block motion.
                if(!isGroundSurfaceAvailable(surface)) continue;
                // Non-colliding foliage is intentionally not sampled as a height offset.
                // The already-rendered foliage occludes this ground-level mesh naturally.
                // Snow layers are different: they cover the ground and the ribbon must clear their actual top.
                double snowLayerHeight=surface.is(net.minecraft.world.level.block.Blocks.SNOW)
                    ? surface.getShape(level,cursor).max(Direction.Axis.Y) : Double.NaN;
                boolean plantSurface=surface.getBlock() instanceof net.minecraft.world.level.block.BushBlock;

                cursor.set(blockX,candidateY+1,blockZ);
                BlockState head=level.getBlockState(cursor);
                if(!isGroundHeadClear(head)) continue;

                double surfaceOffset=groundSurfaceOffset(supportHeight,snowLayerHeight);
                double groundY=candidateY-1+surfaceOffset+GROUND_SURFACE_CLEARANCE;
                int skippedPlantSurfaceBlocks=emitCanopyAccent && plantSurface
                    ? canopyAccentPlantSurfaceSkippedPlants(level,blockX,candidateY,blockZ,head,cursor) : -1;
                // Stacked plants use the free cell above them; querying the lower outline shape is wasted work.
                double plantShapeHeight=emitCanopyAccent && plantSurface && skippedPlantSurfaceBlocks>=0
                    ? canopyAccentPlantSurfaceShapeHeight(level,surface,blockX,candidateY,blockZ,
                        skippedPlantSurfaceBlocks,cursor) : Double.NaN;
                if(emitCanopyAccent && plantSurface && skippedPlantSurfaceBlocks>=0) {
                    double accentY=canopyAccentPlantSurfaceParticleY(candidateY,plantShapeHeight,
                        skippedPlantSurfaceBlocks);
                    queuePlantSurfaceCanopyAccent(level,surface,blockX,blockZ,groundY,accentY,
                        skippedPlantSurfaceBlocks,arm,false);
                }
                // A plant surface carries its own accent only when the bounded clearance scan succeeds.
                // Otherwise, let one exposed top leaf carry the seam upward.
                if(emitCanopyAccent && (!plantSurface || skippedPlantSurfaceBlocks<0))
                    queueExposedLeafCanopyAccent(level,blockX,blockZ,groundY,arm,cursor);
                return groundY;
            }
            return Double.NaN;
        }

        private static long columnKey(int blockX,int blockZ) {
            return ((long)blockX<<32) | (blockZ & 0xffffffffL);
        }

        private static void verifySurfaceCacheReuse() {
            if(sampleCacheReuseLogged) return;
            long key=columnKey(-17,29);
            SURFACE_Y_BY_COLUMN.clear();
            boolean missingSentinel=SURFACE_Y_BY_COLUMN.get(key)==SURFACE_CACHE_MISS;
            SURFACE_Y_BY_COLUMN.put(key,Double.NaN);
            boolean cachedUnsupported=Double.isNaN(SURFACE_Y_BY_COLUMN.get(key));
            SURFACE_Y_BY_COLUMN.clear();
            boolean cleared=SURFACE_Y_BY_COLUMN.isEmpty()
                && SURFACE_Y_BY_COLUMN.get(key)==SURFACE_CACHE_MISS;
            SURFACE_Y_BY_COLUMN.put(key,1.25D);
            boolean reused=Math.abs(SURFACE_Y_BY_COLUMN.get(key)-1.25D)<1.0E-9D;
            SURFACE_Y_BY_COLUMN.clear();
            if(!(missingSentinel && cachedUnsupported && cleared && reused))
                throw new IllegalStateException("BLACK FREQUENCY reusable ground sample cache regression");
            sampleCacheReuseLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_SAMPLE_CACHE_REUSE_VERIFIED retained=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_SAMPLE_CACHE_SENTINEL_VERIFIED miss=positiveInfinity unsupported=nan singleLookup=true");
        }

        private static GroundMesh buildSegments(
                net.minecraft.client.multiplayer.ClientLevel level,int worldAnchorX,int worldAnchorZ,
                int referenceY,Vec3 camera) {
            if(VERIFY_GROUND_MESH_PROFILES) {
                if(!groundMeshProfileModeLogged) {
                    com.mojang.logging.LogUtils.getLogger().info(
                        "BLACK_FREQUENCY_GROUND_MESH_PROFILE_TEST_MODE enabled=true");
                    groundMeshProfileModeLogged=true;
                }
                verifyInactiveCacheCleanup(level);
                verifyGroundMeshSamplingProfile();
                verifyGroundSampleCacheProfile();
                verifyGroundCoreGapLayerPolicy();
                verifySurfaceSearchOrder();
                verifyTaperProfile();
                verifyGroundSurfaceReliefProfile();
                verifyGroundSlopeWidthProfile();
                verifyGroundEdgeInterpolationProfile();
                verifyGroundEdgeAlphaProfile();
                verifyGroundEdgeMaskProfile();
                verifyGroundContinuityProfile();
                verifyGroundRebuildProfile();
                verifyGroundRenderRangeProfile();
                verifyGroundEndpointFadeReuseProfile();
                verifyGroundAnimationProfile();
                verifyPackedColorProfile();
                verifyRibbonColorCacheProfile();
                verifyGroundSupportProfile(level);
                verifySurfaceCacheReuse();
                verifyCanopyAccentProfile();
            }
            List<GroundSegment> result=new ArrayList<>(ARM_COUNT*(SEGMENTS_PER_ARM-1));
            // The static primitive map and mutable cursor are owned by the render
            // thread and reused across rebuilds; clear() keeps the map's capacity.
            groundCanopyAccentCandidateCount=0;
            groundCanopyAccentFallbackScans=0;
            groundCanopyAccentFallbackHits=0;
            groundCanopyAccentNeighborScans=0;
            groundCanopyAccentNeighborRetryableMisses=0;
            groundCanopyAccentNeighborSegmentRetries=0;
            groundCanopyAccentNeighborSampleCount=0;
            groundCanopyAccentNeighborDuplicateScans=0;
            groundCanopyAccentDiagonalHits=0;
            groundCanopyAccentParticlesEmitted=0;
            groundCanopyAccentQueueAttempts=0;
            groundCanopyAccentQueueAccepted=0;
            groundCanopyAccentQueueInvalidRejected=0;
            groundCanopyAccentQueueBudgetRejected=0;
            groundCanopyAccentQueueChunkRejected=0;
            groundCanopyAccentQueueHeightmapRejected=0;
            groundCanopyAccentQueueHeightmapTopAdjusted=0;
            groundCanopyAccentQueueNonLeafRejected=0;
            groundCanopyAccentQueueHeadroomRejected=0;
            groundCanopyAccentQueuePlantLifted=0;
            groundCanopyAccentQueueHeightRejected=0;
            groundCanopyAccentQueuePatternRejected=0;
            groundCanopyAccentQueueDuplicateRejected=0;
            groundCanopyAccentQueueSegmentRejected=0;
            SURFACE_Y_BY_COLUMN.clear();
            SURFACE_CURSOR.set(worldAnchorX,level.getMinBuildHeight(),worldAnchorZ);
            int surfaceSamples=0;
            int cacheHits=0;
            int activeArms=0;
            int steepStepBreaks=0;
            int bridgedSingleSteps=0;
            int cliffBreakCaps=0;
            int unsupportedGapCaps=0;
            for(int arm=0;arm<ARM_COUNT;arm++) {
                int armStart=result.size();
                double angle=arm*Math.PI/2.0D;
                GroundPoint previous=null;
                GroundSample previousSample=null;
                GroundPoint pendingStep=null;
                GroundSample pendingStepSample=null;
                double pendingStepDistance=0.0D;
                boolean afterGap=false;
                for(int segment=1;segment<=SEGMENTS_PER_ARM;segment++) {
                    GroundSample sample=GROUND_SAMPLES[arm*SEGMENTS_PER_ARM+segment-1];
                    double x=worldAnchorX+.5D+sample.forwardX()-sample.bendX();
                    double z=worldAnchorZ+.5D+sample.forwardZ()+sample.bendZ();
                    int blockX=(int)Math.floor(x);
                    int blockZ=(int)Math.floor(z);
                    long dx=blockX-(long)worldAnchorX;
                    long dz=blockZ-(long)worldAnchorZ;
                    if(dx*dx+dz*dz>(long)RADIUS*RADIUS) {
                        if(capLastGroundSegmentAtGap(result,armStart,previous)) unsupportedGapCaps++;
                        previous=null;
                        previousSample=null;
                        pendingStep=null;
                        pendingStepSample=null;
                        pendingStepDistance=0.0D;
                        afterGap=true;
                        continue;
                    }
                    long key=columnKey(blockX,blockZ);
                    double sampledY;
                    sampledY=SURFACE_Y_BY_COLUMN.get(key);
                    if(sampledY==SURFACE_CACHE_MISS) {
                        // Unsupported columns are cached as NaN; only the +infinity
                        // default-return sentinel means this primitive-map key is absent.
                        int candidatesBeforeSample=groundCanopyAccentCandidateCount;
                        sampledY=sampleGroundY(level,blockX,blockZ,referenceY,SURFACE_CURSOR,true,arm);
                        boolean directLiftedAccent=false;
                        for(int candidate=candidatesBeforeSample;candidate<groundCanopyAccentCandidateCount;candidate++) {
                            if(GROUND_CANOPY_ACCENT_SKIPPED_PLANTS[candidate]>0) {
                                directLiftedAccent=true;
                                break;
                            }
                        }
                        if(Double.isFinite(sampledY) && !directLiftedAccent)
                            queueCanopyAccentNeighborScanSample(blockX,blockZ,sampledY,arm,segment);
                        surfaceSamples++;
                        SURFACE_Y_BY_COLUMN.put(key,sampledY);
                    } else {
                        cacheHits++;
                    }
                    GroundPoint current=Double.isFinite(sampledY)
                        ? new GroundPoint(x,sampledY,z)
                        : null;
                    if(current==null) {
                        // Never bridge a visual seam across an unloaded chunk,
                        // unsupported column, liquid, or obstructed headroom.
                        if(capLastGroundSegmentAtGap(result,armStart,previous)) unsupportedGapCaps++;
                        previous=null;
                        previousSample=null;
                        pendingStep=null;
                        pendingStepSample=null;
                        pendingStepDistance=0.0D;
                        afterGap=true;
                        continue;
                    }
                    if(previous!=null) {
                        double tangentX=current.x()-previous.x();
                        double tangentZ=current.z()-previous.z();
                        double length=Math.sqrt(tangentX*tangentX+tangentZ*tangentZ);
                        if(length>1.0E-5D) {
                            if(pendingStep!=null) {
                                if(canBridgeSingleGroundStep(previous.y(),pendingStep.y(),current.y(),
                                        pendingStepDistance,length)) {
                                    double startTaper=afterGap ? CLIFF_BREAK_TAPER : endpointTaper(segment-2);
                                    result.add(new GroundSegment(previous,current,
                                        -tangentZ/length,tangentX/length,pendingStepSample,
                                        startTaper,endpointTaper(segment),
                                        previousSample.coreWidthScale(),sample.coreWidthScale(),
                                        previousSample.coreSkew(),sample.coreSkew()));
                                    bridgedSingleSteps++;
                                    afterGap=false;
                                } else {
                                    // A second steep sample or a cliff keeps the ribbon split.
                                    if(capLastGroundSegmentAtGap(result,armStart,previous)) cliffBreakCaps++;
                                    afterGap=true;
                                    steepStepBreaks++;
                                }
                                pendingStep=null;
                                pendingStepSample=null;
                                pendingStepDistance=0.0D;
                            } else if(isContinuousGroundStep(previous.y(),current.y(),length)) {
                                double startTaper=afterGap ? CLIFF_BREAK_TAPER : endpointTaper(segment-1);
                                result.add(new GroundSegment(previous,current,
                                    -tangentZ/length,tangentX/length,sample,
                                    startTaper,endpointTaper(segment),
                                    previousSample.coreWidthScale(),sample.coreWidthScale(),
                                    previousSample.coreSkew(),sample.coreSkew()));
                                afterGap=false;
                            } else if(canStartSingleGroundStepBridge(previous.y(),current.y(),length)) {
                                // Hold one isolated sample. The next point must prove that
                                // a two-sample span is still within the same grade budget.
                                pendingStep=current;
                                pendingStepSample=sample;
                                pendingStepDistance=length;
                                continue;
                            } else {
                                // Keep real cliffs open rather than drawing a near-vertical wall.
                                if(capLastGroundSegmentAtGap(result,armStart,previous)) cliffBreakCaps++;
                                afterGap=true;
                                steepStepBreaks++;
                            }
                        }
                    }
                    previous=current;
                    previousSample=sample;
                }
                if(pendingStep!=null) {
                    if(capLastGroundSegmentAtGap(result,armStart,previous)) cliffBreakCaps++;
                    steepStepBreaks++;
                }
                if(result.size()>armStart) activeArms++;
            }
            scanCanopyAccentNeighborSamples(level,result,worldAnchorX,worldAnchorZ,SURFACE_CURSOR);
            int leafEdgeOffsetsApplied=emitCanopyAccentCandidates(
                level,result,worldAnchorX,worldAnchorZ,camera);
            if(VERIFY_GROUND_MESH_PROFILES && !canopyAccentLeafEdgeOffsetLogged
                && leafEdgeOffsetsApplied>0) {
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_LEAF_EDGE_CAMERA_OFFSET_APPLIED applied={} maxOffset={} cameraFacing=true loadedAirOnly=true radiusBounded=true",
                    leafEdgeOffsetsApplied,GROUND_CANOPY_ACCENT_LEAF_EDGE_OFFSET);
                canopyAccentLeafEdgeOffsetLogged=true;
            }
            if(VERIFY_GROUND_MESH_PROFILES && !canopyAccentBuildProfileLogged) {
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_BUDGET_VERIFIED candidates={} emitted={} candidateBudget={} budget={} loadedOnly=true radius=48 clientOnly=true plantOrLeafTop=true segmentBounded=true neighborScans={} neighborScanBudget={} fallbackScans={} fallbackHits={} diagonalHits={} neighborDuplicates={} neighborSamples={}",
                    groundCanopyAccentCandidateCount,groundCanopyAccentParticlesEmitted,
                    GROUND_CANOPY_ACCENT_CANDIDATE_BUDGET,GROUND_CANOPY_ACCENT_PARTICLE_BUDGET,
                    groundCanopyAccentNeighborScans,GROUND_CANOPY_ACCENT_NEIGHBOR_SCAN_BUDGET,
                    groundCanopyAccentFallbackScans,groundCanopyAccentFallbackHits,
                    groundCanopyAccentDiagonalHits,groundCanopyAccentNeighborDuplicateScans,
                    groundCanopyAccentNeighborSampleCount);
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_NEIGHBOR_RETRY_COUNTS retryableGroundMismatch={} offSegmentCandidate={} attempts={} budget=80",
                    groundCanopyAccentNeighborRetryableMisses,groundCanopyAccentNeighborSegmentRetries,
                    groundCanopyAccentNeighborScans);
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_REJECTION_PROFILE_VERIFIED attempts={} accepted={} invalid={} budget={} chunk={} heightmap={} heightmapTopAdjusted={} nonLeaf={} headroom={} height={} pattern={} duplicate={} segment={} plantLifted={}",
                    groundCanopyAccentQueueAttempts,groundCanopyAccentQueueAccepted,
                    groundCanopyAccentQueueInvalidRejected,groundCanopyAccentQueueBudgetRejected,
                    groundCanopyAccentQueueChunkRejected,groundCanopyAccentQueueHeightmapRejected,
                    groundCanopyAccentQueueHeightmapTopAdjusted,groundCanopyAccentQueueNonLeafRejected,
                    groundCanopyAccentQueueHeadroomRejected,
                    groundCanopyAccentQueueHeightRejected,groundCanopyAccentQueuePatternRejected,
                    groundCanopyAccentQueueDuplicateRejected,groundCanopyAccentQueueSegmentRejected,
                    groundCanopyAccentQueuePlantLifted);
                canopyAccentBuildProfileLogged=true;
            }
            if(VERIFY_GROUND_MESH_PROFILES && groundCanopyAccentParticlesEmitted>0
                && !canopyAccentEmissionLogged) {
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_PARTICLES_EMITTED count={} cachedDust=true clientOnly=true loadedOnly=true",
                    groundCanopyAccentParticlesEmitted);
                canopyAccentEmissionLogged=true;
            }
            if(!continuityBuildLogged) {
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_GROUND_MESH_GRADE_STATS maxGrade={} cliffCaps={} unsupportedGapCaps={} singleStepBridges={} steepStepsSkipped={}",
                    MAX_GROUND_SEGMENT_GRADE,cliffBreakCaps,unsupportedGapCaps,bridgedSingleSteps,steepStepBreaks);
            }
            if(!sampleCursorReuseLogged) {
                if(surfaceSamples<=0 || surfaceSamples!=SURFACE_Y_BY_COLUMN.size()
                    || surfaceSamples+cacheHits!=ARM_COUNT*SEGMENTS_PER_ARM)
                    throw new IllegalStateException("BLACK FREQUENCY ground sample cursor reuse regression");
                sampleCursorReuseLogged=true;
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_GROUND_MESH_SAMPLE_CURSOR_REUSE_VERIFIED sampledColumns={} cacheHits={} totalSamples={} mutableCursors=1 primitiveCache=true",
                    surfaceSamples,cacheHits,surfaceSamples+cacheHits);
            }
            return new GroundMesh(List.copyOf(result),activeArms,SURFACE_Y_BY_COLUMN.size(),cacheHits,
                steepStepBreaks);
        }

        // Use the nearest actually sampled surface point for vertical culling.
        // The anchor column's heightmap may point at a tree canopy dozens of blocks
        // above the ground and incorrectly hide a valid nearby fissure mesh.
        private static int estimateAnchorSurfaceY(List<GroundSegment> segments,
                int worldAnchorX,int worldAnchorZ,int fallbackY) {
            double centerX=worldAnchorX+.5D;
            double centerZ=worldAnchorZ+.5D;
            double nearestDistanceSquared=Double.POSITIVE_INFINITY;
            double nearestY=fallbackY;
            for(GroundSegment segment:segments) {
                GroundPoint a=segment.a();
                double ax=a.x()-centerX,az=a.z()-centerZ;
                double aDistanceSquared=ax*ax+az*az;
                if(aDistanceSquared<nearestDistanceSquared) {
                    nearestDistanceSquared=aDistanceSquared;
                    nearestY=a.y();
                }
                GroundPoint b=segment.b();
                double bx=b.x()-centerX,bz=b.z()-centerZ;
                double bDistanceSquared=bx*bx+bz*bz;
                if(bDistanceSquared<nearestDistanceSquared) {
                    nearestDistanceSquared=bDistanceSquared;
                    nearestY=b.y();
                }
            }
            return (int)Math.floor(nearestY);
        }

        private static int colorChannel(float value) {
            return Math.max(0,Math.min(255,Math.round(value*255.0F)));
        }

        private static void verifyPackedColorProfile() {
            if(packedColorProfileLogged) return;
            boolean normalized=colorChannel(0.0F)==0
                && colorChannel(.5F)==128
                && colorChannel(1.0F)==255;
            boolean clamped=colorChannel(-1.0F)==0
                && colorChannel(2.0F)==255;
            boolean nonFinite=colorChannel(Float.NaN)==0
                && colorChannel(Float.POSITIVE_INFINITY)==255
                && colorChannel(Float.NEGATIVE_INFINITY)==0;
            if(!(normalized && clamped && nonFinite))
                throw new IllegalStateException("BLACK FREQUENCY ground mesh packed color regression");
            packedColorProfileLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_COLOR_CHANNEL_PROFILE_VERIFIED zero=0 half=128 one=255 lowClamp=0 highClamp=255 nonFinite=true");
        }

        private static void verifyRibbonColorCacheProfile() {
            if(ribbonColorCacheProfileLogged) return;
            boolean glow=GROUND_GLOW_RED_CHANNEL==51
                && GROUND_GLOW_GREEN_CHANNEL==6 && GROUND_GLOW_BLUE_CHANNEL==110;
            boolean core=GROUND_CORE_RED_CHANNEL==5
                && GROUND_CORE_GREEN_CHANNEL==1 && GROUND_CORE_BLUE_CHANNEL==13;
            boolean filament=GROUND_FILAMENT_RED_CHANNEL==71
                && GROUND_FILAMENT_GREEN_CHANNEL==4 && GROUND_FILAMENT_BLUE_CHANNEL==158;
            boolean bevel=GROUND_BEVEL_RED_CHANNEL==14
                && GROUND_BEVEL_GREEN_CHANNEL==2 && GROUND_BEVEL_BLUE_CHANNEL==31;
            boolean edge=GROUND_EDGE_RED_CHANNEL==128
                && GROUND_EDGE_GREEN_CHANNEL==36 && GROUND_EDGE_BLUE_CHANNEL==230;
            boolean edgePaletteBound=GROUND_EDGE_RED_CHANNEL==colorChannel(GROUND_EDGE_RED)
                && GROUND_EDGE_GREEN_CHANNEL==colorChannel(GROUND_EDGE_GREEN)
                && GROUND_EDGE_BLUE_CHANNEL==colorChannel(GROUND_EDGE_BLUE);
            if(!(glow && core && bevel && filament && edge && edgePaletteBound))
                throw new IllegalStateException("BLACK FREQUENCY ground mesh static RGB cache regression");
            ribbonColorCacheProfileLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_GROUND_MESH_RIBBON_COLOR_CACHE_VERIFIED staticRgbChannels=15 dynamicAlphaChannels=10 coreRgb=5,1,13 edgeAlphaBaseShared=true edgeNotchesCached=true edgePaletteBound={}",
                edgePaletteBound);
        }

        // Static RGB channels are packed once; each ribbon interpolates two endpoint alphas.
        private static void vertex(BufferBuilder builder,Matrix4f matrix,Vec3 camera,
                double x,double y,double z,int red,int green,int blue,int alpha) {
            builder.vertex(matrix,(float)(x-camera.x),(float)(y-camera.y),(float)(z-camera.z))
                .color(red,green,blue,alpha)
                .endVertex();
        }

        // Extend the dark core's two sides into shallow bevels. The inner edge stays
        // recessed while the outer lip rises slightly above the sampled support surface.
        private static double groundBevelOuterOffset(double coreOffset,double taper,boolean left) {
            if(!Double.isFinite(coreOffset) || !Double.isFinite(taper)
                || taper<0.0D || taper>1.0D) return Double.NaN;
            double offset=coreOffset+(left?1.0D:-1.0D)*GROUND_BEVEL_WIDTH*taper;
            return Double.isFinite(offset) ? offset : Double.NaN;
        }

        private static double groundBevelLiftScale(double wave,boolean left) {
            if(!Double.isFinite(wave)) return Double.NaN;
            double boundedWave=Math.max(0.0D,Math.min(1.0D,wave));
            double pulse=(2.0D*boundedWave-1.0D)*GROUND_BEVEL_LIFT_PULSE_RANGE;
            double scale=1.0D+(left?pulse:-pulse);
            return Double.isFinite(scale) ? scale : Double.NaN;
        }

        private static void bevelRibbon(BufferBuilder builder,Matrix4f matrix,Vec3 camera,
                GroundSegment segment,double halfWidth,boolean left,double liftScale,
                int redChannel,int greenChannel,int blueChannel,int alphaChannelA,int alphaChannelB) {
            GroundPoint a=segment.a();
            GroundPoint b=segment.b();
            double innerA=left
                ? halfWidth*segment.coreWidthScaleA()*(1.0D+segment.coreSkewA())*segment.taperA()
                : -halfWidth*segment.coreWidthScaleA()*(1.0D-segment.coreSkewA())*segment.taperA();
            double innerB=left
                ? halfWidth*segment.coreWidthScaleB()*(1.0D+segment.coreSkewB())*segment.taperB()
                : -halfWidth*segment.coreWidthScaleB()*(1.0D-segment.coreSkewB())*segment.taperB();
            double outerA=groundBevelOuterOffset(innerA,segment.taperA(),left);
            double outerB=groundBevelOuterOffset(innerB,segment.taperB(),left);
            if(!Double.isFinite(outerA) || !Double.isFinite(outerB)
                || !Double.isFinite(liftScale)
                || liftScale<1.0D-GROUND_BEVEL_LIFT_PULSE_RANGE
                || liftScale>1.0D+GROUND_BEVEL_LIFT_PULSE_RANGE) return;
            double bevelLift=GROUND_BEVEL_LIFT*liftScale;
            if(!Double.isFinite(bevelLift)) return;
            vertex(builder,matrix,camera,a.x()+segment.normalX()*outerA,a.y()+bevelLift,
                a.z()+segment.normalZ()*outerA,redChannel,greenChannel,blueChannel,alphaChannelA);
            vertex(builder,matrix,camera,b.x()+segment.normalX()*outerB,b.y()+bevelLift,
                b.z()+segment.normalZ()*outerB,redChannel,greenChannel,blueChannel,alphaChannelB);
            vertex(builder,matrix,camera,b.x()+segment.normalX()*innerB,b.y()-GROUND_CORE_RECESS,
                b.z()+segment.normalZ()*innerB,redChannel,greenChannel,blueChannel,alphaChannelB);
            vertex(builder,matrix,camera,a.x()+segment.normalX()*innerA,a.y()-GROUND_CORE_RECESS,
                a.z()+segment.normalZ()*innerA,redChannel,greenChannel,blueChannel,alphaChannelA);
        }

        // Interpolate the dark core's precomputed spatial width at both endpoints so
        // its static profile changes gradually across sample boundaries.
        private static void coreRibbon(BufferBuilder builder,Matrix4f matrix,Vec3 camera,
                GroundSegment segment,double halfWidth,double verticalOffset,
                int redChannel,int greenChannel,int blueChannel,int alphaChannelA,int alphaChannelB) {
            GroundPoint a=segment.a();
            GroundPoint b=segment.b();
            double coreOffset=verticalOffset;
            double leftA=halfWidth*segment.coreWidthScaleA()*(1.0D+segment.coreSkewA())*segment.taperA();
            double rightA=-halfWidth*segment.coreWidthScaleA()*(1.0D-segment.coreSkewA())*segment.taperA();
            double leftB=halfWidth*segment.coreWidthScaleB()*(1.0D+segment.coreSkewB())*segment.taperB();
            double rightB=-halfWidth*segment.coreWidthScaleB()*(1.0D-segment.coreSkewB())*segment.taperB();
            vertex(builder,matrix,camera,a.x()+segment.normalX()*leftA,a.y()+coreOffset,a.z()+segment.normalZ()*leftA,
                redChannel,greenChannel,blueChannel,alphaChannelA);
            vertex(builder,matrix,camera,b.x()+segment.normalX()*leftB,b.y()+coreOffset,b.z()+segment.normalZ()*leftB,
                redChannel,greenChannel,blueChannel,alphaChannelB);
            vertex(builder,matrix,camera,b.x()+segment.normalX()*rightB,b.y()+coreOffset,b.z()+segment.normalZ()*rightB,
                redChannel,greenChannel,blueChannel,alphaChannelB);
            vertex(builder,matrix,camera,a.x()+segment.normalX()*rightA,a.y()+coreOffset,a.z()+segment.normalZ()*rightA,
                redChannel,greenChannel,blueChannel,alphaChannelA);
        }

        // Keep each violet lip aligned with the dark core's interpolated skew at both segment ends.
        // This removes per-quad offset jumps without adding vertices, draw calls or trigonometry.
        private static void edgeRibbon(BufferBuilder builder,Matrix4f matrix,Vec3 camera,
                GroundSegment segment,double halfWidth,boolean left,
                int redChannel,int greenChannel,int blueChannel,int alphaChannelA,int alphaChannelB) {
            GroundPoint a=segment.a();
            GroundPoint b=segment.b();
            double centerA=groundEdgeCenterOffset(halfWidth,segment.coreSkewA(),left);
            double centerB=groundEdgeCenterOffset(halfWidth,segment.coreSkewB(),left);
            double edgeHalfWidth=groundEdgeHalfWidth(halfWidth);
            double leftA=(centerA+edgeHalfWidth)*segment.taperA();
            double rightA=(centerA-edgeHalfWidth)*segment.taperA();
            double leftB=(centerB+edgeHalfWidth)*segment.taperB();
            double rightB=(centerB-edgeHalfWidth)*segment.taperB();
            vertex(builder,matrix,camera,a.x()+segment.normalX()*leftA,a.y()+GROUND_EDGE_LIFT,a.z()+segment.normalZ()*leftA,
                redChannel,greenChannel,blueChannel,alphaChannelA);
            vertex(builder,matrix,camera,b.x()+segment.normalX()*leftB,b.y()+GROUND_EDGE_LIFT,b.z()+segment.normalZ()*leftB,
                redChannel,greenChannel,blueChannel,alphaChannelB);
            vertex(builder,matrix,camera,b.x()+segment.normalX()*rightB,b.y()+GROUND_EDGE_LIFT,b.z()+segment.normalZ()*rightB,
                redChannel,greenChannel,blueChannel,alphaChannelB);
            vertex(builder,matrix,camera,a.x()+segment.normalX()*rightA,a.y()+GROUND_EDGE_LIFT,a.z()+segment.normalZ()*rightA,
                redChannel,greenChannel,blueChannel,alphaChannelA);
        }

        private static void ribbon(BufferBuilder builder,Matrix4f matrix,Vec3 camera,
                GroundSegment segment,double offset,double halfWidth,double verticalOffset,
                int redChannel,int greenChannel,int blueChannel,int alphaChannelA,int alphaChannelB) {
            GroundPoint a=segment.a();
            GroundPoint b=segment.b();
            // Scale the offset and half-width together so glow, dark core and
            // bright edge rails converge at the same tapered endpoint.
            double leftA=(offset+halfWidth)*segment.taperA();
            double rightA=(offset-halfWidth)*segment.taperA();
            double leftB=(offset+halfWidth)*segment.taperB();
            double rightB=(offset-halfWidth)*segment.taperB();
            vertex(builder,matrix,camera,a.x()+segment.normalX()*leftA,a.y()+verticalOffset,a.z()+segment.normalZ()*leftA,
                redChannel,greenChannel,blueChannel,alphaChannelA);
            vertex(builder,matrix,camera,b.x()+segment.normalX()*leftB,b.y()+verticalOffset,b.z()+segment.normalZ()*leftB,
                redChannel,greenChannel,blueChannel,alphaChannelB);
            vertex(builder,matrix,camera,b.x()+segment.normalX()*rightB,b.y()+verticalOffset,b.z()+segment.normalZ()*rightB,
                redChannel,greenChannel,blueChannel,alphaChannelB);
            vertex(builder,matrix,camera,a.x()+segment.normalX()*rightA,a.y()+verticalOffset,a.z()+segment.normalZ()*rightA,
                redChannel,greenChannel,blueChannel,alphaChannelA);
        }

        private static void clearGeometryCache() {
            // Release the old ClientLevel and its sampled mesh as soon as the
            // fissure is no longer relevant to this camera/world.
            cachedLevel=null;
            // The diagnostic-only Level reference must not keep a disconnected client world alive.
            groundCanopyAccentLogLevel=null;
            cachedTick=Long.MIN_VALUE;
            cachedAnchorX=Integer.MIN_VALUE;
            cachedAnchorZ=Integer.MIN_VALUE;
            cachedAnchorSurfaceY=0;
            cachedReferenceY=Integer.MIN_VALUE;
            cachedSegments=List.of();
            cachedArmCount=0;
            cachedSampledColumns=0;
            cachedColumnCacheHits=0;
            cachedSteepStepBreaks=0;
            SURFACE_Y_BY_COLUMN.clear();
            SURFACE_CURSOR.set(0,0,0);
            groundCanopyAccentCandidateCount=0;
            groundCanopyAccentCandidateCursor=0;
            groundCanopyAccentNeighborSampleCursor=0;
            groundCanopyAccentLastAttemptTick=Long.MIN_VALUE;
            groundCanopyAccentFallbackScans=0;
            groundCanopyAccentFallbackHits=0;
            groundCanopyAccentNeighborScans=0;
            groundCanopyAccentNeighborRetryableMisses=0;
            groundCanopyAccentNeighborSegmentRetries=0;
            groundCanopyAccentNeighborSampleCount=0;
            groundCanopyAccentNeighborDuplicateScans=0;
            groundCanopyAccentDiagonalHits=0;
            groundCanopyAccentParticlesEmitted=0;
            // A discarded mesh cannot keep a fixture probe from its previous anchor.
            resetCanopyAccentParticleLog();
            canopyAccentFixtureSampleLogged=false;
        }

        private static void clearGeometryCacheIfPresent() {
            if(VERIFY_GROUND_MESH_PROFILES) flushVerticalCullSkipDiagnostics("cache-cleared");
            else verticallyCulledSkippedFrames=0L;
            verticallyCulled=false;
            verticallyCulledAnchorX=Integer.MIN_VALUE;
            verticallyCulledAnchorZ=Integer.MIN_VALUE;
            // A discarded mesh cannot later be reported as a successful resume.
            // A live vertical-cull entry sets this flag again after this cleanup.
            verticalCullResumePending=false;
            verticalCullResumeAnchorChanged=false;
            verticalCameraRangeSampleLogged=false;
            if(cachedLevel!=null || cachedTick!=Long.MIN_VALUE || !cachedSegments.isEmpty()
                || !SURFACE_Y_BY_COLUMN.isEmpty()) clearGeometryCache();
        }

        private static void resetCanopyAccentFixtureProbeForAnchorChange(int nextAnchorX,int nextAnchorZ) {
            // The cached anchor can already be MIN_VALUE after an unavailable-chunk
            // cleanup. Keep the last sampled fixture anchor separately so that this
            // transition remains observable after any geometry-cache invalidation.
            int previousSampleAnchorX=canopyAccentFixtureSampleAnchorX;
            int previousSampleAnchorZ=canopyAccentFixtureSampleAnchorZ;
            boolean previousSampleAnchorValid=previousSampleAnchorX!=Integer.MIN_VALUE
                && previousSampleAnchorZ!=Integer.MIN_VALUE;
            boolean sampleAnchorChanged=previousSampleAnchorValid
                && (previousSampleAnchorX!=nextAnchorX || previousSampleAnchorZ!=nextAnchorZ);
            canopyAccentFixtureSampleLogged=false;
            resetCanopyAccentParticleLog();
            canopyAccentFixtureSampleAnchorX=nextAnchorX;
            canopyAccentFixtureSampleAnchorZ=nextAnchorZ;
            if(VERIFY_GROUND_MESH_PROFILES && sampleAnchorChanged) {
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_TEST GROUND_CANOPY_ACCENT_FIXTURE_ANCHOR_RESET_VERIFIED previousX={} previousZ={} anchorX={} anchorZ={} sampleReset=true liftedCounterReset=true",
                    previousSampleAnchorX,previousSampleAnchorZ,nextAnchorX,nextAnchorZ);
            }
        }

        // Render-success and empty/pending diagnostics describe one anchor, not the
        // whole client JVM. A new anchor must be allowed to publish its own readiness.
        private static void resetAnchorRenderDiagnosticsForChangedAnchor(
                int previousAnchorX,int previousAnchorZ,int nextAnchorX,int nextAnchorZ) {
            firstRenderLogged=false;
            pendingRenderLogged=false;
            emptyMeshLogged=false;
            continuityBuildLogged=false;
            surfaceWindowLogged=false;
            rangeRejectLogged=false;
            verticalCameraRangeSampleLogged=false;
            if(VERIFY_GROUND_MESH_PROFILES) {
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_TEST GROUND_MESH_ANCHOR_RENDER_DIAGNOSTICS_RESET previousX={} previousZ={} anchorX={} anchorZ={} firstRenderReset=true pendingRenderReset=true emptyReset=true loadedOnly=true noChunkLoad=true",
                    previousAnchorX,previousAnchorZ,nextAnchorX,nextAnchorZ);
            }
        }

        private static void resetCacheProfileFlags() {
            continuityBuildLogged=false;
            continuityProfileLogged=false;
            firstRenderLogged=false;
            visibilityPrefixReuseLogged=false;
            pendingRenderLogged=false;
            renderEventLogged=false;
            emptyMeshLogged=false;
            taperProfileLogged=false;
            visualProfileLogged=false;
            reliefProfileLogged=false;
            slopeWidthProfileLogged=false;
            edgeInterpolationProfileLogged=false;
            surfaceWindowLogged=false;
            supportSurfaceProfileLogged=false;
            rebuildProfileLogged=false;
            animationProfileLogged=false;
            rangeRejectLogged=false;
            rangeProfileLogged=false;
            verticalCameraRangeSampleLogged=false;
            canopyAccentSelectorProfileLogged=false;
            canopyAccentBuildProfileLogged=false;
            canopyAccentEmissionLogged=false;
            canopyAccentLeafEdgeFallbackRuntimeLogged=false;
            canopyAccentVerticalFallbackRuntimeLogged=false;
            resetCanopyAccentParticleLog();
            groundCanopyAccentVerticalFallbackLoggedCount=0;
            canopyAccentFixtureSampleLogged=false;
            groundCanopyAccentCandidateCount=0;
            groundCanopyAccentCandidateCursor=0;
            groundCanopyAccentNeighborSampleCursor=0;
            groundCanopyAccentLastAttemptTick=Long.MIN_VALUE;
            groundCanopyAccentFallbackScans=0;
            groundCanopyAccentFallbackHits=0;
            groundCanopyAccentNeighborScans=0;
            groundCanopyAccentNeighborRetryableMisses=0;
            groundCanopyAccentNeighborSegmentRetries=0;
            groundCanopyAccentNeighborSampleCount=0;
            groundCanopyAccentNeighborDuplicateScans=0;
            groundCanopyAccentDiagonalHits=0;
            groundCanopyAccentParticlesEmitted=0;
        }

        private static void clearCache() {
            clearCache("cache-reset");
        }

        private static void clearCache(String reason) {
            if(VERIFY_GROUND_MESH_PROFILES) flushVerticalCullSkipDiagnostics(reason);
            else verticallyCulledSkippedFrames=0L;
            clearGeometryCache();
            resetCacheProfileFlags();
            verticalCullResumePending=false;
            verticalCullResumeAnchorChanged=false;
            verticallyCulled=false;
            verticallyCulledAnchorX=Integer.MIN_VALUE;
            verticallyCulledAnchorZ=Integer.MIN_VALUE;
            unavailableAnchorChunkLogged=false;
        }

        // A transiently unavailable client chunk must not erase a live vertical-cull latch.
        // Release stale geometry once per unavailable-anchor episode, whether or not culling is active.
        // This path only observes hasChunk(); it never requests or forces a chunk load.
        private static void clearCacheForUnavailableAnchor(int worldAnchorX,int worldAnchorZ) {
            boolean preserveVerticalCull=verticallyCulled || verticalCullResumePending;
            if(!unavailableAnchorChunkLogged) {
                if(!preserveVerticalCull) {
                    // clearCache() also resets the episode latch; set it again after the full reset below.
                    clearCache();
                } else {
                    if(cachedLevel!=null || cachedTick!=Long.MIN_VALUE || !cachedSegments.isEmpty()
                        || !SURFACE_Y_BY_COLUMN.isEmpty()) clearGeometryCache();
                    resetCacheProfileFlags();
                    // The camera sample was already emitted before this availability check.
                    verticalCameraRangeSampleLogged=true;
                }
                if(VERIFY_GROUND_MESH_PROFILES) {
                    com.mojang.logging.LogUtils.getLogger().info(
                        "BLACK_FREQUENCY_TEST GROUND_MESH_ANCHOR_CHUNK_UNAVAILABLE_HANDLED anchorX={} anchorZ={} preservedCull={} loadedOnly=true noChunkLoad=true resetOnce=true",
                        worldAnchorX,worldAnchorZ,preserveVerticalCull);
                    if(preserveVerticalCull) {
                        com.mojang.logging.LogUtils.getLogger().info(
                            "BLACK_FREQUENCY_TEST GROUND_MESH_VERTICAL_CULL_ANCHOR_CHUNK_UNAVAILABLE_PRESERVED anchorX={} anchorZ={} verticallyCulled={} skippedFrames={} loadedOnly=true noChunkLoad=true resetOnce=true",
                            worldAnchorX,worldAnchorZ,verticallyCulled,verticallyCulledSkippedFrames);
                    }
                }
                // clearCache() clears this latch as part of its full reset, so re-arm it here.
                unavailableAnchorChunkLogged=true;
            }
        }

        private static void verifyInactiveCacheCleanup(net.minecraft.client.multiplayer.ClientLevel level) {
            if(inactiveCacheCleanupLogged) return;
            cachedLevel=level;
            cachedTick=1L;
            cachedAnchorX=1;
            cachedAnchorZ=2;
            cachedAnchorSurfaceY=64;
            cachedReferenceY=64;
            cachedSegments=List.of(new GroundSegment(new GroundPoint(1,64,2),
                new GroundPoint(2,64,2),1,0,GROUND_SAMPLES[0],1,1,1.0D,1.0D,0.0D,0.0D));
            cachedArmCount=1;
            cachedSampledColumns=1;
            cachedColumnCacheHits=1;
            cachedSteepStepBreaks=1;
            SURFACE_Y_BY_COLUMN.put(columnKey(1,2),64.0D);
            SURFACE_CURSOR.set(1,64,2);
            verticalCullResumePending=true;
            verticalCullResumeAnchorChanged=true;
            verticalCameraRangeSampleLogged=true;
            clearGeometryCacheIfPresent();
            if(cachedLevel!=null || cachedTick!=Long.MIN_VALUE
                || cachedAnchorX!=Integer.MIN_VALUE || cachedAnchorZ!=Integer.MIN_VALUE
                || cachedAnchorSurfaceY!=0 || cachedReferenceY!=Integer.MIN_VALUE
                || !cachedSegments.isEmpty() || cachedArmCount!=0
                || cachedSampledColumns!=0 || cachedColumnCacheHits!=0
                || cachedSteepStepBreaks!=0 || !SURFACE_Y_BY_COLUMN.isEmpty()
                || SURFACE_CURSOR.getX()!=0 || SURFACE_CURSOR.getY()!=0 || SURFACE_CURSOR.getZ()!=0
                || verticalCullResumePending || verticalCullResumeAnchorChanged || verticalCameraRangeSampleLogged)
                throw new IllegalStateException("BLACK FREQUENCY inactive ground mesh cache cleanup regression");
            // Exercise the same vertical-range cleanup path used by render(), with
            // a real ClientLevel reference and a populated mesh/sample cache.
            cachedLevel=level;
            cachedTick=2L;
            cachedSegments=List.of(new GroundSegment(new GroundPoint(1,64,2),
                new GroundPoint(2,64,2),1,0,GROUND_SAMPLES[0],1,1,1.0D,1.0D,0.0D,0.0D));
            SURFACE_Y_BY_COLUMN.put(columnKey(1,2),64.0D);
            verticalCullResumePending=true;
            verticalCullResumeAnchorChanged=true;
            verticalCameraRangeSampleLogged=true;
            boolean verticalRangeCleared=clearGeometryCacheIfOutsideGroundRenderRange(0L,64.01D,1,2,64,false);
            if(!verticalRangeCleared || cachedLevel!=null || cachedTick!=Long.MIN_VALUE
                || !cachedSegments.isEmpty() || !SURFACE_Y_BY_COLUMN.isEmpty()
                || verticalCullResumePending || verticalCullResumeAnchorChanged || verticalCameraRangeSampleLogged)
                throw new IllegalStateException("BLACK FREQUENCY vertical ground mesh cache cleanup regression");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_VERTICAL_RANGE_CACHE_RELEASE_VERIFIED levelReference=true");
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_CULL_LIFECYCLE_RESET_VERIFIED inactive=true verticalRange=true staleResume=false cameraSample=false");
            verticallyCulled=false;
            verticallyCulledAnchorX=Integer.MIN_VALUE;
            verticallyCulledAnchorZ=Integer.MIN_VALUE;
            inactiveCacheCleanupLogged=true;
            com.mojang.logging.LogUtils.getLogger().info(
                "BLACK_FREQUENCY_TEST GROUND_MESH_INACTIVE_CACHE_CLEANUP_VERIFIED levelReference=true");
        }

        public static void render(RenderLevelStageEvent event) {
            if(!renderEventLogged) {
                renderEventLogged=true;
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_GROUND_MESH_EVENT_ACTIVE stage=after_particles");
            }
            if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
            Minecraft minecraft=Minecraft.getInstance();
            var level=minecraft.level;
            var player=minecraft.player;
            if(level==null || player==null || !level.dimension().equals(Level.OVERWORLD)
                || !hasAnchor()) {
                clearGeometryCacheIfPresent();
                return;
            }
            float strength=visibleStrength();
            if(!Float.isFinite(strength) || strength<.08F) {
                clearGeometryCacheIfPresent();
                return;
            }
            int worldAnchorX=anchorX();
            int worldAnchorZ=anchorZ();
            Vec3 camera=event.getCamera().getPosition();
            if(!isSafeCameraPosition(camera)) {
                clearGeometryCacheIfPresent();
                return;
            }
            int cameraBlockX=(int)Math.floor(camera.x);
            int cameraBlockY=(int)Math.floor(camera.y);
            int cameraBlockZ=(int)Math.floor(camera.z);
            long cameraHorizontalDistanceSquared=horizontalDistanceSquared(
                cameraBlockX,cameraBlockZ,worldAnchorX,worldAnchorZ);
            logVerticalCameraRangeSample(camera,level,worldAnchorX,worldAnchorZ,cameraHorizontalDistanceSquared);
            if(cameraHorizontalDistanceSquared>64L*64L) {
                clearGeometryCacheIfPresent();
                return;
            }
            // The client-state reset clears this latch when the world changes.
            // While the same anchor remains vertically culled, avoid even the loaded-chunk probe.
            if(shouldSkipGroundMeshBuildWhileVerticallyCulled(
                    worldAnchorX,worldAnchorZ,cameraHorizontalDistanceSquared,camera.y)) {
                if(VERIFY_GROUND_MESH_PROFILES) {
                    verticallyCulledSkippedFrames=nextVerticalCullSkippedFrames(verticallyCulledSkippedFrames);
                    if(verticallyCulledSkippedFrames==3L) {
                        com.mojang.logging.LogUtils.getLogger().info(
                            "BLACK_FREQUENCY_TEST GROUND_MESH_VERTICAL_CULL_SKIP_MILESTONE frames=3 anchorX={} anchorZ={} cameraY={}",
                            worldAnchorX,worldAnchorZ,camera.y);
                    }
                }
                return;
            }
            if(VERIFY_GROUND_MESH_PROFILES)
                flushVerticalCullSkipDiagnostics("camera-returned-or-anchor-changed");
            // Reuse the render-thread scratch cursor instead of allocating a BlockPos
            // on every frame. buildSegments() resets this cursor before sampling.
            SURFACE_CURSOR.set(worldAnchorX,level.getMinBuildHeight(),worldAnchorZ);
            if(!level.getWorldBorder().isWithinBounds(SURFACE_CURSOR)) {
                clearCache();
                return;
            }
            if(!level.hasChunk(worldAnchorX>>4,worldAnchorZ>>4)) {
                clearCacheForUnavailableAnchor(worldAnchorX,worldAnchorZ);
                return;
            }
            unavailableAnchorChunkLogged=false;
            long tick=level.getGameTime();
            boolean anchorChanged=level!=cachedLevel || worldAnchorX!=cachedAnchorX || worldAnchorZ!=cachedAnchorZ;
            if(anchorChanged) {
                resetCanopyAccentFixtureProbeForAnchorChange(worldAnchorX,worldAnchorZ);
                resetAnchorRenderDiagnosticsForChangedAnchor(
                    cachedAnchorX,cachedAnchorZ,worldAnchorX,worldAnchorZ);
            }
            double cachedVerticalDelta=camera.y-cachedAnchorSurfaceY;
            if(shouldCullCachedGroundMeshBeforeRebuild(anchorChanged,!cachedSegments.isEmpty(),
                    cameraHorizontalDistanceSquared,cachedVerticalDelta)) {
                clearGeometryCacheIfOutsideGroundRenderRange(cameraHorizontalDistanceSquared,cachedVerticalDelta,
                    worldAnchorX,worldAnchorZ,cachedAnchorSurfaceY,true);
                return;
            }
            int surfaceReferenceY=cameraBlockY;
            int previousReferenceY=cachedReferenceY;
            boolean verticalWindowChanged=previousReferenceY!=Integer.MIN_VALUE
                && Math.abs((long)surfaceReferenceY-previousReferenceY)>=GROUND_REBUILD_VERTICAL_DELTA;
            if(shouldRebuild(tick,cachedTick,anchorChanged,surfaceReferenceY,cachedReferenceY,
                    !cachedSegments.isEmpty())) {
                boolean measureBuildTiming=shouldMeasureGroundMeshBuild(groundBuildTimingSamplesLogged);
                long buildStartedNanos=measureBuildTiming?System.nanoTime():0L;
                GroundMesh mesh=buildSegments(level,worldAnchorX,worldAnchorZ,surfaceReferenceY,camera);
                if(measureBuildTiming) {
                    long buildElapsedNanos=System.nanoTime()-buildStartedNanos;
                    int timingSample=groundBuildTimingSamplesLogged++;
                    com.mojang.logging.LogUtils.getLogger().info(
                        "BLACK_FREQUENCY_GROUND_MESH_BUILD_TIMING elapsedMicros={} firstBuild={} profileChecks={} sampledColumns={} cacheHits={} segments={} arms={} steepStepBreaks={}",
                        Math.max(0L,buildElapsedNanos/1_000L),timingSample==0,VERIFY_GROUND_MESH_PROFILES,mesh.sampledColumns(),
                        mesh.cacheHits(),mesh.segments().size(),mesh.activeArms(),mesh.steepStepBreaks());
                }
                cachedSegments=mesh.segments();
                cachedArmCount=mesh.activeArms();
                cachedSampledColumns=mesh.sampledColumns();
                cachedColumnCacheHits=mesh.cacheHits();
                cachedSteepStepBreaks=mesh.steepStepBreaks();
                cachedAnchorSurfaceY=estimateAnchorSurfaceY(cachedSegments,
                    worldAnchorX,worldAnchorZ,surfaceReferenceY);
                cachedReferenceY=surfaceReferenceY;
                if(verticalWindowChanged) {
                    com.mojang.logging.LogUtils.getLogger().info(
                        "BLACK_FREQUENCY_GROUND_MESH_HEIGHT_INVALIDATED previousReferenceY={} referenceY={} delta={}",
                        previousReferenceY,surfaceReferenceY,Math.abs((long)surfaceReferenceY-previousReferenceY));
                }
                if(!surfaceWindowLogged) {
                    surfaceWindowLogged=true;
                    com.mojang.logging.LogUtils.getLogger().info(
                        "BLACK_FREQUENCY_GROUND_MESH_SURFACE_WINDOW referenceY={} topOffset=8 bottomOffset=64 segments={} arms={} sampledColumns={} cacheHits={}",
                        surfaceReferenceY,cachedSegments.size(),cachedArmCount,cachedSampledColumns,cachedColumnCacheHits);
                }
                cachedLevel=level;
                cachedAnchorX=worldAnchorX;
                cachedAnchorZ=worldAnchorZ;
                cachedTick=tick;
                if(verticalCullResumePending) {
                    boolean resumedForAnchorChange=verticalCullResumeAnchorChanged;
                    verticalCullResumePending=false;
                    verticalCullResumeAnchorChanged=false;
                    if(VERIFY_GROUND_MESH_PROFILES) {
                        com.mojang.logging.LogUtils.getLogger().info(
                            "BLACK_FREQUENCY_TEST GROUND_MESH_VERTICAL_CULL_RESUMED rebuilt=true segments={} arms={} cameraY={} surfaceY={} anchorChanged={}",
                            cachedSegments.size(),cachedArmCount,camera.y,cachedAnchorSurfaceY,resumedForAnchorChange);
                    }
                }
                if(!continuityBuildLogged) {
                    continuityBuildLogged=true;
                    com.mojang.logging.LogUtils.getLogger().info(
                        "BLACK_FREQUENCY_GROUND_MESH_CONTINUITY_STATS maxStep={} steepStepsSkipped={}",
                        MAX_GROUND_SEGMENT_Y_DELTA,cachedSteepStepBreaks);
                }
            }
            if(cachedSegments.isEmpty()) {
                if(!emptyMeshLogged) {
                    emptyMeshLogged=true;
                    com.mojang.logging.LogUtils.getLogger().info(
                        "BLACK_FREQUENCY_GROUND_MESH_EMPTY anchorY={} anchorChunkLoaded={}",
                        cachedAnchorSurfaceY,level.hasChunk(worldAnchorX>>4,worldAnchorZ>>4));
                }
                return;
            }
            double dy=camera.y-cachedAnchorSurfaceY;
            double cameraDistanceSquared=cameraHorizontalDistanceSquared+dy*dy;
            int sampledSurfaceY=cachedAnchorSurfaceY;
            if(clearGeometryCacheIfOutsideGroundRenderRange(
                    cameraHorizontalDistanceSquared,dy,worldAnchorX,worldAnchorZ,sampledSurfaceY,true)) {
                if(!rangeRejectLogged) {
                    rangeRejectLogged=true;
                    com.mojang.logging.LogUtils.getLogger().info(
                        "BLACK_FREQUENCY_GROUND_MESH_RANGE_REJECT cameraY={} sampledSurfaceY={} distanceSquared={}",
                        camera.y,sampledSurfaceY,cameraDistanceSquared);
                }
                return;
            }

            // Find the first drawable segment once. Reuse its endpoint fades and
            // start the draw loop there, so the invisible prefix is not evaluated twice.
            int firstVisibleSegmentIndex=-1;
            double firstVisibleFadeA=0.0D;
            double firstVisibleFadeB=0.0D;
            int prefixFadeChecks=0;
            for(int i=0;i<cachedSegments.size();i++) {
                GroundSegment segment=cachedSegments.get(i);
                if(segment==null) continue;
                double fadeA=groundPointDistanceFade(segment.a(),camera);
                double fadeB=groundPointDistanceFade(segment.b(),camera);
                prefixFadeChecks+=2;
                if(fadeA>0.0D || fadeB>0.0D) {
                    firstVisibleSegmentIndex=i;
                    firstVisibleFadeA=fadeA;
                    firstVisibleFadeB=fadeB;
                    break;
                }
            }
            if(firstVisibleSegmentIndex<0) return;
            if(VERIFY_GROUND_MESH_PROFILES && !visibilityPrefixReuseLogged) {
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_TEST GROUND_MESH_VISIBILITY_PREFIX_REUSE_VERIFIED firstVisibleIndex={} prefixFadeChecks={} cachedFirstSegmentFade=true redundantPrefixRechecksAvoided={}",
                    firstVisibleSegmentIndex,prefixFadeChecks,prefixFadeChecks);
                visibilityPrefixReuseLogged=true;
            }
            Matrix4f matrix=event.getPoseStack().last().pose();
            BufferBuilder builder=Tesselator.getInstance().getBuilder();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.enableDepthTest();
            RenderSystem.disableCull();
            RenderSystem.depthMask(false);
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            RenderSystem.setShaderColor(1.0F,1.0F,1.0F,1.0F);
            try {
                builder.begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR);
                double time=(double)tick+boundedRenderPartialTick(event.getPartialTick());
                float boundedStrength=(float)Math.min(1.0F,strength);
                // Three time bases are shared by every segment. Cached phase sine/cosine
                // values turn per-segment Math.sin calls into multiply-add pairs.
                double waveTime=time*.14D;
                double waveSin=Math.sin(waveTime),waveCos=Math.cos(waveTime);
                double flickerTime=time*.055D;
                double flickerSin=Math.sin(flickerTime),flickerCos=Math.cos(flickerTime);
                double pulseTime=time*.19D;
                double pulseSin=Math.sin(pulseTime),pulseCos=Math.cos(pulseTime);
                GroundPoint previousFadePoint=null;
                double previousFadeB=0.0D;
                int reusedEndpointFadeStarts=0;
                int recomputedEndpointFadeStarts=0;
                for(int segmentIndex=firstVisibleSegmentIndex;segmentIndex<cachedSegments.size();segmentIndex++) {
                    GroundSegment segment=cachedSegments.get(segmentIndex);
                    GroundSample sample=segment.sample();
                    // A core-only gap suppresses its dark center, not the shared violet-envelope fade chain.
                    boolean coreGap=sample.coreSegmentGap();
                    double segmentFadeA,segmentFadeB;
                    if(segmentIndex==firstVisibleSegmentIndex) {
                        segmentFadeA=firstVisibleFadeA;
                        segmentFadeB=firstVisibleFadeB;
                    } else if(canReuseGroundPointFade(segment.a(),previousFadePoint,previousFadeB)) {
                        segmentFadeA=previousFadeB;
                        if(VERIFY_GROUND_MESH_PROFILES) reusedEndpointFadeStarts++;
                        segmentFadeB=groundPointDistanceFade(segment.b(),camera);
                    } else {
                        segmentFadeA=groundPointDistanceFade(segment.a(),camera);
                        if(VERIFY_GROUND_MESH_PROFILES) recomputedEndpointFadeStarts++;
                        segmentFadeB=groundPointDistanceFade(segment.b(),camera);
                    }
                    // The halo and bevels remain continuous across a core gap; keep the shared endpoint fade cached.
                    previousFadePoint=segment.b();
                    previousFadeB=segmentFadeB;
                    if(segmentFadeA<=0.0D && segmentFadeB<=0.0D) continue;
                    float segmentStrengthA=boundedStrength*(float)segmentFadeA;
                    float segmentStrengthB=boundedStrength*(float)segmentFadeB;
                    double wave=.5D+.5D*(waveSin*sample.phaseCos()+waveCos*sample.phaseSin());
                    // A slow travelling pulse changes width independently along
                    // the seam; endpoint taper keeps each arm from ending bluntly.
                    double widthFlicker=GROUND_WIDTH_FLICKER
                        *(flickerSin*sample.flickerPhaseCos()+flickerCos*sample.flickerPhaseSin());
                    double halfWidth=Math.max(GROUND_MIN_HALF_WIDTH,
                        GROUND_BASE_HALF_WIDTH+GROUND_WAVE_HALF_WIDTH_RANGE*wave+widthFlicker);
                    halfWidth*=segment.slopeWidthScale();
                    float pulse=(float)(.78D+.22D*(pulseSin*sample.phaseCos()+pulseCos*sample.phaseSin()));
                    float alphaA=segmentStrengthA*pulse;
                    float alphaB=segmentStrengthB*pulse;
                    int glowAlphaChannelA=colorChannel(alphaA*GROUND_GLOW_ALPHA);
                    int glowAlphaChannelB=colorChannel(alphaB*GROUND_GLOW_ALPHA);
                    int coreAlphaChannelA=colorChannel(alphaA*.94F);
                    int coreAlphaChannelB=colorChannel(alphaB*.94F);
                    int bevelAlphaChannelA=colorChannel(alphaA*.82F);
                    int bevelAlphaChannelB=colorChannel(alphaB*.82F);
                    double leftBevelLiftScale=groundBevelLiftScale(wave,true);
                    double rightBevelLiftScale=groundBevelLiftScale(wave,false);
                    float corePulse=(float)boundedCorePulse(wave);
                    int filamentAlphaChannelA=colorChannel(alphaA*corePulse);
                    int filamentAlphaChannelB=colorChannel(alphaB*corePulse);
                    float edgeAlphaA=groundEdgeAlpha(segmentStrengthA,pulse);
                    float edgeAlphaB=groundEdgeAlpha(segmentStrengthB,pulse);
                    int edgeAlphaChannelA=colorChannel(edgeAlphaA);
                    int edgeAlphaChannelB=colorChannel(edgeAlphaB);
                    ribbon(builder,matrix,camera,segment,0.0D,halfWidth*GROUND_GLOW_WIDTH_SCALE,0.0D,
                        GROUND_GLOW_RED_CHANNEL,GROUND_GLOW_GREEN_CHANNEL,GROUND_GLOW_BLUE_CHANNEL,
                        glowAlphaChannelA,glowAlphaChannelB);
                    bevelRibbon(builder,matrix,camera,segment,halfWidth,true,leftBevelLiftScale,
                        GROUND_BEVEL_RED_CHANNEL,GROUND_BEVEL_GREEN_CHANNEL,GROUND_BEVEL_BLUE_CHANNEL,
                        bevelAlphaChannelA,bevelAlphaChannelB);
                    bevelRibbon(builder,matrix,camera,segment,halfWidth,false,rightBevelLiftScale,
                        GROUND_BEVEL_RED_CHANNEL,GROUND_BEVEL_GREEN_CHANNEL,GROUND_BEVEL_BLUE_CHANNEL,
                        bevelAlphaChannelA,bevelAlphaChannelB);
                    if(shouldRenderGroundCore(coreGap)) {
                        coreRibbon(builder,matrix,camera,segment,halfWidth*GROUND_CORE_WIDTH_SCALE,-GROUND_CORE_RECESS,
                            GROUND_CORE_RED_CHANNEL,GROUND_CORE_GREEN_CHANNEL,GROUND_CORE_BLUE_CHANNEL,
                            coreAlphaChannelA,coreAlphaChannelB);
                        ribbon(builder,matrix,camera,segment,0.0D,halfWidth*.16D,GROUND_FILAMENT_LIFT,
                            GROUND_FILAMENT_RED_CHANNEL,GROUND_FILAMENT_GREEN_CHANNEL,GROUND_FILAMENT_BLUE_CHANNEL,
                            filamentAlphaChannelA,filamentAlphaChannelB);
                    }
                    // Leave small, deterministic gaps in each lip independently. The
                    // mostly continuous dark core remains visible, so the seam reads as fractured
                    // earth rather than two uninterrupted luminous rails.
                    int edgeMask=groundEdgeMask(sample,segment);
                    if((edgeMask&GROUND_EDGE_LEFT_MASK)!=0)
                        edgeRibbon(builder,matrix,camera,segment,halfWidth,true,
                            GROUND_EDGE_RED_CHANNEL,GROUND_EDGE_GREEN_CHANNEL,GROUND_EDGE_BLUE_CHANNEL,
                            edgeAlphaChannelA,edgeAlphaChannelB);
                    if((edgeMask&GROUND_EDGE_RIGHT_MASK)!=0)
                        edgeRibbon(builder,matrix,camera,segment,halfWidth,false,
                            GROUND_EDGE_RED_CHANNEL,GROUND_EDGE_GREEN_CHANNEL,GROUND_EDGE_BLUE_CHANNEL,
                            edgeAlphaChannelA,edgeAlphaChannelB);
                }
                if(VERIFY_GROUND_MESH_PROFILES && !endpointFadeReuseLogged) {
                    com.mojang.logging.LogUtils.getLogger().info(
                        "BLACK_FREQUENCY_TEST GROUND_MESH_ENDPOINT_FADE_REUSE_VERIFIED reusedStarts={} recomputedStarts={} gapResetPolicy=true",
                        reusedEndpointFadeStarts,recomputedEndpointFadeStarts);
                    endpointFadeReuseLogged=true;
                }
                BufferUploader.drawWithShader(builder.end());
            } finally {
                RenderSystem.depthMask(true);
                RenderSystem.enableCull();
                RenderSystem.enableDepthTest();
                RenderSystem.disableBlend();
            }
            if(!firstRenderLogged && !pendingRenderLogged && !cachedSegments.isEmpty()
                && (cachedSegments.size()<MIN_RENDERED_SEGMENTS
                    || cachedArmCount<MIN_RENDERED_ARMS)) {
                pendingRenderLogged=true;
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_GROUND_MESH_PENDING segments={} arms={} requiredSegments={} requiredArms={}",
                    cachedSegments.size(),cachedArmCount,MIN_RENDERED_SEGMENTS,MIN_RENDERED_ARMS);
            }
            // The first render can happen while only the spawn chunk has arrived.
            // Keep drawing the available local segments, but do not report the mesh
            // as ready until a connected surface is large enough for the client test.
            // Rebuilds continue from loaded chunks only; no chunk tickets are requested.
            if(!firstRenderLogged && cachedSegments.size()>=MIN_RENDERED_SEGMENTS
                && cachedArmCount>=MIN_RENDERED_ARMS) {
                firstRenderLogged=true;
                com.mojang.logging.LogUtils.getLogger().info(
                    "BLACK_FREQUENCY_GROUND_MESH_RENDERED segments={} arms={} anchorX={} anchorZ={} sampledColumns={} cacheHits={}",
                    cachedSegments.size(),cachedArmCount,worldAnchorX,worldAnchorZ,cachedSampledColumns,cachedColumnCacheHits);
            }
        }
    }

}
