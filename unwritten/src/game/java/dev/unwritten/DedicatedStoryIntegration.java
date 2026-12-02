package dev.unwritten;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.logging.LogUtils;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.jspecify.annotations.Nullable;

/**
 * Opt-in development-only integration test using actual ServerPlayer instances
 * on a normal dedicated server. The memory connection follows NeoForge's
 * ExtendedGameTestHelper pattern; no external client or account is required.
 */
final class DedicatedStoryIntegration {
    private record DeathRecoveryFixture(MinecraftServer server,DimensionReturnManager returns,List<Connected> live,
                                        ServerPlayer help,ServerPlayer sacrifice,ServerPlayer vanilla,
                                        PlayerHistory.ReturnAnchor helpAnchor,PlayerHistory.ReturnAnchor sacrificeAnchor,
                                        PlayerHistory.ReturnAnchor vanillaAnchor,
                                        Function<ServerPlayer,PlayerStateStore.State> state){}
    private static DeathRecoveryFixture pendingDeathRecovery;
    static void register(RegisterCommandsEvent event, DimensionReturnManager returns,
                         DimensionTravelManager travel, ShrineTrials trials, LandmarkLore lore, StoryEpilogue epilogue, ChaseEncounter chases, CoopHaunts coop, SocialAnomalies social, MimicEncounter mimics,
                         Function<ServerPlayer,PlayerStateStore.State> state) {
        event.getDispatcher().register(Commands.literal("unwritten_ci_roundtrip")
            .requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
            .executes(ctx -> {
                run(ctx.getSource().getServer(), returns, travel, trials, lore, epilogue, chases, state);
                ctx.getSource().sendSuccess(() -> Component.literal("UNWRITTEN_STORY_ROUNDTRIP_OK"), false);
                return 1;
            }));
        event.getDispatcher().register(Commands.literal("unwritten_ci_follow")
            .requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
            .executes(ctx -> {
                companionTravel(ctx.getSource().getServer(),returns,travel,state);
                return 1;
            }));
        event.getDispatcher().register(Commands.literal("unwritten_ci_recovery")
            .requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
            .executes(ctx -> {
                reconnectRecovery(ctx.getSource().getServer(),returns,travel,state);
                return 1;
            }));
        event.getDispatcher().register(Commands.literal("unwritten_ci_death_verify")
            .requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
            .executes(ctx -> {
                var fixture=pendingDeathRecovery;
                check(fixture!=null,"Story-death recovery fixture must be pending verification");
                var helpPlayer=fixture.help();
                var helpAnchor=fixture.state().apply(helpPlayer).history().returnAnchor().orElse(null);
                String helpDiag="alive="+helpPlayer.isAlive()+", removed="+helpPlayer.isRemoved()
                    +", registered="+(fixture.server().getPlayerList().getPlayer(helpPlayer.getUUID())==helpPlayer)
                    +", pendingRecovery="+fixture.returns().hasPendingRecovery(helpPlayer.getUUID())
                    +", pendingReturn="+fixture.returns().hasPendingReturn(helpPlayer.getUUID())
                    +", grace="+fixture.returns().hasRespawnArrivalGrace(helpPlayer.getUUID())
                    +", anchor="+helpAnchor+", position="+helpPlayer.position();
                LogUtils.getLogger().info("UNWRITTEN_DEATH_DIAG: {}",helpDiag);
                check(!fixture.returns().hasPendingRecovery(helpPlayer.getUUID())
                    &&!fixture.returns().hasPendingReturn(helpPlayer.getUUID())
                    &&!fixture.returns().hasRespawnArrivalGrace(helpPlayer.getUUID()),
                    "Help death recovery did not settle: "+helpDiag);
                verifyReturn(fixture.help(),fixture.helpAnchor(),fixture.state());
                verifyReturn(fixture.sacrifice(),fixture.sacrificeAnchor(),fixture.state());
                check(!fixture.returns().hasPendingRecovery(fixture.help().getUUID())
                    &&!fixture.returns().hasPendingRecovery(fixture.sacrifice().getUUID()),
                    "Story-death recovery queue must be empty after successful return");
                check(fixture.vanilla().level()==fixture.server().overworld(),
                    "A death outside a story dimension must not redirect to an unrelated anchor");
                check(fixture.state().apply(fixture.vanilla()).history().returnAnchor()
                    .filter(fixture.vanillaAnchor()::equals).isPresent(),
                    "Unrelated anchor must remain untouched after vanilla death");
                storyDeathReconnectRecovery(fixture.server(),fixture.returns(),travel,fixture.state());
                String marker="UNWRITTEN_DEATH_RECOVERY_OK: real kill/respawn events, independent story origins, vanilla-death isolation";
                LogUtils.getLogger().info(marker);
                ctx.getSource().sendSuccess(()->Component.literal(marker),false);
                for(var connected:fixture.live())disconnectNow(fixture.server(),connected);
                pendingDeathRecovery=null;
                return 1;
            }));
        event.getDispatcher().register(Commands.literal("unwritten_ci_real_coop")
            .requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
            .then(Commands.argument("viewer",EntityArgument.player())
                .executes(ctx -> {
                    var viewer=EntityArgument.getPlayer(ctx,"viewer");
                    var online=ctx.getSource().getServer().getPlayerList().getPlayers();
                    check(viewer.getGameProfile().name().equals("UnwrittenCI"),"Co-op fixture must select UnwrittenCI");
                    var partner=online.stream().filter(p->p.getGameProfile().name().equals("UnwrittenCI2")).findFirst().orElse(null);
                    check(partner!=null,"Second real client must be connected");
                    check(coop.start(viewer,List.of(viewer,partner),p->false),"Real-client co-op sequence must start");
                    check(coop.busy(viewer)&&coop.busy(partner),"Both real clients must own the same co-op sequence");
                    String marker="UNWRITTEN_REAL_COOP_OK: "+viewer.getGameProfile().name()+" and "+partner.getGameProfile().name();
                    LogUtils.getLogger().info(marker);
                    ctx.getSource().sendSuccess(()->Component.literal(marker),false);
                    return 1;
                })));
        // Only the isolated graphical-client test enables these commands.
        if(Boolean.getBoolean("unwritten.clientWorldSmokeServer")){
            event.getDispatcher().register(Commands.literal("unwritten_ci_social_join")
                .requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
                .then(Commands.argument("viewer",EntityArgument.player()).executes(ctx->{
                    var viewer=EntityArgument.getPlayer(ctx,"viewer");
                    check(!social.busy(viewer)&&!mimics.active(viewer),"Social fixture must start clean");
                    social.join(viewer,ctx.getSource().getServer().getPlayerList().getPlayers());
                    check(social.busy(viewer),"Synthetic join must start");
                    ctx.getSource().sendSuccess(()->Component.literal("UNWRITTEN_CI_SOCIAL_JOIN"),false);
                    return 1;
                })));
            event.getDispatcher().register(Commands.literal("unwritten_ci_social_hide")
                .requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
                .then(Commands.argument("viewer",EntityArgument.player()).executes(ctx->{
                    var viewer=EntityArgument.getPlayer(ctx,"viewer");
                    check(!social.busy(viewer)&&!mimics.active(viewer),"Departure fixture must start clean");
                    social.hideReal(viewer,ctx.getSource().getServer().getPlayerList().getPlayers());
                    check(social.busy(viewer),"Distant real departure must start");
                    ctx.getSource().sendSuccess(()->Component.literal("UNWRITTEN_CI_SOCIAL_HIDE"),false);
                    return 1;
                })));
            event.getDispatcher().register(Commands.literal("unwritten_ci_social_clear")
                .requires(Commands.hasPermission(Commands.LEVEL_ADMINS)).executes(ctx->{
                    mimics.restoreAll();social.restoreAll();chases.clear();
                    ctx.getSource().sendSuccess(()->Component.literal("UNWRITTEN_CI_SOCIAL_CLEAR"),false);
                    return 1;
                }));
        }
        event.getDispatcher().register(Commands.literal("unwritten_ci_jigsaws_prepare")
            .requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
            .executes(ctx -> {
                prepareJigsaw(ctx.getSource().getServer(),"help",300);
                prepareJigsaw(ctx.getSource().getServer(),"sacrifice",236);
                prepareRegisteredStructure(ctx.getSource().getServer(),"help");
                prepareRegisteredStructure(ctx.getSource().getServer(),"sacrifice");
                return 1;
            }));
        event.getDispatcher().register(Commands.literal("unwritten_ci_natural_verify")
            .requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
            .then(Commands.argument("x",IntegerArgumentType.integer(-29999900,29999900))
                .then(Commands.argument("z",IntegerArgumentType.integer(-29999900,29999900))
                    .executes(ctx -> {
                        var level=ctx.getSource().getLevel();
                        String dim=level.dimension().identifier().toString();
                        check(dim.equals("unwritten:help")||dim.equals("unwritten:sacrifice"),"Natural verification needs a story dimension");
                        int x=IntegerArgumentType.getInteger(ctx,"x"),z=IntegerArgumentType.getInteger(ctx,"z");
                        boolean help=dim.equals("unwritten:help");
                        for(int cx=(x-48)>>4;cx<=(x+48)>>4;cx++)
                            for(int cz=(z-48)>>4;cz<=(z+48)>>4;cz++)level.getChunk(cx,cz);
                        verifyJigsawAt(ctx.getSource().getServer(),help?"help":"sacrifice",-1,
                            help?Blocks.CHISELED_QUARTZ_BLOCK:Blocks.GILDED_BLACKSTONE,
                            help?Blocks.LODESTONE:Blocks.CHISELED_NETHER_BRICKS,x,z,true);
                        String result="UNWRITTEN_NATURAL_OK: "+(help?"help":"sacrifice")+" "+x+","+z;
                        LogUtils.getLogger().info(result);
                        ctx.getSource().sendSuccess(()->Component.literal(result),false);
                        return 1;
                    }))));
        event.getDispatcher().register(Commands.literal("unwritten_ci_structures_verify")
            .requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
            .executes(ctx -> {
                var server=ctx.getSource().getServer();
                BlockPos archive=verifyJigsawAt(server,"help",-1,Blocks.CHISELED_QUARTZ_BLOCK,Blocks.LODESTONE,320,320);
                BlockPos crypt=verifyJigsawAt(server,"sacrifice",-1,Blocks.GILDED_BLACKSTONE,Blocks.CHISELED_NETHER_BRICKS,320,320);
                archiveDiscoveries(server,lore,state,archive,crypt);
                LogUtils.getLogger().info("UNWRITTEN_WORLDGEN_STRUCTURES_OK: registered archive and crypt placed with connected annexes");
                return 1;
            }));
        event.getDispatcher().register(Commands.literal("unwritten_ci_jigsaws_verify")
            .requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
            .executes(ctx -> {
                verifyJigsaw(ctx.getSource().getServer(),"help",300,Blocks.CHISELED_QUARTZ_BLOCK,Blocks.LODESTONE);
                verifyJigsaw(ctx.getSource().getServer(),"sacrifice",236,Blocks.GILDED_BLACKSTONE,Blocks.CHISELED_NETHER_BRICKS);
                LogUtils.getLogger().info("UNWRITTEN_JIGSAWS_OK: both native connected main and annex templates");
                return 1;
            }));
    }
    private static ServerLevel storyLevel(MinecraftServer server,String name){
        var level=server.getLevel(ResourceKey.create(Registries.DIMENSION,Identifier.fromNamespaceAndPath("unwritten",name)));
        if(level==null)throw new IllegalStateException("Missing story dimension "+name);
        return level;
    }
    private static void prepareJigsaw(MinecraftServer server,String name,int y){
        var level=storyLevel(server,name);
        for(int x=5;x<=7;x++)for(int z=5;z<=7;z++)level.getChunk(x,z);
        // Only disposable CI worlds: eliminate existing high-altitude marker blocks.
        for(int x=84;x<=124;x++)for(int z=84;z<=124;z++)for(int dy=-2;dy<=5;dy++){
            BlockPos p=new BlockPos(x,y+dy,z);
            var state=level.getBlockState(p);
            if(state.is(Blocks.CHISELED_QUARTZ_BLOCK)||state.is(Blocks.LODESTONE)||state.is(Blocks.GILDED_BLACKSTONE)||state.is(Blocks.CHISELED_NETHER_BRICKS))
                level.setBlock(p,Blocks.AIR.defaultBlockState(),3);
        }
    }
    // Only the disposable CI world is touched. Natural structures may already
    // have generated inside the manual fixture; remove their marker blocks
    // before placing the command-driven specimen, not after.
    private static void prepareRegisteredStructure(MinecraftServer server,String name){
        var level=storyLevel(server,name);
        int radius=48,center=320;
        for(int cx=(center-radius)>>4;cx<=(center+radius)>>4;cx++)
            for(int cz=(center-radius)>>4;cz<=(center+radius)>>4;cz++)level.getChunk(cx,cz);
        var main=name.equals("help")?Blocks.CHISELED_QUARTZ_BLOCK:Blocks.GILDED_BLACKSTONE;
        var annex=name.equals("help")?Blocks.LODESTONE:Blocks.CHISELED_NETHER_BRICKS;
        var cursor=new BlockPos.MutableBlockPos();
        int removed=0;
        for(int x=center-radius;x<=center+radius;x++)for(int z=center-radius;z<=center+radius;z++)
            for(int y=level.getMinY();y<level.getMaxY();y++){
                cursor.set(x,y,z);
                var state=level.getBlockState(cursor);
                if(state.is(main)||state.is(annex)){level.setBlock(cursor,Blocks.AIR.defaultBlockState(),3);removed++;}
            }
        LogUtils.getLogger().info("Unwritten CI: cleared {} pre-existing {} marker blocks from registered-placement fixture",removed,name);
    }
    private static void verifyJigsaw(MinecraftServer server,String name,int y,net.minecraft.world.level.block.Block main,net.minecraft.world.level.block.Block annex){
        verifyJigsawAt(server,name,y,main,annex,104,104);
    }
    private static BlockPos verifyJigsawAt(MinecraftServer server,String name,int y,net.minecraft.world.level.block.Block main,net.minecraft.world.level.block.Block annex,int centerX,int centerZ){
        return verifyJigsawAt(server,name,y,main,annex,centerX,centerZ,false);
    }
    private static BlockPos verifyJigsawAt(MinecraftServer server,String name,int y,net.minecraft.world.level.block.Block main,net.minecraft.world.level.block.Block annex,int centerX,int centerZ,boolean natural){
        var level=storyLevel(server,name);
        var mainMarkers=new ArrayList<BlockPos>();var annexMarkers=new ArrayList<BlockPos>();
        int minY=y<0?level.getMinY():y-2;
        int maxY=y<0?level.getMaxY():y+5;
        int radius=natural||y<0?48:20;
        for(int x=centerX-radius;x<=centerX+radius;x++)for(int z=centerZ-radius;z<=centerZ+radius;z++)for(int scanY=minY;scanY<maxY;scanY++){
            BlockPos p=new BlockPos(x,scanY,z);
            var state=level.getBlockState(p);
            if(state.is(main))mainMarkers.add(p);
            if(state.is(annex))annexMarkers.add(p);
        }
        if(!natural)check(mainMarkers.size()==1&&annexMarkers.size()==1,"Both native jigsaw pieces must place exactly once in "+name+"; main="+mainMarkers+" annex="+annexMarkers);
        var floor=name.equals("help")?Blocks.POLISHED_DEEPSLATE:Blocks.POLISHED_BLACKSTONE_BRICKS;
        for(var a:mainMarkers)for(var b:annexMarkers){
            int dx=b.getX()-a.getX(),dz=b.getZ()-a.getZ();
            if(a.getY()!=b.getY()||!((Math.abs(dx)==7&&dz==0)||(Math.abs(dz)==7&&dx==0)))continue;
            if(!level.getBlockState(a.below()).is(floor)||!level.getBlockState(b.below()).is(floor))continue;
            int sx=Integer.signum(dx),sz=Integer.signum(dz);
            boolean open=true;
            for(int step=1;step<=6;step++){
                BlockPos door=a.offset(sx*step,0,sz*step);
                if(!level.getBlockState(door).isAir()||!level.getBlockState(door.above()).isAir()
                    ||!level.getBlockState(door.below()).isSolidRender()){open=false;break;}
            }
            if(open){
                check(LandmarkLore.recognizesArchive(level,b,name.equals("help")?PlayerHistory.Landmark.MEMORIAL:PlayerHistory.Landmark.GATE),"Generated annex must provide an archive clue");
                return b;
            }
        }
        throw new IllegalStateException("No connected walkable native jigsaw pair in "+name+" near "+centerX+","+centerZ+
            "; main="+mainMarkers.size()+" annex="+annexMarkers.size());
    }

