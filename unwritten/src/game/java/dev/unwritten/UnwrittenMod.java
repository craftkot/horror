package dev.unwritten;

import java.util.*;
import java.nio.file.Path;
import java.io.IOException;
import com.mojang.logging.LogUtils;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.event.entity.living.AnimalTameEvent;
import net.neoforged.neoforge.event.entity.player.BonemealEvent;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@Mod("unwritten")
public final class UnwrittenMod {
    private Path stateDirectory;
    private final Map<UUID, PlayerStateStore.State> sessions = new HashMap<>();
    private int ticks;
    private final Apparitions apparitions = new Apparitions();
    private final LocalAnomalies anomalies = new LocalAnomalies();
    private final ExpandedReferenceEvents referenceEvents = new ExpandedReferenceEvents();
    private final OreEncounter ores = new OreEncounter();
    private final ChaseEncounter chases = new ChaseEncounter();
    private final MimicEncounter mimics = new MimicEncounter();
    private final StoryChunkTickets storyTickets = new StoryChunkTickets();
    private final DimensionReturnManager returns = new DimensionReturnManager(this::session,this::save,storyTickets);
    private final DimensionTravelManager dimensions = new DimensionTravelManager(returns,storyTickets);
    private final NarrativeEvents narrative = new NarrativeEvents(dimensions);
    private final ShrineTrials shrineTrials = new ShrineTrials(returns,this::session,this::save);
    private final StoryEpilogue epilogue = new StoryEpilogue(this::session,this::save);
    private final LandmarkLore landmarkLore = new LandmarkLore(this::session,this::save);
    private final MemoryHaunts memoryHaunts = new MemoryHaunts();
    private final PresenceSequences presenceSequences = new PresenceSequences();
    private final CoopHaunts coop = new CoopHaunts();
    private final TimeAnomalies timeAnomalies = new TimeAnomalies();
    private final SocialAnomalies social = new SocialAnomalies();
    private static final TagKey<Block> ORES=TagKey.create(Registries.BLOCK,Identifier.fromNamespaceAndPath("c","ores"));
    public UnwrittenMod(net.neoforged.bus.api.IEventBus modBus, ModContainer modContainer) {
        boolean hasTestFramework=ModList.get().isLoaded("testframework");
        if(hasTestFramework)GameTestBootstrap.init(modBus,modContainer);
        boolean storyIntegration=!net.neoforged.fml.loading.FMLEnvironment.isProduction()
            &&hasTestFramework&&Boolean.getBoolean("unwritten.storyIntegrationTest");
        boolean clientWorldSmoke=!net.neoforged.fml.loading.FMLEnvironment.isProduction()
            &&Boolean.getBoolean("unwritten.clientWorldSmokeServer");
        if(storyIntegration||clientWorldSmoke){
            NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.RegisterCommandsEvent event) ->
                DedicatedStoryIntegration.register(event,returns,dimensions,shrineTrials,landmarkLore,epilogue,chases,coop,social,mimics,this::session));
            if(storyIntegration)LogUtils.getLogger().info("Unwritten: dedicated story integration command enabled.");
            if(clientWorldSmoke)LogUtils.getLogger().info("Unwritten: client-world smoke commands enabled.");
        }
        if(!hasTestFramework)LogUtils.getLogger().info("Unwritten: test framework absent; normal gameplay mode.");
        WorldgenFeatureRegistry.register(modBus);
        StalkerEntityRegistry.register(modBus);
        StorySounds.register(modBus);
        modBus.addListener(SocialPayload::register);
        modBus.addListener(TabPayload::register);
        modBus.addListener(SkinPayload::register);
        modBus.addListener(FriendAliasRequestPayload::register);
        modBus.addListener(MicPackets::register);
        modBus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1").playToServer(
            FriendAliasPayload.TYPE,FriendAliasPayload.CODEC,(payload,context) ->
                context.enqueueWork(() -> {
                    if(context.player() instanceof ServerPlayer viewer)
                        social.acceptFriendAlias(viewer,payload.requestId(),payload.name(),
                            viewer.level().getServer().getPlayerList().getPlayers());
                }).exceptionally(error -> {
                    LogUtils.getLogger().warn("Unwritten: rejected Essential friend alias response",error);
                    return null;
                })));
        NeoForge.EVENT_BUS.addListener(returns::registerCommands);
        NeoForge.EVENT_BUS.addListener(dimensions::registerCommands);
        NeoForge.EVENT_BUS.addListener(this::registerReferenceCommands);
        NeoForge.EVENT_BUS.addListener(StructurePlacementJournal::onServerStarted);
        NeoForge.EVENT_BUS.addListener(dimensions::onServerStarted);
        NeoForge.EVENT_BUS.addListener(dimensions::onLogout);
        NeoForge.EVENT_BUS.addListener(narrative::onLogout);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,shrineTrials::onInteract);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,landmarkLore::onInteract);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,returns::onTravel);
        NeoForge.EVENT_BUS.addListener(returns::onChangedDimension);
        NeoForge.EVENT_BUS.addListener(returns::onLogin);
        NeoForge.EVENT_BUS.addListener(returns::onClone);
        NeoForge.EVENT_BUS.addListener(returns::onRespawn);
        NeoForge.EVENT_BUS.addListener(returns::onLogout);
        NeoForge.EVENT_BUS.addListener(this::logout);
        NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener(this::stop);
        NeoForge.EVENT_BUS.addListener(this::stopping);
        NeoForge.EVENT_BUS.addListener(this::tame);
        NeoForge.EVENT_BUS.addListener(this::bonemeal);
        NeoForge.EVENT_BUS.addListener(this::sleep);
        NeoForge.EVENT_BUS.addListener(this::trample);
        NeoForge.EVENT_BUS.addListener(this::explosion);
        NeoForge.EVENT_BUS.addListener(chases::onJoin);
        NeoForge.EVENT_BUS.addListener(chases::onTarget);
        NeoForge.EVENT_BUS.addListener(chases::onDrops);
        NeoForge.EVENT_BUS.addListener(chases::onDamage);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,this::oreBreak);
    }
    private void stop(ServerStoppedEvent event) { returns.clear(); dimensions.clear(); sessions.clear(); apparitions.clear(); anomalies.clear(); referenceEvents.clear(); ores.clear(); chases.clear(); mimics.clear(); narrative.clear(); shrineTrials.clear(); epilogue.clear(); memoryHaunts.clear(); presenceSequences.clear(); coop.clear(); timeAnomalies.clear(); social.clear(); MicServer.clear(); ticks=0; stateDirectory=null; }
    private void stopping(ServerStoppingEvent event) { returns.clear(); dimensions.clear(); sessions.forEach(this::save); apparitions.restoreAll(); anomalies.restoreAll(); referenceEvents.restoreAll(); ores.restoreAll(); mimics.restoreAll(); memoryHaunts.restoreAll(); chases.clear(); timeAnomalies.restoreAll(); social.restoreAll(); }
    private void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if(event.getEntity() instanceof ServerPlayer player){
            MicServer.forget(player.getUUID());
            var state=sessions.remove(player.getUUID());
            if(state!=null)save(player.getUUID(),state);
        }
    }
    private void save(UUID id, PlayerStateStore.State state) {
        if(stateDirectory==null)return;
        try { PlayerStateStore.save(stateDirectory,id,state); }
        catch(IOException ex){LogUtils.getLogger().warn("Unwritten: could not save state for {}",id,ex);}
    }
    private PlayerStateStore.State session(ServerPlayer p) {
        if(stateDirectory==null)stateDirectory=p.level().getServer().getWorldPath(LevelResource.ROOT).resolve("unwritten");
        return sessions.computeIfAbsent(p.getUUID(),id->{
            long seed=id.getMostSignificantBits() ^ System.nanoTime();
            try{return PlayerStateStore.load(stateDirectory,id,seed);}
            catch(IOException ex){LogUtils.getLogger().warn("Unwritten: could not read state for {}",id,ex);return PlayerStateStore.fresh(seed);}
        });
    }
    private boolean eligible(ServerPlayer p){return stateDirectory!=null&&!p.isCreative()&&!p.isSpectator();}
    private void tame(AnimalTameEvent event){
        if(!event.isCanceled()&&event.getTamer() instanceof ServerPlayer p&&eligible(p))session(p).director().tame();
    }
    private void bonemeal(BonemealEvent event){
        if(!event.isCanceled()&&event.isValidBonemealTarget()&&event.getPlayer() instanceof ServerPlayer p&&eligible(p))session(p).director().bonemeal();
    }
    private void sleep(CanPlayerSleepEvent event){
        var p=event.getEntity();
        if(!eligible(p)||event.getProblem()!=null)return;
        var s=session(p);var pos=event.getPos();
        s.history().rememberBed(new PlayerHistory.Bed(p.level().dimension().identifier().toString(),pos.getX(),pos.getY(),pos.getZ()));
        switch(s.director().sleep(apparitions.hasWatcher(p)||chases.hasChase(p)||mimics.active(p))){
            case GUILT -> {event.setProblem(Player.BedSleepingProblem.OTHER_PROBLEM);p.sendSystemMessage(Component.translatable("event.unwritten.sleep.guilt"));}
            case WATCHED -> {event.setProblem(Player.BedSleepingProblem.OTHER_PROBLEM);p.sendSystemMessage(Component.translatable("event.unwritten.sleep.watched"));}
            case CALL -> {p.sendSystemMessage(Component.translatable("event.unwritten.sleep.call"));narrative.help(p,s.director());}
            case ALLOW -> {}
        }
    }
    private void trample(BlockEvent.FarmlandTrampleEvent event){
        if(!event.isCanceled()&&event.getEntity() instanceof ServerPlayer p&&eligible(p))session(p).director().trample();
    }
    private void explosion(ExplosionEvent.Detonate event){
        if(event.getExplosion().getIndirectSourceEntity() instanceof ServerPlayer p&&eligible(p))session(p).director().explosion();
    }
    private void oreBreak(BreakBlockEvent event){
        if(event.isCanceled()||!(event.getPlayer() instanceof ServerPlayer p)||!eligible(p)||!p.isAlive())return;
        if(!event.getState().is(ORES)||chases.hasChase(p)||mimics.active(p))return;
        if(OrePolicy.triggers(session(p).director().nullPresent(),true,p.getRandom().nextDouble()))
            ores.queue(p,event.getPos(),event.getState());
    }
    private void tick(ServerTickEvent.Post event) {
        ++ticks;
        if(stateDirectory==null)stateDirectory=event.getServer().getWorldPath(LevelResource.ROOT).resolve("unwritten");
        returns.tick(event.getServer());
        dimensions.tick(event.getServer());
        MicServer.tick(event.getServer().getPlayerList().getPlayers(),chases);
        chases.tick(event.getServer().getPlayerList().getPlayers());
        mimics.tick(event.getServer().getPlayerList().getPlayers(),chases);
        narrative.tick(event.getServer().getPlayerList().getPlayers(),apparitions,chases,mimics);
        shrineTrials.tick(event.getServer().getPlayerList().getPlayers(),apparitions,chases,mimics);
        timeAnomalies.tick(event.getServer().getPlayerList().getPlayers());
        social.tick(event.getServer().getPlayerList().getPlayers(),mimics,chases,apparitions);
        apparitions.tick(event.getServer().getPlayerList().getPlayers(),chases);
        anomalies.tick(event.getServer().getPlayerList().getPlayers(),this::directThreat);
        referenceEvents.tick(event.getServer().getPlayerList().getPlayers());
        ores.tick(event.getServer().getPlayerList().getPlayers(),apparitions);
        presenceSequences.tick(event.getServer().getPlayerList().getPlayers(),this::directThreat,apparitions);
        memoryHaunts.tick(event.getServer().getPlayerList().getPlayers(),p->directThreat(p)||presenceSequences.busy(p));
        epilogue.tick(event.getServer().getPlayerList().getPlayers(),p->directThreat(p)||anomalies.busy(p)||presenceSequences.busy(p)||memoryHaunts.busy(p));
        coop.tick(event.getServer().getPlayerList().getPlayers(),this::coopBlocked,mimics);
        // Only the isolated dev smoke fixture drives encounters explicitly.
        if(!net.neoforged.fml.loading.FMLEnvironment.isProduction()
            &&Boolean.getBoolean("unwritten.clientWorldSmokeServer"))return;
        if (ticks % 20 != 0) return;
        var players = event.getServer().getPlayerList().getPlayers();
        int playerCount=(int)players.stream().filter(p->p.isAlive()&&!p.isSpectator()&&!p.isCreative()).count();
        int horrorSpeed=playerCount==2?1:2;
        var online = new HashSet<UUID>();
        for (ServerPlayer p : players) {
            online.add(p.getUUID());
            if (!p.isAlive() || p.isSpectator() || p.isCreative()) continue;
            var session = session(p);
            var pos = p.blockPosition();
            var level = p.level();
            session.history().observe(PlayerHistory.Area.at(level.dimension().identifier().toString(),pos.getX(),pos.getZ()));
            boolean dark = level.getMaxLocalRawBrightness(pos) < 7;
            boolean underground = pos.getY() < 50 && !level.canSeeSky(pos);
            boolean alone = players.stream().noneMatch(other -> other != p && other.isAlive() && !other.isSpectator() && !other.isCreative() && other.level() == level && other.distanceToSqr(p) < 1024);
            boolean safe = !dark && session.history().dwell() > 20;
            if(!epilogue.busy(p)&&!chases.hasChase(p)&&!mimics.active(p)&&!social.busy(p)&&!apparitions.hasWatcher(p))narrative.discoverRitual(p,session.director());
            String dimensionId=level.dimension().identifier().toString();
            HorrorDirector.Environment environment=switch(dimensionId){
                case "minecraft:overworld" -> HorrorDirector.Environment.OVERWORLD;
                case "unwritten:help" -> HorrorDirector.Environment.HELP;
                case "unwritten:sacrifice" -> HorrorDirector.Environment.SACRIFICE;
                default -> HorrorDirector.Environment.OTHER;
            };
            var obs = new HorrorDirector.Observation(dark,alone,underground,safe,0,environment);
            memoryHaunts.observe(p,session.history(),horrorSpeed);
            epilogue.start(p,safe&&!coop.busy(p)&&!directThreat(p)&&!anomalies.busy(p)&&!presenceSequences.busy(p)&&!memoryHaunts.busy(p));
            MicServer.observe(p,underground,coop.busy(p)||coopBlocked(p),horrorSpeed);
            coop.observe(p,players,this::coopBlocked);
            var decision=session.director().tick(obs,!coop.busy(p)&&!epilogue.busy(p)&&!directThreat(p)&&!anomalies.busy(p)&&!presenceSequences.busy(p)&&!memoryHaunts.busy(p),playerCount);
            if(decision.isPresent())play(p,decision.orElseThrow());
            else memoryHaunts.maybeStart(p,session.history(),session.director().pressure(),alone,coop.busy(p)||epilogue.busy(p)||directThreat(p)||anomalies.busy(p)||presenceSequences.busy(p),horrorSpeed);
        }
        var it=sessions.entrySet().iterator();
        while(it.hasNext()){
            var entry=it.next();
            if(!online.contains(entry.getKey())){save(entry.getKey(),entry.getValue());it.remove();}
            else if(ticks%1200==0)save(entry.getKey(),entry.getValue());
        }
    }
    private boolean directThreat(ServerPlayer p){
        return referenceEvents.busy(p)||MicServer.busy(p)||chases.hasChase(p)||mimics.active(p)||narrative.busy(p)||shrineTrials.busy(p)||social.busy(p)||apparitions.hasWatcher(p);
    }
    private boolean coopBlocked(ServerPlayer p){return directThreat(p)||epilogue.busy(p)||anomalies.busy(p)||presenceSequences.busy(p)||memoryHaunts.busy(p);}
    private void registerReferenceCommands(net.neoforged.neoforge.event.RegisterCommandsEvent event) {
        var root=net.minecraft.commands.Commands.literal("unwritten");
        root.then(net.minecraft.commands.Commands.literal("status").executes(ctx->{
            if(!(ctx.getSource().getEntity() instanceof ServerPlayer p))return 0;
            var d=session(p).director();
            ctx.getSource().sendSuccess(()->Component.translatable("event.unwritten.status",d.pressure(),d.karma(),Math.min(5,1+d.pressure()/200)),false);
            return 1;
        }));
        var force=net.minecraft.commands.Commands.literal("reference").requires(net.minecraft.commands.Commands.hasPermission(net.minecraft.commands.Commands.LEVEL_ADMINS));
        for(var kind:ReferenceEventPolicy.all())force.then(net.minecraft.commands.Commands.literal(kind.name().toLowerCase(java.util.Locale.ROOT)).executes(ctx->{
            if(!(ctx.getSource().getEntity() instanceof ServerPlayer p)||!p.isAlive()||p.isCreative()||p.isSpectator()||coopBlocked(p))return 0;
            return referenceEvents.start(p,kind)?1:0;
        }));
        root.then(force);event.getDispatcher().register(root);
    }
    private void play(ServerPlayer p, HorrorDirector.Decision decision) {
        switch(decision.event()) {
            case PHANTOM_DISC_11, PHANTOM_DISC_13, HEARTBEAT, GLITCH_ERROR, BEHIND_TITLE, NULL_LINE, HELP_FRAME, OBFUSCATED_CHAT, CURIOUS_INTEGRITY, UNEXPECTED_DISC, HUNGER, LEAVE_EFFECT, SUDDEN_FIRE, FALSE_LIGHTNING, FLOATING_BEDROCK, PHANTOM_WATER, PHANTOM_LAVA, GHOST_BLOCKS, FALSE_HOLE, FALSE_CHUNK, GOD_REWARD, GOD_WARNING, PSST, CAVE_WHISPER, RUN_TITLE, KEEP_PLAYING, RESET_ROTATION, MADNESS_TURN, UNEXPECTED_STICK, EXPERIENCE_GLITCH, UNSEEN_DAMAGE, EYES, NULL_PARTICLES, RANDOM_SONG, PHANTOM_NETHERRACK, PHANTOM_REDSTONE, FALSE_RAIN, COORDINATE_CLUE, FAKE_REJOIN, GIFT -> referenceEvents.start(p,decision.event());
            case FOOTSTEPS -> Apparitions.soundBehind(p, SoundEvents.GRASS_STEP, 0.65f, 0.85f);
            case ECHO -> Apparitions.soundBehind(p, SoundEvents.AMBIENT_CAVE.value(), 0.45f, 0.75f);
            case DISTANT_SILHOUETTE -> apparitions.show(p,false);
            case FALSE_PRESENCE -> {
                var director=session(p).director();
                if(director.mineReady()&&!apparitions.hasWatcher(p)&&MineEncounter.nearMine(p)&&MinePolicy.roll(p.getRandom().nextDouble())){
                    if(apparitions.show(p,true,true)){director.mineStarted();break;}
                }
                Apparitions.soundBehind(p,SoundEvents.GRASS_STEP,0.9f,0.95f); apparitions.show(p,true);
            }
            case LOCAL_ANOMALY -> { if(!ReferenceEvents.markBase(p,session(p).history()))anomalies.show(p); }
            case BREATH -> Apparitions.soundBehind(p,SoundEvents.PLAYER_BREATH,1.0f,0.5f);
            case DOOR -> ReferenceEvents.toggleDoor(p);
            case TEXT -> p.sendSystemMessage(Component.translatable("event.unwritten.presence."+p.getRandom().nextInt(8)).withStyle(ChatFormatting.GRAY));
            case PHANTOM_GATE -> anomalies.show(p,VisualAnomalyPolicy.Kind.GATE);
            case FALSE_BARRICADE -> anomalies.show(p,VisualAnomalyPolicy.Kind.BARRICADE);
            case KNOCK -> presenceSequences.start(p,PresenceSequencePolicy.Kind.KNOCK);
            case FALSE_MINING -> presenceSequences.start(p,PresenceSequencePolicy.Kind.FALSE_MINING);
            case BEHIND -> presenceSequences.start(p,PresenceSequencePolicy.Kind.BEHIND);
            case HELP_CALL -> presenceSequences.start(p,PresenceSequencePolicy.Kind.HELP_CALL);
            case SACRIFICE_PROCESSION -> presenceSequences.start(p,PresenceSequencePolicy.Kind.SACRIFICE_PROCESSION);
            case NULL_ECHO -> presenceSequences.start(p,PresenceSequencePolicy.Kind.NULL_ECHO);
            case COOP_WITNESS -> coop.start(p,p.level().getServer().getPlayerList().getPlayers(),this::coopBlocked,decision.stage()>=4);
            case SACRIFICE -> {
                var director=session(p).director();
                if(director.ritualSite().isEmpty())RitualStructures.trySacrifice(p).ifPresent(pos->{
                    director.rememberRitual(new HorrorDirector.RitualSite(pos.getX(),pos.getY(),pos.getZ()));
                    p.sendSystemMessage(Component.translatable("event.unwritten.ritual.location",pos.getX(),pos.getY(),pos.getZ()).withStyle(ChatFormatting.GRAY));
                });
            }
            case FALSE_JOIN -> social.join(p,p.level().getServer().getPlayerList().getPlayers());
            case FALSE_LEAVE -> social.hideReal(p,p.level().getServer().getPlayerList().getPlayers());
            case FALSE_KICK -> { if(!apparitions.hasWatcher(p)&&!social.busy(p))net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p,SocialPayload.INSTANCE); }
            case FREEZE_SKY -> timeAnomalies.start(p,true);
            case FALSE_TIME -> timeAnomalies.start(p,false);
            case NULL_TITLE -> NarrativeEvents.title(p);
            case COORDS -> narrative.coords(p);
            case MIMIC -> { if(!apparitions.hasWatcher(p))mimics.start(p); }
            case NULL_NEAR -> {
                var effect=BuiltInRegistries.MOB_EFFECT.getOrThrow(ResourceKey.create(Registries.MOB_EFFECT,Identifier.withDefaultNamespace("blindness")));
                if(!p.hasEffect(effect))p.addEffect(new MobEffectInstance(effect,120,0,false,false));
                Apparitions.soundBehind(p,SoundEvents.AMBIENT_CAVE.value(),0.8f,0.6f);
            }
            case NULL_WHISPER -> {
                int variant=p.getRandom().nextInt(3);
                p.sendSystemMessage(Component.translatable("commands.message.display.incoming",
                    Component.literal("Null"),Component.translatable("event.unwritten.null."+variant)).withStyle(ChatFormatting.GRAY,ChatFormatting.ITALIC));
            }
        }
    }
}
