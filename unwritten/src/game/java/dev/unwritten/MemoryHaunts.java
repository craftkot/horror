package dev.unwritten;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.*;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Avatar;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.ClipContext;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

/** The independent atmospheric layer: the player's old route becomes a private echo. */
final class MemoryHaunts {
    private static final int STEP_INTERVAL=18;
    private record Projection(int entityId,UUID profileId,Vec3 point){}
    private record Echo(ServerPlayer player,ServerLevel level,List<MemoryTrail.Point> path,int age,boolean visual,Projection projection,int looked){}
    private int nextEntityId=-2000000000;
    private final Map<UUID,Echo> active=new HashMap<>();

    boolean busy(ServerPlayer p){return active.containsKey(p.getUUID());}
    boolean visualActive(ServerPlayer p){var echo=active.get(p.getUUID());return echo!=null&&echo.projection()!=null;}
    void observe(ServerPlayer p,PlayerHistory history) {
        history.trail().second();
        history.trail().observe(point(p));
    }
    boolean maybeStart(ServerPlayer p,PlayerHistory history,int pressure,boolean alone,boolean blocked) {
        if(blocked||busy(p)||!alone||!history.trail().ready()||!eligible(p))return false;
        int familiarity=history.familiarity(PlayerHistory.Area.at(p.level().dimension().identifier().toString(),
                p.blockPosition().getX(),p.blockPosition().getZ()));
        if(familiarity<2||pressure<60&&familiarity<3||p.getRandom().nextInt(100)!=0)return false;
        return start(p,history,MemoryTrail.visualVariant(familiarity,pressure,p.getRandom().nextDouble()));
    }
    boolean start(ServerPlayer p,PlayerHistory history,boolean visual) {
        if(busy(p)||!eligible(p)||!history.trail().ready())return false;
        double yaw=Math.toRadians(p.getYRot());
        var path=history.trail().replay(point(p),-Math.sin(yaw),Math.cos(yaw));
        if(path.isEmpty()||path.stream().anyMatch(pos->!p.level().hasChunkAt(pos.x(),pos.z())))return false;
        history.trail().started(180+p.getRandom().nextInt(181));
        active.put(p.getUUID(),new Echo(p,p.level(),path,0,visual,null,0));
        return true;
    }
    void tick(List<ServerPlayer> players,Predicate<ServerPlayer> directThreat) {
        var it=active.entrySet().iterator();
        while(it.hasNext()) {
            var entry=it.next();var echo=entry.getValue();var p=echo.player();
            if(!players.contains(p)){
                // A respawn creates a new ServerPlayer while preserving this connection.
                // Remove the old private projection only from that same session.
                var replacement=MimicEncounter.replacementViewer(p,players);
                if(replacement!=null&&echo.projection()!=null)removeProjection(replacement,echo.level(),echo.projection());
                it.remove();continue;
            }
            if(!eligible(p)||p.level()!=echo.level()||directThreat.test(p)) {remove(echo);it.remove();continue;}
            var projection=echo.projection();
            int looked=echo.looked(),age=echo.age();
            if(age<=MemoryTrail.REVEAL_AT&&age%STEP_INTERVAL==0) {
                int index=age/STEP_INTERVAL;
                if(index>=echo.path().size()){remove(echo);it.remove();continue;}
                var at=echo.path().get(index);
                if(!p.level().hasChunkAt(at.x(),at.z())||p.distanceToSqr(at.x()+.5,at.y(),at.z()+.5)>1024){remove(echo);it.remove();continue;}
                var sound=p.level().canSeeSky(new BlockPos(at.x(),at.y(),at.z()))
                        ?SoundEvents.GRASS_STEP:SoundEvents.STONE_STEP;
                p.connection.send(new ClientboundSoundPacket(Holder.direct(sound),SoundSource.AMBIENT,
                        at.x()+.5,at.y()+.1,at.z()+.5,.65f+index*.1f,.88f+index*.04f,p.getRandom().nextLong()));
                if(age==MemoryTrail.REVEAL_AT&&echo.visual())projection=project(p,at);
            }
            if(projection!=null){
                Vec3 target=projection.point().add(0,1.5,0);
                Vec3 delta=target.subtract(p.getEyePosition());
                var pos=BlockPos.containing(projection.point());
                boolean valid=p.level().hasChunkAt(pos.getX(),pos.getZ())&&delta.lengthSqr()<=1024
                    &&p.level().getBlockState(pos).isAir()&&p.level().getBlockState(pos.above()).isAir();
                boolean looking=valid&&delta.lengthSqr()>0&&p.getLookAngle().dot(delta.normalize())>.96
                    &&p.level().clip(new ClipContext(p.getEyePosition(),target,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p)).getType()==HitResult.Type.MISS;
                looked=looking?looked+1:0;
                if(MemoryTrail.visualEnds(age,looked,valid)){
                    removeProjection(p,echo.level(),projection);it.remove();continue;
                }
            }else if(age>MemoryTrail.REVEAL_AT){it.remove();continue;}
            entry.setValue(new Echo(p,echo.level(),echo.path(),age+1,echo.visual(),projection,looked));
        }
    }
    private Projection project(ServerPlayer p,MemoryTrail.Point at){
        var level=p.level();
        var pos=new BlockPos(at.x(),at.y(),at.z());
        var v=Vec3.atBottomCenterOf(pos);
        if(!level.hasChunkAt(pos.getX(),pos.getZ())||!level.getBlockState(pos).isAir()
                ||!level.getBlockState(pos.above()).isAir()||!level.getBlockState(pos.below()).isSolidRender())return null;
        var delta=v.add(0,1.5,0).subtract(p.getEyePosition());
        if(delta.lengthSqr()<25||p.getLookAngle().dot(delta.normalize())>.5)return null;
        var type=BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("player"));
        if(type==null)return null;
        UUID profile=UUID.randomUUID();
        int id=nextEntityId--;
        MimicEncounter.sendProfile(p,profile,p.getGameProfile().name(),p,false);
        float yaw=(float)Math.toDegrees(Math.atan2(-(p.getX()-v.x),p.getZ()-v.z));
        p.connection.send(new ClientboundAddEntityPacket(id,profile,v.x,v.y,v.z,0f,yaw,type,0,Vec3.ZERO,yaw));
        p.connection.send(new ClientboundSetEntityDataPacket(id,List.of(
            SynchedEntityData.DataValue.create(Avatar.DATA_PLAYER_MODE_CUSTOMISATION,p.getEntityData().get(Avatar.DATA_PLAYER_MODE_CUSTOMISATION)),
            SynchedEntityData.DataValue.create(Avatar.DATA_PLAYER_MAIN_HAND,p.getEntityData().get(Avatar.DATA_PLAYER_MAIN_HAND)))));
        return new Projection(id,profile,v);
    }
    private void remove(Echo echo){if(echo.projection()!=null)removeProjection(echo.player(),echo.level(),echo.projection());}
    private void removeProjection(ServerPlayer p,ServerLevel level,Projection projection){
        if(p.level()==level)p.connection.send(new ClientboundRemoveEntitiesPacket(projection.entityId()));
        p.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(projection.profileId())));
    }
    void restoreAll(){active.values().forEach(this::remove);active.clear();}
    private static MemoryTrail.Point point(ServerPlayer p){
        var pos=p.blockPosition();return new MemoryTrail.Point(p.level().dimension().identifier().toString(),pos.getX(),pos.getY(),pos.getZ());
    }
    private static boolean eligible(ServerPlayer p){return p.isAlive()&&!p.isCreative()&&!p.isSpectator()&&!p.isRemoved();}
    void clear(){active.clear();nextEntityId=-2000000000;}
}