    private static void archiveDiscoveries(MinecraftServer server,LandmarkLore lore,
                                           Function<ServerPlayer,PlayerStateStore.State> state,BlockPos archive,BlockPos crypt){
        var help=storyLevel(server,"help");var sacrifice=storyLevel(server,"sacrifice");
        var live=new ArrayList<Connected>();
        try{
            var a=connect(server,help,new GameProfile(UUID.randomUUID(),"uw-ci-archive"));live.add(a);
            var b=connect(server,sacrifice,new GameProfile(UUID.randomUUID(),"uw-ci-crypt"));live.add(b);
            var first=a.player();var second=b.player();
            check(first.level()==help&&second.level()==sacrifice,"archive players start in correct dimensions");
            position(first,archive.offset(1,0,0),0,0);
            position(second,crypt.offset(1,0,0),0,0);
            check(!LandmarkLore.recognizesArchive(help,archive,PlayerHistory.Landmark.GATE),"wrong-world clue rejected");
            check(!LandmarkLore.recognizesArchive(sacrifice,crypt,PlayerHistory.Landmark.MEMORIAL),"wrong-world archive rejected");
            BlockPos fake=archive.offset(0,8,0);
            var previous=help.getBlockState(fake);var previousFloor=help.getBlockState(fake.below());
            help.setBlock(fake,Blocks.LODESTONE.defaultBlockState(),3);
            help.setBlock(fake.below(),Blocks.POLISHED_DEEPSLATE.defaultBlockState(),3);
            try{check(!LandmarkLore.recognizesArchive(help,fake,PlayerHistory.Landmark.MEMORIAL),"lone marker is not a connected archive");}
            finally{help.setBlock(fake,previous,3);help.setBlock(fake.below(),previousFloor,3);}
            check(lore.discover(first,archive)&&lore.discover(first,archive),"archive clue is discovered once");
            check(lore.discover(second,crypt),"crypt clue discovered");
            check(state.apply(first).history().discovered(PlayerHistory.Landmark.MEMORIAL)
               &&!state.apply(first).history().discovered(PlayerHistory.Landmark.GATE),"archive gives only Help progress");
            check(state.apply(second).history().discovered(PlayerHistory.Landmark.GATE)
               &&!state.apply(second).history().discovered(PlayerHistory.Landmark.MEMORIAL),"crypt gives only Sacrifice progress");
            var directory=server.getWorldPath(LevelResource.ROOT).resolve("unwritten");
            try{
                check(PlayerStateStore.load(directory,first.getUUID(),1).history().discovered(PlayerHistory.Landmark.MEMORIAL),"archive clue saved");
                check(PlayerStateStore.load(directory,second.getUUID(),1).history().discovered(PlayerHistory.Landmark.GATE),"crypt clue saved");
            }catch(java.io.IOException e){throw new IllegalStateException(e);}
            LogUtils.getLogger().info("UNWRITTEN_ARCHIVE_LORE_OK: native connected annexes, independent saved clues");
        }finally{for(var connected:live)disconnectNow(server,connected);}
    }

    private static void run(MinecraftServer server, DimensionReturnManager returns,
                            DimensionTravelManager travel, ShrineTrials trials, LandmarkLore lore, StoryEpilogue epilogue, ChaseEncounter chases,
                            Function<ServerPlayer,PlayerStateStore.State> state) {
        ServerLevel overworld = server.overworld();
        ServerLevel nether = server.getLevel(Level.NETHER);
        ServerLevel help = server.getLevel(ResourceKey.create(Registries.DIMENSION,
                Identifier.fromNamespaceAndPath("unwritten","help")));
        ServerLevel sacrifice = server.getLevel(ResourceKey.create(Registries.DIMENSION,
                Identifier.fromNamespaceAndPath("unwritten","sacrifice")));
        check(nether!=null && help!=null && sacrifice!=null, "All real dimensions must be loaded");
        for (ServerLevel level : List.of(help,sacrifice)) {
            for (int x=-1; x<=0; x++) for (int z=-1; z<=0; z++) level.getChunk(x,z);
        }

        // Dedicated CI uses a disposable world. These fixtures never run in a normal installation.
        BlockPos firstOrigin = fixture(overworld);
        BlockPos secondOrigin = fixture(nether);
        List<ServerPlayer> players = new ArrayList<>();
        try {
            var first = connect(server,overworld,"unwritten-ci-a"); players.add(first);
            var second = connect(server,nether,"unwritten-ci-b"); players.add(second);
            // Connecting initially loads the normal spawn; place the second player in
            // the Nether explicitly if vanilla restored a different default dimension.
            if (second.level()!=nether) {
                check(second.teleportTo(nether,secondOrigin.getX()+.5,secondOrigin.getY(),
                    secondOrigin.getZ()+.5,java.util.Set.of(),-45f,15f,true),"Move second player to Nether");
            }
            if (first.level()!=overworld) {
                check(first.teleportTo(overworld,firstOrigin.getX()+.5,firstOrigin.getY(),
                    firstOrigin.getZ()+.5,java.util.Set.of(),37f,-12f,true),"Move first player to Overworld");
            }
            position(first,firstOrigin,37f,-12f);
            position(second,secondOrigin,-45f,15f);

            var firstAnchor = anchor(first);
            var secondAnchor = anchor(second);
            enter(travel,first,"help",help);
            check(state.apply(first).history().returnAnchor().filter(firstAnchor::equals).isPresent(),
                "Help entry captures exact Overworld origin");
            assertPersisted(server,first,firstAnchor);
            enter(travel,first,"sacrifice",sacrifice);
            check(state.apply(first).history().returnAnchor().filter(firstAnchor::equals).isPresent(),
                "Help to Sacrifice keeps first origin");
            enter(travel,second,"sacrifice",sacrifice);
            check(state.apply(second).history().returnAnchor().filter(secondAnchor::equals).isPresent(),
                "Second player captures independent Nether origin");
            assertPersisted(server,second,secondAnchor);
            check(!first.getBoundingBox().intersects(second.getBoundingBox()),"Story arrivals must not overlap");

            check(returns.requestReturn(second,false)>0 && second.level()==nether,
                "Second player returns to Nether");
            verifyReturn(second,secondAnchor,state);
            check(state.apply(first).history().returnAnchor().filter(firstAnchor::equals).isPresent(),
                "Second player's return must not consume first player's anchor");
            check(returns.requestReturn(first,false)>0 && first.level()==overworld,
                "First player returns to Overworld");
            verifyReturn(first,firstAnchor,state);
            LogUtils.getLogger().info("UNWRITTEN_STORY_ROUNDTRIP_OK: two server players, Help/Sacrifice, independent persisted origins, exact positions and rotations");

            // The same server now exercises the new optional shrine-based route home.
            enter(travel,first,"help",help);
            enter(travel,second,"sacrifice",sacrifice);
            BlockPos memorial=landmarkFixture(help,true);
            BlockPos gate=landmarkFixture(sacrifice,false);
            position(first,memorial.offset(0,0,1),0,0);
            position(second,gate.offset(0,0,1),0,0);
            var dimensionHaunts=new PresenceSequences();
            var dimensionGhosts=new Apparitions();
            var axis=new net.minecraft.world.phys.Vec3(0,0,1);
            var helpSource=net.minecraft.world.phys.Vec3.atBottomCenterOf(memorial.offset(0,0,4));
            var sacrificeSource=net.minecraft.world.phys.Vec3.atBottomCenterOf(gate.offset(0,0,4));
            check(!dimensionHaunts.startAt(first,PresenceSequencePolicy.Kind.SACRIFICE_PROCESSION,helpSource,axis),"wrong-world procession rejected");
            check(!dimensionHaunts.startAt(second,PresenceSequencePolicy.Kind.HELP_CALL,sacrificeSource,axis),"wrong-world Help rejected");
            check(dimensionHaunts.startAt(first,PresenceSequencePolicy.Kind.HELP_CALL,helpSource,axis),"Help call starts");
            check(dimensionHaunts.startAt(second,PresenceSequencePolicy.Kind.SACRIFICE_PROCESSION,sacrificeSource,axis),"Sacrifice procession starts independently");
            for(int tick=0;tick<10;tick++)dimensionHaunts.tick(players,p->false,dimensionGhosts);
            check(dimensionHaunts.busy(first)&&dimensionHaunts.busy(second),"both dimension events remain active");
            dimensionHaunts.tick(players,p->p==first,dimensionGhosts);
            check(!dimensionHaunts.busy(first)&&dimensionHaunts.busy(second),"only interrupted viewer is released");
            for(int tick=0;tick<=PresenceSequencePolicy.duration(PresenceSequencePolicy.Kind.SACRIFICE_PROCESSION);tick++)
                dimensionHaunts.tick(players,p->false,dimensionGhosts);
            check(!dimensionHaunts.busy(second),"procession is bounded");
            dimensionGhosts.restoreAll();dimensionHaunts.clear();
            LogUtils.getLogger().info("UNWRITTEN_DIMENSION_HAUNTS_OK: exclusive worlds, independent sequences and cancellation");
            check(lore.discover(first,memorial),"Help landmark discovery");
            check(lore.discover(first,memorial.above()),"Repeat interaction is harmless");
            check(lore.discover(second,gate),"Sacrifice landmark discovery");
            check(state.apply(first).history().discovered(PlayerHistory.Landmark.MEMORIAL)
              &&!state.apply(first).history().discovered(PlayerHistory.Landmark.GATE),"First player only knows memorial");
            check(state.apply(second).history().discovered(PlayerHistory.Landmark.GATE)
              &&!state.apply(second).history().discovered(PlayerHistory.Landmark.MEMORIAL),"Second player only knows gate");
            enter(travel,first,"sacrifice",sacrifice);
            position(first,gate.offset(0,0,-1),0,0);
            check(lore.discover(first,gate)&&state.apply(first).history().allLandmarks(),"Both clues connect for one player");
            try{
                var persisted=PlayerStateStore.load(server.getWorldPath(LevelResource.ROOT).resolve("unwritten"),first.getUUID(),1L);
                check(persisted.history().allLandmarks(),"Clues persisted immediately");
            }catch(java.io.IOException e){throw new IllegalStateException(e);}
            enter(travel,first,"help",help);
            LogUtils.getLogger().info("UNWRITTEN_LANDMARK_LORE_OK: two dimensions, independent persistent discoveries");

            BlockPos helpMarker=trialFixture(help,true);
            BlockPos sacrificeMarker=trialFixture(sacrifice,false);
            position(first,helpMarker.offset(0,0,-1),0,0);
            position(second,sacrificeMarker.offset(0,0,-1),0,0);
            check(!trials.activate(first,helpMarker.offset(0,0,-2)),"ordinary floor is not a shrine trigger");
            check(trials.activate(first,helpMarker),"Help marker activates");
            var apparitions=new Apparitions();
            var mimics=new MimicEncounter();
            position(first,helpMarker.offset(0,0,-16),0,0);
            trials.tick(players,apparitions,chases,mimics);
            check(!trials.busy(first)&&first.level()==help,"leaving shrine cancels trial without teleportation");
            check(state.apply(first).history().returnAnchor().filter(firstAnchor::equals).isPresent(),"cancelled trial retains anchor");
            check(!state.apply(first).history().completedTrial(ShrineTrialPolicy.Kind.HELP),"cancelled trial grants no completion");
            position(first,helpMarker.offset(0,0,-1),0,0);
            check(trials.activate(first,helpMarker.above()),"Help lantern restarts trial");
            check(trials.activate(second,sacrificeMarker),"Sacrifice marker activates independently");
            for(int tick=0;tick<ShrineTrialPolicy.duration(ShrineTrialPolicy.Kind.HELP);tick++)
                trials.tick(players,apparitions,chases,mimics);
            check(first.level()==overworld&&!trials.busy(first),"Help trial returns first player");
            verifyReturn(first,firstAnchor,state);
            check(second.level()==sacrifice&&trials.busy(second),"Sacrifice trial continues independently");
            for(int tick=ShrineTrialPolicy.duration(ShrineTrialPolicy.Kind.HELP);tick<ShrineTrialPolicy.duration(ShrineTrialPolicy.Kind.SACRIFICE);tick++)
                trials.tick(players,apparitions,chases,mimics);
            check(second.level()==nether&&!trials.busy(second),"Sacrifice trial returns second player");
            verifyReturn(second,secondAnchor,state);
            chases.clear();mimics.restoreAll();apparitions.clear();
            LogUtils.getLogger().info("UNWRITTEN_SHRINE_TRIALS_OK: generated markers, cancellation, independent command-free returns");

            check(state.apply(first).history().completedTrial(ShrineTrialPolicy.Kind.HELP)
                &&!state.apply(first).history().completedTrial(ShrineTrialPolicy.Kind.SACRIFICE),"first has Help only");
            check(!state.apply(second).history().completedTrial(ShrineTrialPolicy.Kind.HELP)
                &&state.apply(second).history().completedTrial(ShrineTrialPolicy.Kind.SACRIFICE),"second has Sacrifice only");
            check(!epilogue.start(first,true)&&!epilogue.start(second,true),"incomplete progress cannot start epilogue");
            enter(travel,first,"sacrifice",sacrifice);
            position(first,sacrificeMarker.offset(0,0,-1),0,0);
            check(trials.activate(first,sacrificeMarker),"first completes other trial");
            for(int tick=0;tick<ShrineTrialPolicy.duration(ShrineTrialPolicy.Kind.SACRIFICE);tick++)
                trials.tick(players,apparitions,chases,mimics);
            verifyReturn(first,firstAnchor,state);
            apparitions.clear();
            check(!epilogue.start(first,false)&&epilogue.start(first,true),"complete progress starts only in calm Overworld");
            epilogue.tick(players,p->true);
            check(!epilogue.busy(first)&&!state.apply(first).history().epilogueSeen(),"interrupted chapter is not consumed");
            for(int tick=0;tick<StoryEpilogue.RETRY_TICKS;tick++)epilogue.tick(players,p->false);
            check(epilogue.start(first,true)&&!epilogue.busy(second),"epilogue retries privately");
            for(int tick=0;tick<StoryEpilogue.DURATION;tick++)epilogue.tick(players,p->false);
            check(state.apply(first).history().epilogueSeen()&&!epilogue.start(first,true),"epilogue is one-time");
            try{
                var persisted=PlayerStateStore.load(server.getWorldPath(LevelResource.ROOT).resolve("unwritten"),first.getUUID(),1L);
                check(persisted.history().epilogueSeen(),"epilogue completion persisted");
            }catch(java.io.IOException e){throw new IllegalStateException(e);}
            LogUtils.getLogger().info("UNWRITTEN_EPILOGUE_OK: independent trial progress, interruption, one-time chapter");

            // A flat disposable stage allows the real private projection to approach
            // and reveal itself without depending on random terrain or a client renderer.
            for(int cx=-1;cx<=1;cx++)for(int cz=-1;cz<=1;cz++)overworld.getChunk(cx,cz);
            for(int dx=-15;dx<=15;dx++)for(int dz=-15;dz<=15;dz++){
                overworld.setBlock(firstOrigin.offset(dx,-1,dz),Blocks.STONE.defaultBlockState(),3);
                for(int dy=0;dy<=2;dy++)overworld.setBlock(firstOrigin.offset(dx,dy,dz),Blocks.AIR.defaultBlockState(),3);
            }
            position(first,firstOrigin,0,0);
            check(mimics.start(first),"mimic starts with synthetic identity");
            check(mimics.phase(first)==MimicPolicy.Phase.OBSERVE&&!mimics.active(second),"distant projection belongs only to its viewer");
            for(int tick=0;tick<MimicPolicy.OBSERVE_TICKS;tick++)mimics.tick(players,chases);
            check(mimics.phase(first)==MimicPolicy.Phase.APPROACH,"observer begins approaching");
            for(int tick=MimicPolicy.OBSERVE_TICKS;tick<MimicPolicy.APPROACH_LIMIT;tick++)mimics.tick(players,chases);
            check(mimics.phase(first)==MimicPolicy.Phase.MIRROR,"projection reaches its mirror position");
            for(int tick=MimicPolicy.APPROACH_LIMIT;tick<401;tick++)mimics.tick(players,chases);
            check(!mimics.active(first)&&chases.hasChase(first)&&!chases.hasChase(second),"only viewer receives real Stalker reveal");
            var stalker=chases.mobFor(first);
            check(stalker!=null,"real chase entity");
            var hit=stalker.damageSources().mobAttack(stalker);
            var otherDamage=new net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent(second,
                new net.neoforged.neoforge.common.damagesource.DamageContainer(hit,4));
            var ownerDamage=new net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent(first,
                new net.neoforged.neoforge.common.damagesource.DamageContainer(hit,4));
            chases.onDamage(otherDamage);chases.onDamage(ownerDamage);
            check(otherDamage.isCanceled()&&!ownerDamage.isCanceled(),"chase damage is isolated to its selected viewer");
            chases.clear();mimics.restoreAll();
            LogUtils.getLogger().info("UNWRITTEN_MIMIC_PHASES_OK: observe, approach, mirror, owner-bound reveal");

            var watcher=new Apparitions();
            position(first,firstOrigin,0,0);
            var start=net.minecraft.world.phys.Vec3.atBottomCenterOf(firstOrigin.offset(0,0,-13));
            check(watcher.startAt(first,start,true,false)&&!watcher.hasWatcher(second),"private stalk starts");
            for(int tick=0;tick<36;tick++)watcher.tick(players,chases);
            var approached=watcher.point(first);
            check(approached!=null&&approached.distanceToSqr(first.position())<start.distanceToSqr(first.position()),"stalk approaches while unseen");
            first.setYRot(180);
            for(int tick=0;tick<8;tick++)watcher.tick(players,chases);
            check(approached.equals(watcher.point(first)),"observed stalk stops moving");
            for(int tick=0;tick<8;tick++)watcher.tick(players,chases);
            check(!watcher.hasWatcher(first),"sustained gaze ends normal stalk");
            watcher.restoreAll();chases.clear();
            LogUtils.getLogger().info("UNWRITTEN_STALK_BEHAVIOR_OK: concealed approach, gaze response and owner-only damage");

            // The atmospheric double is a different encounter: no attack or chase.
            var memory=new MemoryHaunts();
            var history=new PlayerHistory();
            String dimension=overworld.dimension().identifier().toString();
            for(int dz=-12;dz<=-6;dz+=3)history.trail().observe(new MemoryTrail.Point(dimension,firstOrigin.getX(),firstOrigin.getY(),firstOrigin.getZ()+dz));
            for(int dx=20;dx<=32;dx+=4)history.trail().observe(new MemoryTrail.Point(dimension,firstOrigin.getX()+dx,firstOrigin.getY(),firstOrigin.getZ()+10));
            for(int tick=0;tick<MemoryTrail.INITIAL_QUIET;tick++)history.trail().second();
            position(first,firstOrigin,0,0);
            check(memory.start(first,history,true),"stored route starts visual memory");
            for(int tick=0;tick<=MemoryTrail.REVEAL_AT;tick++)memory.tick(players,p->false);
            check(memory.visualActive(first)&&!memory.busy(second),"only viewer receives remembered double");
            first.setYRot(180);
            for(int tick=0;tick<MemoryTrail.LOOK_TICKS;tick++)memory.tick(players,p->false);
            check(!memory.busy(first)&&!chases.hasChase(first),"looking at remembered double dismisses it without pursuit");
            memory.restoreAll();
            LogUtils.getLogger().info("UNWRITTEN_MEMORY_DOUBLE_OK: private remembered projection, gaze dismissal, no chase");

            // Social events are presentation only: player list and connections stay real.
            var social=new SocialAnomalies();
            position(first,firstOrigin,0,0);
            social.join(first,players);
            check(social.busy(first)&&!social.busy(second),"fake join request only targets the first viewer");
            var aliasRequest=social.pendingRequestId(first).orElseThrow();
            social.acceptFriendAlias(second,aliasRequest,"WrongViewer",players);
            social.acceptFriendAlias(first,UUID.randomUUID(),"StaleFriend",players);
            check(social.pendingRequestId(first).filter(aliasRequest::equals).isPresent(),"wrong viewer and stale nonce cannot consume the request");
            social.acceptFriendAlias(first,aliasRequest,"FriendAlias",players);
            check("FriendAlias".equals(social.activeName(first)),"valid Essential friend alias becomes the private fake identity");
            for(int tick=0;tick<=SocialPolicy.MIMIC_AT;tick++)social.tick(players,mimics,chases,apparitions);
            check(mimics.active(first)&&!mimics.active(second),"fictional join reveals a linked projection");
            for(int tick=SocialPolicy.MIMIC_AT+1;tick<=SocialPolicy.DURATION;tick++){
                mimics.tick(players,chases);social.tick(players,mimics,chases,apparitions);
            }
            check(!social.busy(first)&&!mimics.active(first),"fake join expires and removes linked projection");
            chases.clear();
            social.join(first,players);
            var collisionRequest=social.pendingRequestId(first).orElseThrow();
            social.acceptFriendAlias(first,collisionRequest,second.getGameProfile().name(),players);
            check(SocialPolicy.isFictionalName(social.activeName(first)),"real server name collision falls back to a safe fictional identity");
            social.restoreAll();
            social.join(second,players);
            var timeoutRequest=social.pendingRequestId(second).orElseThrow();
            for(int tick=0;tick<FriendAliasPolicy.REQUEST_TIMEOUT_TICKS;tick++)social.tick(players,mimics,chases,apparitions);
            String timeoutName=social.activeName(second);
            check(SocialPolicy.isFictionalName(timeoutName),"missing client response times out to a safe fictional identity");
            social.acceptFriendAlias(second,timeoutRequest,"LateFriend",players);
            check(timeoutName.equals(social.activeName(second)),"late Essential response cannot replace an expired request");
            social.restoreAll();mimics.restoreAll();chases.clear();
            check(server.getPlayerList().getPlayer(first.getUUID())==first&&server.getPlayerList().getPlayer(second.getUUID())==second,
                "fictional join and leave never alter server player membership");
            social.hideReal(first,players);
            check(social.busy(first)&&!social.busy(second),"distant real departure is viewer scoped");
            for(int tick=0;tick<=SocialPolicy.MIMIC_AT;tick++)social.tick(players,mimics,chases,apparitions);
            check(mimics.active(first)&&!mimics.active(second),"departure creates a linked copy");
            social.tick(List.of(first),mimics,chases,apparitions);
            check(!social.busy(first)&&!mimics.active(first),"target departure cancels copy and ends hiding");
            check(server.getPlayerList().getPlayer(second.getUUID())==second,"simulated disappearance never disconnects the target");
            social.restoreAll();mimics.restoreAll();chases.clear();
            LogUtils.getLogger().info("UNWRITTEN_SOCIAL_CHAIN_OK: viewer-scoped join, departure, linked mimic and cleanup");

            var presence=new PresenceSequences();
            position(first,firstOrigin,0,0);
            check(presence.start(first,PresenceSequencePolicy.Kind.FALSE_MINING),"false mining starts");
            check(!presence.start(first,PresenceSequencePolicy.Kind.KNOCK)&&!presence.busy(second),"one private sequence per viewer");
            for(int tick=0;tick<=PresenceSequencePolicy.duration(PresenceSequencePolicy.Kind.FALSE_MINING);tick++)presence.tick(players,p->false,apparitions);
            check(!presence.busy(first),"sound sequence expires");
            check(presence.start(first,PresenceSequencePolicy.Kind.BEHIND),"behind sequence starts");
            for(int tick=0;tick<15;tick++)presence.tick(players,p->false,apparitions);
            first.setYRot(180);
            for(int tick=0;tick<4;tick++)presence.tick(players,p->false,apparitions);
            check(!presence.busy(first)&&!chases.hasChase(first),"gaze ends behind sequence");
            position(first,firstOrigin,0,0);
            check(presence.start(first,PresenceSequencePolicy.Kind.KNOCK),"knock starts");
            presence.tick(players,p->true,apparitions);
            check(!presence.busy(first),"direct threat interrupts presence sequence");
            LogUtils.getLogger().info("UNWRITTEN_PRESENCE_OK: private sound patterns, gaze and interruption");

            var illusions=new LocalAnomalies();
            position(first,firstOrigin,0,0);
            BlockPos illusionCenter=firstOrigin.offset(0,0,-12);
            for(int dx=-1;dx<=1;dx++)for(int dy=0;dy<=3;dy++)
                overworld.setBlock(illusionCenter.offset(dx,dy,0),Blocks.AIR.defaultBlockState(),3);
            check(illusions.startAt(first,illusionCenter,VisualAnomalyPolicy.Kind.GATE,false),"phantom gate starts");
            check(illusions.projectedBlocks(first)==9&&!illusions.busy(second),"private gate packet scope");
            for(var cell:VisualAnomalyPolicy.shape(VisualAnomalyPolicy.Kind.GATE))
                check(overworld.getBlockState(illusionCenter.offset(cell.across(),cell.y(),0)).isAir(),"phantom never changes server blocks");
            position(first,illusionCenter.offset(0,0,5),0,0);
            illusions.tick(players,p->false);
            check(!illusions.busy(first),"gate vanishes before close contact");
            position(first,firstOrigin,0,0);
            check(illusions.startAt(first,illusionCenter,VisualAnomalyPolicy.Kind.BARRICADE,false),"phantom wall starts");
            overworld.setBlock(illusionCenter,Blocks.STONE.defaultBlockState(),3);
            illusions.tick(players,p->false);
            check(!illusions.busy(first)&&overworld.getBlockState(illusionCenter).is(Blocks.STONE),"real edits supersede illusion");
            overworld.setBlock(illusionCenter,Blocks.AIR.defaultBlockState(),3);
            LogUtils.getLogger().info("UNWRITTEN_VISUAL_ANOMALIES_OK: private geometry, proximity cleanup and preserved world edits");
            var coop=new CoopHaunts();
            check(!coop.start(first,players,p->false),"different dimensions cannot share a scare");
            check(second.teleportTo(overworld,firstOrigin.getX()+3.5,firstOrigin.getY(),firstOrigin.getZ()+.5,java.util.Set.of(),0,0,true),"bring second player to co-op fixture");
            position(first,firstOrigin,0,0);
            check(!coop.start(first,players,p->p==second),"busy teammate excluded");
            check(coop.start(first,players,p->false)&&coop.busy(first)&&coop.busy(second),"paired private scare");
            check(!coop.start(second,players,p->false),"no duplicate paired scare");
            for(int i=0;i<60;i++)coop.tick(players,p->false);
            check(coop.busy(first)&&coop.busy(second),"both active after first cues");
            coop.tick(players,p->p==second);
            check(!coop.busy(first)&&!coop.busy(second),"interruption cancels pair");
            check(!coop.start(first,players,p->false),"pair cooldown");
            for(int i=0;i<PresenceSequencePolicy.COOP_COOLDOWN;i++)coop.tick(players,p->false);
            check(coop.start(second,players,p->false),"pair can retry after cooldown");
            for(int i=0;i<=PresenceSequencePolicy.COOP_DURATION;i++)coop.tick(players,p->false);
            check(!coop.busy(first)&&!coop.busy(second),"pair expires");
            LogUtils.getLogger().info("UNWRITTEN_COOP_OK: nearby pair, independent presentation, interruption and cooldown");
        } finally {
            chases.clear();
            for (ServerPlayer player:players) player.connection.disconnect(Component.literal("Dedicated integration finished"));
        }
    }

    private record Connected(ServerPlayer player,Connection connection){}
    private static ServerPlayer connect(MinecraftServer server,ServerLevel level,String name) {
        return connect(server,level,new GameProfile(UUID.randomUUID(),name)).player();
    }
    private static Connected connect(MinecraftServer server,ServerLevel level,GameProfile profile) {
        return connect(server,level,profile,null);
    }
    private static Connected connect(MinecraftServer server,ServerLevel level,GameProfile profile,@Nullable List<Packet<?>> captured) {
        var cookie = CommonListenerCookie.createInitial(profile,false);
        var player = new ServerPlayer(server,level,cookie.gameProfile(),cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND) {
            @Override public boolean isMemoryConnection() { return true; }
            @Override public void tick() { super.tick(); player.resetLastActionTime(); }
            @Override public void send(Packet<?> packet,@Nullable ChannelFutureListener listeners,boolean flush) {
                super.send(packet,listeners,flush);
                if(captured!=null&&(packet instanceof ClientboundPlayerInfoUpdatePacket
                    ||packet instanceof ClientboundPlayerInfoRemovePacket
                    ||packet instanceof ClientboundRemoveEntitiesPacket
                    ||packet instanceof ClientboundSetTimePacket
                    ||packet instanceof ClientboundBlockUpdatePacket))captured.add(packet);
                if (packet instanceof ClientboundKeepAlivePacket keepalive)
                    player.connection.handleKeepAlive(new ServerboundKeepAlivePacket(keepalive.getId()));
            }
        };
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        server.getPlayerList().placeNewPlayer(connection,player,cookie);
        server.getConnection().getConnections().add(connection);
        player.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        player.connection.chunkSender.sendNextChunks(player);
        player.connection.chunkSender.onChunkBatchReceivedByClient(64f);
        player.connection.markClientLoaded();
        return new Connected(player,connection);
    }

    /** Exercise actual NeoForge login/logout events and the live return manager,
     * with fresh server-player instances and a memory transport. The reconnect
     * fixture supplies the dimension that vanilla would restore from player data;
     * this does not assert vanilla's client handshake or player-data loader. */
    private static void companionTravel(MinecraftServer server,DimensionReturnManager returns,
                                        DimensionTravelManager travel,
                                        Function<ServerPlayer,PlayerStateStore.State> state){
        var overworld=server.overworld();var help=storyLevel(server,"help");
        for(int x=-1;x<=0;x++)for(int z=-1;z<=0;z++)help.getChunk(x,z);
        var live=new ArrayList<Connected>();
        try{
            var a=connect(server,overworld,new GameProfile(UUID.randomUUID(),"uw-ci-follow-a"));live.add(a);
            var b=connect(server,overworld,new GameProfile(UUID.randomUUID(),"uw-ci-follow-b"));live.add(b);
            var first=a.player();var second=b.player();
            var origin=fixture(overworld);
            var other=origin.offset(2,0,0);
            position(first,origin,22f,-11f);position(second,other,-51f,17f);
            var anchorA=anchor(first);var anchorB=anchor(second);
            check(travel.follow(second)==0,"no invitation cannot teleport");
            enter(travel,first,"help",help);
            check(second.level()==overworld&&travel.hasFollowOffer(second),"companion receives voluntary invitation");
            position(second,other.offset(20,0,0),-51f,17f);
            check(travel.follow(second)==0&&second.level()==overworld,"distant companion cannot follow");
            position(second,other,-51f,17f);
            check(travel.follow(second)>0&&second.level()==help,"nearby companion follows voluntarily");
            assertPersisted(server,first,anchorA);assertPersisted(server,second,anchorB);
            check(!first.getBoundingBox().intersects(second.getBoundingBox()),"companion arrival is separate");
            check(travel.follow(second)==0,"invitation cannot be reused");
            check(returns.requestReturn(first,false)>0&&returns.requestReturn(second,false)>0,"both companions return");
            verifyReturn(first,anchorA,state);verifyReturn(second,anchorB,state);
            enter(travel,first,"help",help);
            check(travel.hasFollowOffer(second),"new trip offers another invitation");
            for(int i=0;i<DimensionTravelPolicy.FOLLOW_TICKS;i++)travel.tick(server);
            check(!travel.hasFollowOffer(second)&&travel.follow(second)==0,"expired invitation cannot teleport");
            check(returns.requestReturn(first,false)>0,"leader returns after expiry");
            verifyReturn(first,anchorA,state);
            enter(travel,first,"help",help);
            check(returns.requestReturn(first,false)>0,"leader leaves before acceptance");
            check(travel.follow(second)==0&&second.level()==overworld,"stale destination cannot be followed");
            LogUtils.getLogger().info("UNWRITTEN_COMPANION_TRAVEL_OK: optional nearby follow, distinct anchors, expiry and stale destination rejection");
        }finally{for(var connected:live)disconnectNow(server,connected);}
    }

    private static void reconnectRecovery(MinecraftServer server,DimensionReturnManager returns,
                                          DimensionTravelManager travel,
                                          Function<ServerPlayer,PlayerStateStore.State> state){
        var overworld=server.overworld();
        var nether=server.getLevel(Level.NETHER);
        var help=storyLevel(server,"help");
        var sacrifice=storyLevel(server,"sacrifice");
        var firstProfile=new GameProfile(UUID.randomUUID(),"uw-ci-recover-a");
        var secondProfile=new GameProfile(UUID.randomUUID(),"uw-ci-recover-b");
        var live=new ArrayList<Connected>();
        try {
            var a=connect(server,overworld,firstProfile);live.add(a);
            var b=connect(server,nether,secondProfile);live.add(b);
            BlockPos originA=fixture(overworld),originB=fixture(nether);
            if(a.player().level()!=overworld)check(a.player().teleportTo(overworld,originA.getX()+.5,originA.getY(),originA.getZ()+.5,java.util.Set.of(),31f,-17f,true),"prepare first origin");
            if(b.player().level()!=nether)check(b.player().teleportTo(nether,originB.getX()+.5,originB.getY(),originB.getZ()+.5,java.util.Set.of(),-63f,12f,true),"prepare second origin");
            position(a.player(),originA,31f,-17f);position(b.player(),originB,-63f,12f);
            var anchorA=anchor(a.player());var anchorB=anchor(b.player());
            enter(travel,a.player(),"help",help);
            enter(travel,b.player(),"sacrifice",sacrifice);
            var oldA=a.player();var oldB=b.player();
            disconnectNow(server,a);live.remove(a);
            disconnectNow(server,b);live.remove(b);
            check(server.getPlayerList().getPlayer(oldA.getUUID())==null&&server.getPlayerList().getPlayer(oldB.getUUID())==null,"both old sessions removed");
            assertPersisted(server,oldA,anchorA);assertPersisted(server,oldB,anchorB);

            // Fresh instances, same identities, actual PlayerLoggedInEvent.
            var reA=connect(server,help,firstProfile);live.add(reA);
            var reB=connect(server,sacrifice,secondProfile);live.add(reB);
            check(reA.player()!=oldA&&reB.player()!=oldB,"new player instances after reconnect");
            check(MimicEncounter.replacementViewer(oldA,List.of(reA.player(),reB.player()))==null,
                "a fresh login with the same UUID must never receive stale social cleanup");
            check(reA.player().level()==help&&reB.player().level()==sacrifice,"reconnect fixture starts in saved story dimensions");
            check(state.apply(reA.player()).history().returnAnchor().filter(anchorA::equals).isPresent()
                &&state.apply(reB.player()).history().returnAnchor().filter(anchorB::equals).isPresent(),"saved anchors loaded independently");
            for(int i=0;i<101&&(reA.player().level()!=overworld||reB.player().level()!=nether);i++)returns.tick(server);
            check(reA.player().level()==overworld&&reB.player().level()==nether,"login recovery returns both players");
            verifyReturn(reA.player(),anchorA,state);verifyReturn(reB.player(),anchorB,state);
            // A second clean login must not repeat a consumed recovery.
            disconnectNow(server,reA);live.remove(reA);
            var clean=connect(server,overworld,firstProfile);live.add(clean);
            check(state.apply(clean.player()).history().returnAnchor().isEmpty(),"consumed anchor remains cleared after another login");
            returns.tick(server);
            check(clean.player().level()==overworld,"normal login is not redirected");
            LogUtils.getLogger().info("UNWRITTEN_RECONNECT_OK: actual login/logout events, fresh identities, independent persisted returns");
        } finally {
            for(var connection:live)disconnectNow(server,connection);
        }
        storyDeathRecovery(server,returns,travel,state);
    }

    /**
     * Exercises the real server kill/respawn path rather than synthesizing
     * NeoForge events. PlayerList.respawn fires Clone and PlayerRespawnEvent.
     */
    private static void storyDeathRecovery(MinecraftServer server,DimensionReturnManager returns,
                                           DimensionTravelManager travel,
                                           Function<ServerPlayer,PlayerStateStore.State> state){
        check(pendingDeathRecovery==null,"Previous story-death fixture must be cleared");
        var overworld=server.overworld();
        var nether=server.getLevel(Level.NETHER);
        var help=storyLevel(server,"help");
        var sacrifice=storyLevel(server,"sacrifice");
        check(nether!=null,"Nether must be available for death recovery");
        var live=new ArrayList<Connected>();
        boolean handedOff=false;
        try{
            var a=connect(server,overworld,new GameProfile(UUID.randomUUID(),"uw-ci-death-help"));live.add(a);
            var b=connect(server,nether,new GameProfile(UUID.randomUUID(),"uw-ci-death-sacrifice"));live.add(b);
            var socialPackets=new ArrayList<Packet<?>>();
            var control=connect(server,overworld,new GameProfile(UUID.randomUUID(),"uw-ci-death-vanilla"),socialPackets);live.add(control);

            BlockPos originA=fixture(overworld),originB=fixture(nether);
            position(a.player(),originA,24f,-9f);
            position(b.player(),originB,-71f,16f);
            var anchorA=anchor(a.player());
            var anchorB=anchor(b.player());
            enter(travel,a.player(),"help",help);
            enter(travel,b.player(),"sacrifice",sacrifice);
            assertPersisted(server,a.player(),anchorA);
            assertPersisted(server,b.player(),anchorB);

            // A stale but valid anchor must not make an unrelated vanilla death
            // trigger story recovery. This deliberately isolates the event gate.
            var controlAnchor=new PlayerHistory.ReturnAnchor("minecraft:the_nether",
                originB.getX()+.5,originB.getY(),originB.getZ()+.5,13f,-4f);
            check(state.apply(control.player()).history().rememberReturnAnchor(controlAnchor),
                "Vanilla-death control receives a valid unrelated anchor");

            var deadA=a.player();
            forceDeath(deadA,"Help player");
            var respawnA=server.getPlayerList().respawn(deadA,false,Entity.RemovalReason.KILLED);
            live.set(0,new Connected(respawnA,a.connection()));
            check(respawnA!=deadA&&server.getPlayerList().getPlayer(deadA.getUUID())==respawnA,
                "Help death must create and register a fresh ServerPlayer");
            check(respawnA.isAlive(),"Help respawned ServerPlayer must be alive");
            check(returns.hasPendingRecovery(respawnA.getUUID()),
                "Help death must schedule recovery from Clone and PlayerRespawnEvent");
            check(returns.hasRespawnArrivalGrace(respawnA.getUUID()),
                "Help death must mark a story respawn before the vanilla dimension-change event");
            check(state.apply(respawnA).history().returnAnchor().filter(anchorA::equals).isPresent(),
                "Help origin anchor must survive the initial respawn event sequence");

            var deadB=b.player();
            forceDeath(deadB,"Sacrifice player");
            var respawnB=server.getPlayerList().respawn(deadB,false,Entity.RemovalReason.KILLED);
            live.set(1,new Connected(respawnB,b.connection()));
            check(respawnB!=deadB&&server.getPlayerList().getPlayer(deadB.getUUID())==respawnB,
                "Sacrifice death must create and register a fresh ServerPlayer");
            check(respawnB.isAlive(),"Sacrifice respawned ServerPlayer must be alive");
            check(returns.hasPendingRecovery(respawnB.getUUID()),
                "Sacrifice death must schedule recovery from Clone and PlayerRespawnEvent");
            check(returns.hasRespawnArrivalGrace(respawnB.getUUID()),
                "Sacrifice death must mark a story respawn before the vanilla dimension-change event");
            check(state.apply(respawnB).history().returnAnchor().filter(anchorB::equals).isPresent(),
                "Sacrifice origin anchor must survive the initial respawn event sequence");

            var deadControl=control.player();
            position(deadControl,originA,0,0);
            var social=new SocialAnomalies();
            var mimic=new MimicEncounter();
            var chase=new ChaseEncounter();
            var watcher=new Apparitions();
            var timeAnomalies=new TimeAnomalies();
            var memoryHaunts=new MemoryHaunts();
            var localAnomalies=new LocalAnomalies();
            var oreEncounter=new OreEncounter();
            socialPackets.clear();
            social.join(deadControl,List.of(deadControl));
            var aliasRequest=social.pendingRequestId(deadControl).orElseThrow();
            social.acceptFriendAlias(deadControl,aliasRequest,"",List.of(deadControl));
            var added=socialPackets.stream().filter(ClientboundPlayerInfoUpdatePacket.class::isInstance)
                .map(ClientboundPlayerInfoUpdatePacket.class::cast).findFirst().orElseThrow();
            var ghostId=added.entries.getFirst().profileId();
            check(!ghostId.equals(deadControl.getUUID()),"social fixture uses a synthetic UUID");
            for(int i=0;i<=SocialPolicy.MIMIC_AT;i++)social.tick(List.of(deadControl),mimic,chase,watcher);
            check(mimic.activeIdentity(deadControl,ghostId),"linked mimic must exist before actual respawn");
            check(watcher.startAt(deadControl,net.minecraft.world.phys.Vec3.atBottomCenterOf(originA.offset(2,0,0)),false,false),
                "private apparition must exist before actual respawn");
            check(timeAnomalies.start(deadControl,true),"private clock anomaly must start before actual respawn");
            var memoryHistory=state.apply(deadControl).history();
            var trail=memoryHistory.trail();
            for(int z:new int[]{-27,-23,-19,-15,-11,-7})trail.observe(new MemoryTrail.Point("minecraft:overworld",8,originA.getY(),z));
            for(int x:new int[]{12,16,20,24})trail.observe(new MemoryTrail.Point("minecraft:overworld",x,originA.getY(),-7));
            for(int i=0;i<120;i++)trail.second();
            var memoryLevel=deadControl.level();
            memoryLevel.getChunk(0,-1);
            for(int z:new int[]{-15,-11,-7}){
                memoryLevel.setBlock(new BlockPos(8,originA.getY()-1,z),Blocks.STONE.defaultBlockState(),3);
                for(int dy=0;dy<=3;dy++)memoryLevel.setBlock(new BlockPos(8,originA.getY()+dy,z),Blocks.AIR.defaultBlockState(),3);
            }
            check(memoryHaunts.start(deadControl,memoryHistory,true),"private route-memory echo must start before actual respawn");
            for(int i=0;i<=MemoryTrail.REVEAL_AT;i++)memoryHaunts.tick(List.of(deadControl),p->false);
            check(memoryHaunts.visualActive(deadControl),"route-memory projection must exist before actual respawn");
            check(localAnomalies.startAt(deadControl,new BlockPos(8,originA.getY(),-11),VisualAnomalyPolicy.Kind.MARKER,false),
                "private block illusion must start before actual respawn");
            oreEncounter.queue(deadControl,originA.offset(2,0,0),Blocks.DIAMOND_ORE.defaultBlockState());
            for(int i=0;i<3;i++)oreEncounter.tick(List.of(deadControl),watcher);
            check(oreEncounter.busy(deadControl),"private ore afterimage must be active before actual respawn");
            forceDeath(deadControl,"Vanilla control player");
            var respawnControl=server.getPlayerList().respawn(deadControl,false,Entity.RemovalReason.KILLED);
            live.set(2,new Connected(respawnControl,control.connection()));
            check(respawnControl!=deadControl&&server.getPlayerList().getPlayer(deadControl.getUUID())==respawnControl,
                "Vanilla death must use the normal server respawn path");
            check(respawnControl.isAlive(),"Vanilla respawned ServerPlayer must be alive");
            check(!returns.hasPendingRecovery(respawnControl.getUUID()),
                "Vanilla death outside a story dimension must not schedule story recovery");
            check(MimicEncounter.replacementViewer(deadControl,List.of(respawnControl))==respawnControl,
                "respawn replacement shares the original network connection");
            socialPackets.clear();
            int timePacketsBefore=(int)socialPackets.stream().filter(ClientboundSetTimePacket.class::isInstance).count();
            timeAnomalies.tick(List.of(respawnControl));
            mimic.tick(List.of(respawnControl),chase);
            social.tick(List.of(respawnControl),mimic,chase,watcher);
            watcher.tick(List.of(respawnControl),chase);
            memoryHaunts.tick(List.of(respawnControl),p->false);
            localAnomalies.tick(List.of(respawnControl),p->false);
            oreEncounter.tick(List.of(respawnControl),watcher);
            check(!social.busy(respawnControl)&&!mimic.active(respawnControl)&&!watcher.hasWatcher(respawnControl)
                &&!memoryHaunts.busy(respawnControl)&&!timeAnomalies.busy(respawnControl)
                &&!localAnomalies.busy(respawnControl)&&!oreEncounter.busy(respawnControl),
                "respawn clears social, mimic, apparition, route-memory, block, ore and clock lifetimes");
            check(socialPackets.stream().filter(ClientboundSetTimePacket.class::isInstance).count()>timePacketsBefore,
                "same-session replacement must receive the real clock state after a frozen-time illusion");
            check(socialPackets.stream().filter(ClientboundPlayerInfoRemovePacket.class::isInstance)
                .map(ClientboundPlayerInfoRemovePacket.class::cast).anyMatch(packet->packet.profileIds().contains(ghostId)),
                "same-session replacement must receive the exact synthetic TAB removal");
            check(socialPackets.stream().filter(ClientboundRemoveEntitiesPacket.class::isInstance).count()>=3,
                "same-session replacement must receive mimic, apparition and route-memory entity removals");
            check(socialPackets.stream().filter(ClientboundBlockUpdatePacket.class::isInstance).count()>=2,
                "same-session replacement must receive authoritative block restoration for local and ore illusions");
            LogUtils.getLogger().info("UNWRITTEN_SOCIAL_RESPAWN_OK: exact private profile and entity cleanup after real respawn");

            pendingDeathRecovery=new DeathRecoveryFixture(server,returns,live,respawnA,respawnB,respawnControl,
                anchorA,anchorB,controlAnchor,state);
            handedOff=true;
            LogUtils.getLogger().info("UNWRITTEN_DEATH_RECOVERY_STARTED: waiting for normal server ticks");
        } finally {
            if(!handedOff)for(var connected:live)disconnectNow(server,connected);
        }
    }

    /** A story-death recovery must survive the respawn player's immediate logout and a fresh login. */
    private static void storyDeathReconnectRecovery(MinecraftServer server,DimensionReturnManager returns,
                                                    DimensionTravelManager travel,
                                                    Function<ServerPlayer,PlayerStateStore.State> state){
        var profile=new GameProfile(UUID.randomUUID(),"uw-ci-death-reconnect");
        Connected current=connect(server,server.overworld(),profile);
        try{
            var overworld=server.overworld();
            int originY=overworld.getMaxY()-16;
            BlockPos origin=new BlockPos(24,originY,24);
            overworld.getChunk(origin.getX()>>4,origin.getZ()>>4);
            for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++){
                overworld.setBlock(origin.offset(dx,-1,dz),Blocks.STONE.defaultBlockState(),3);
                for(int dy=0;dy<=3;dy++)overworld.setBlock(origin.offset(dx,dy,dz),Blocks.AIR.defaultBlockState(),3);
            }
            position(current.player(),origin,37f,-11f);
            var expected=anchor(current.player());
            var help=storyLevel(server,"help");
            help.getChunk(0,0);
            enter(travel,current.player(),"help",help);
            var dead=current.player();
            forceDeath(dead,"Disconnect-during-recovery player");
            var respawn=server.getPlayerList().respawn(dead,false,Entity.RemovalReason.KILLED);
            var playerId=respawn.getUUID();
            current=new Connected(respawn,current.connection());
            check(respawn!=dead&&respawn.isAlive(),"death reconnect fixture must create a live replacement");
            check(state.apply(respawn).history().returnRecoveryPending(),
                "story-death recovery intent must be persisted at respawn");
            check(state.apply(respawn).history().returnAnchor().filter(expected::equals).isPresent(),
                "origin anchor must remain while recovery is pending");
            disconnectNow(server,current);
            current=null;
            PlayerStateStore.State stored;
            try{stored=PlayerStateStore.load(server.getWorldPath(LevelResource.ROOT).resolve("unwritten"),playerId,1L);}
            catch(java.io.IOException ex){throw new IllegalStateException("Could not reload persisted death-recovery state",ex);}
            check(stored.history().returnRecoveryPending(),"logout must leave recovery intent on disk");
            check(stored.history().returnAnchor().filter(expected::equals).isPresent(),
                "logout must leave the exact origin on disk");
            current=connect(server,server.overworld(),profile);
            check(returns.hasPendingRecovery(current.player().getUUID()),
                "fresh login in the anchor dimension must reschedule interrupted story-death recovery");
            returns.tick(server);
            verifyReturn(current.player(),expected,state);
            check(!state.apply(current.player()).history().returnRecoveryPending(),
                "successful same-dimension recovery must consume the persisted intent");
            LogUtils.getLogger().info("UNWRITTEN_DEATH_RECONNECT_OK: persisted pending recovery after logout");
        }finally{
            if(current!=null)disconnectNow(server,current);
        }
    }

    private static void forceDeath(ServerPlayer player,String label){
        // Enter the real ServerPlayer death path directly. The lightweight
        // memory connection used by this integration fixture does not simulate
        // a client-side lethal damage packet, but PlayerList.respawn still runs
        // the production Clone and PlayerRespawnEvent lifecycle.
        player.setHealth(0.0F);
        player.die(player.damageSources().genericKill());
        check(player.isDeadOrDying(),label+" must enter the actual death state");
    }

    private static void disconnectNow(MinecraftServer server,Connected connected){
        // Remove the memory transport before explicit PlayerList removal so the
        // connection tick cannot invoke the logout lifecycle a second time.
        server.getConnection().getConnections().remove(connected.connection());
        if(server.getPlayerList().getPlayer(connected.player().getUUID())==connected.player())
            server.getPlayerList().remove(connected.player());
        connected.player().connection.disconnect(Component.literal("Dedicated recovery integration finished"));
    }

    private static BlockPos fixture(ServerLevel level) {
        level.getChunk(0,0);
        int y=level.getMaxY()-16;
        BlockPos origin=new BlockPos(8,y,8);
        for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++){
            level.setBlock(origin.offset(dx,-1,dz),Blocks.STONE.defaultBlockState(),3);
            for(int dy=0;dy<=3;dy++)level.setBlock(origin.offset(dx,dy,dz),Blocks.AIR.defaultBlockState(),3);
        }
        return origin;
    }

    private static BlockPos landmarkFixture(ServerLevel level,boolean help) {
        int chunk=4,offset=chunk*16;
        level.getChunk(chunk,chunk);
        int y=level.getMaxY()-16;
        for(int x=offset+1;x<=offset+14;x++)for(int z=offset+1;z<=offset+14;z++){
            level.setBlock(new BlockPos(x,y-1,z),Blocks.STONE.defaultBlockState(),3);
            for(int dy=y;!level.isOutsideBuildHeight(dy);dy++)
                level.setBlock(new BlockPos(x,dy,z),Blocks.AIR.defaultBlockState(),3);
        }
        var feature=help?new StoryShrineFeatures.HelpMemorial():new StoryShrineFeatures.SacrificeGate();
        check(feature.place(level,level.getChunkSource().getGenerator(),net.minecraft.util.RandomSource.create(71L),new BlockPos(offset+8,y,offset+8)),"generate new landmark");
        BlockPos center=new BlockPos(offset+6,y+1,offset+6);
        if(help)return center;
        for(BlockPos pos:List.of(center.offset(2,0,0),center.offset(0,0,2)))
            if(LandmarkLore.recognizes(level,pos,PlayerHistory.Landmark.GATE))return pos;
        throw new IllegalStateException("Gate clue marker missing");
    }

    private static BlockPos trialFixture(ServerLevel level,boolean help) {
        // Use the real feature implementation on a deterministic, disposable flat site.
        int chunk=2;
        level.getChunk(chunk,chunk);
        int y=level.getMaxY()-16;
        int offset=chunk*16;
        for(int x=offset+1;x<=offset+14;x++)for(int z=offset+1;z<=offset+14;z++){
            level.setBlock(new BlockPos(x,y-1,z),Blocks.STONE.defaultBlockState(),3);
            for(int dy=y;!level.isOutsideBuildHeight(dy);dy++)
                level.setBlock(new BlockPos(x,dy,z),Blocks.AIR.defaultBlockState(),3);
        }
        var feature=help?new StoryShrineFeatures.Help():new StoryShrineFeatures.Sacrifice();
        check(feature.place(level,level.getChunkSource().getGenerator(),net.minecraft.util.RandomSource.create(71L),new BlockPos(offset+8,y,offset+8)),
                "generate disposable trial shrine in "+level.dimension().identifier());
        BlockPos marker=new BlockPos(offset+6,y+1,offset+6);
        check(ShrineTrials.intact(level,marker,help?ShrineTrialPolicy.Kind.HELP:ShrineTrialPolicy.Kind.SACRIFICE),
                "generated shrine recognized");
        return marker;
    }

    private static void position(ServerPlayer player,BlockPos origin,float yaw,float pitch) {
        player.setPos(origin.getX()+.5,origin.getY(),origin.getZ()+.5);
        player.setYRot(yaw);
        player.setXRot(pitch);
    }

    private static PlayerHistory.ReturnAnchor anchor(ServerPlayer player) {
        return new PlayerHistory.ReturnAnchor(player.level().dimension().identifier().toString(),
            player.getX(),player.getY(),player.getZ(),player.getYRot(),player.getXRot());
    }

    private static void enter(DimensionTravelManager travel,ServerPlayer player,String name,ServerLevel target) {
        boolean[] completed={false};
        boolean accepted=travel.enterFromStory(player,name,success -> completed[0]=success);
        check(accepted && completed[0] && player.level()==target,"Expected immediate confirmed entry into "+name);
    }

    private static void verifyReturn(ServerPlayer player,PlayerHistory.ReturnAnchor expected,
                                     Function<ServerPlayer,PlayerStateStore.State> state) {
        String identity=player.getGameProfile().name()+" at "+player.level().dimension().identifier()+" "+player.position();
        check(player.level().dimension().identifier().toString().equals(expected.dimension()),
                "Return dimension restored for "+identity+", expected "+expected.dimension());
        String anchorState=state.apply(player).history().returnAnchor().map(Object::toString).orElse("none");
        check(player.distanceToSqr(expected.x(),expected.y(),expected.z())<.01,
                "Exact origin position restored for "+identity+", expected ("+expected.x()+", "+expected.y()+", "+expected.z()+"), anchor="+anchorState);
        check(Math.abs(player.getYRot()-expected.yaw())<.01f && Math.abs(player.getXRot()-expected.pitch())<.01f,
                "Exact origin rotation restored for "+identity+", expected ("+expected.yaw()+", "+expected.pitch()+")");
        check(state.apply(player).history().returnAnchor().isEmpty(),
                "Successful return consumes anchor for "+identity);
    }

    private static void assertPersisted(MinecraftServer server,ServerPlayer player,PlayerHistory.ReturnAnchor expected) {
        try {
            var stored=PlayerStateStore.load(server.getWorldPath(LevelResource.ROOT).resolve("unwritten"),player.getUUID(),1L);
            check(stored.history().returnAnchor().filter(expected::equals).isPresent(),"Origin must already be on disk");
        } catch(java.io.IOException e) { throw new IllegalStateException("Origin persistence failed",e); }
    }

    private static void check(boolean value,String label) {
        if(!value)throw new IllegalStateException("Dedicated story integration: "+label);
    }
    private DedicatedStoryIntegration() {}
}
