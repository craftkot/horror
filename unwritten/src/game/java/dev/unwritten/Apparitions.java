package dev.unwritten;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.phys.AABB;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.LightLayer;

/** Temporary, player-specific illusions. No server mobs or world modifications. */
final class Apparitions {
    private static final Random RNG = new Random();
    private record Ghost(int id, ServerPlayer player, Object level, Vec3 point, int age, int seen, boolean stalk, boolean mine, int fleeAge, int blocked) {}
    private final Map<UUID,Ghost> active = new HashMap<>();
    private int nextId = -1;
    static void soundBehind(ServerPlayer p, SoundEvent sound, float volume, float pitch) {
        double angle = Math.toRadians(p.getYRot()) + (RNG.nextDouble() - .5) * 1.4;
        double distance = 4 + RNG.nextDouble()*4;
        p.connection.send(new ClientboundSoundPacket(Holder.direct(sound), SoundSource.AMBIENT,
            p.getX()+Math.sin(angle)*distance, p.getY(), p.getZ()-Math.cos(angle)*distance, volume,pitch,RNG.nextLong()));
    }
    void show(ServerPlayer p, boolean stalk) { show(p,stalk,false); }
    boolean show(ServerPlayer p, boolean stalk, boolean mine) {
        if(active.containsKey(p.getUUID())) return false;
        var level=p.level();
        double yaw=Math.toRadians(p.getYRot());
        for(int i=0;i<24;i++){
            // Outside the forward hemisphere; enough room for the tall placeholder.
            double angle=yaw+(RNG.nextDouble()-.5)*Math.PI;
            double radius=mine?9+RNG.nextDouble()*12:14+RNG.nextDouble()*16;
            int x=(int)Math.floor(p.getX()+Math.sin(angle)*radius);
            int z=(int)Math.floor(p.getZ()-Math.cos(angle)*radius);
            if(!level.hasChunkAt(x,z))continue;
            for(int dy=3;dy>=-4;dy--){
                var block=new BlockPos(x,p.blockPosition().getY()+dy,z);
                if(mine && level.getBrightness(LightLayer.SKY,block)!=0)continue;
                if(!level.getBlockState(block.below()).isSolidRender() ||
                   !level.getBlockState(block).isAir() ||
                   !level.getBlockState(block.above()).isAir() ||
                   (!mine&&!level.getBlockState(block.above(2)).isAir()))continue;
                if(startAt(p,Vec3.atBottomCenterOf(block),stalk,mine))return true;
            }
        }
        return false;
    }
    boolean startAt(ServerPlayer p,Vec3 point,boolean stalk,boolean mine){
        if(active.containsKey(p.getUUID())||!eligible(p)||!supported(p,point,mine))return false;
        float facing=facing(point,p.position());
        int id=nextId--;
        p.connection.send(new ClientboundAddEntityPacket(id,UUID.randomUUID(),point.x,point.y,point.z,
            0f,facing,Objects.requireNonNull(BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace(mine?"husk":"enderman"))),0,Vec3.ZERO,facing));
        active.put(p.getUUID(),new Ghost(id,p,p.level(),point,0,0,stalk,mine,-1,0));
        return true;
    }
    Vec3 point(ServerPlayer p){var g=active.get(p.getUUID());return g==null?null:g.point();}
    private static boolean eligible(ServerPlayer p){return p.isAlive()&&!p.isRemoved()&&!p.isCreative()&&!p.isSpectator();}
    private static boolean supported(ServerPlayer p,Vec3 point,boolean mine){
        var level=p.level();var pos=BlockPos.containing(point);
        double height=mine?1.95:2.9;
        var box=new AABB(point.x-.3,point.y,point.z-.3,point.x+.3,point.y+height,point.z+.3);
        if(level.isOutsideBuildHeight(pos.below())||level.isOutsideBuildHeight(pos.above(mine?1:2)))return false;
        for(int x=(int)Math.floor(box.minX);x<=(int)Math.floor(box.maxX);x++)for(int z=(int)Math.floor(box.minZ);z<=(int)Math.floor(box.maxZ);z++)
            if(!level.hasChunkAt(x,z))return false;
        return level.getBlockState(pos.below()).isSolidRender()&&level.getFluidState(pos).isEmpty()
            &&level.getFluidState(pos.above()).isEmpty()&&(!mine||level.getBrightness(LightLayer.SKY,pos)==0)
            &&level.noCollision(box);
    }
    private static float facing(Vec3 from,Vec3 to){return (float)Math.toDegrees(Math.atan2(-(to.x-from.x),to.z-from.z));}
    private static Vec3 step(ServerPlayer p,Vec3 from,boolean flee,boolean mine){
        Vec3 difference=p.position().subtract(from);
        Vec3 flat=new Vec3(difference.x,0,difference.z);
        if(flat.lengthSqr()<.01)return from;
        Vec3 direction=flat.normalize().scale(flee?-.36:.24);
        for(double turn:new double[]{0,.65,-.65}){
            Vec3 offset=new Vec3(direction.x*Math.cos(turn)-direction.z*Math.sin(turn),0,direction.x*Math.sin(turn)+direction.z*Math.cos(turn));
            Vec3 next=from.add(offset);
            if(supported(p,next,mine))return next;
        }
        return from;
    }
    private static void move(Ghost g,Vec3 point,boolean flee){
        var p=g.player();float yaw=flee?facing(p.position(),point):facing(point,p.position());
        p.connection.send(ClientboundTeleportEntityPacket.teleport(g.id(),new PositionMoveRotation(point,Vec3.ZERO,yaw,0),Set.of(),true));
    }
    void tick(List<ServerPlayer> players, ChaseEncounter chases) {
        if(active.isEmpty())return;
        var it=active.entrySet().iterator();
        while(it.hasNext()){
            var e=it.next();var g=e.getValue();var p=g.player();
            if(!players.contains(p)){
                // Respawn replaces ServerPlayer but retains the network connection.
                // Remove the viewer-only entity from that exact session; never send it to a fresh login.
                var replacement=MimicEncounter.replacementViewer(p,players);
                if(replacement!=null)replacement.connection.send(new ClientboundRemoveEntitiesPacket(g.id()));
                it.remove();continue;
            }
            if(p.level()!=g.level()){
                p.connection.send(new ClientboundRemoveEntitiesPacket(g.id()));
                it.remove();continue;
            }
            if(!eligible(p)||!supported(p,g.point(),g.mine())){
                p.connection.send(new ClientboundRemoveEntitiesPacket(g.id()));it.remove();continue;
            }
            var target=g.point().add(0,1.5,0);
            var delta=target.subtract(p.getEyePosition());
            double distance=delta.lengthSqr();
            var pos=BlockPos.containing(g.point());
            if(!p.level().hasChunkAt(pos.getX(),pos.getZ())){
                p.connection.send(new ClientboundRemoveEntitiesPacket(g.id()));
                it.remove();continue;
            }
            boolean looking=distance>0 && p.getLookAngle().dot(delta.normalize())>.96;
            boolean visible=(looking||distance<=64) && p.level().clip(new ClipContext(p.getEyePosition(),target,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p)).getType()==HitResult.Type.MISS;
            int seen=looking&&visible?g.seen()+1:0;
            var action=WatcherPolicy.decide(g.age(),distance,seen,visible,g.stalk(),p.isAlive()&&!p.isCreative()&&!p.isSpectator());
            if(g.fleeAge()>=0&&action!=WatcherPolicy.Action.CLOSE){
                if(action==WatcherPolicy.Action.EXPIRE||WatcherPolicy.fleeEnds(g.fleeAge(),g.blocked(),distance)){
                    p.connection.send(new ClientboundRemoveEntitiesPacket(g.id()));it.remove();continue;
                }
                Vec3 point=g.point();int blocked=g.blocked();
                if(g.fleeAge()%2==0){
                    var next=step(p,point,true,g.mine());
                    if(next.equals(point))blocked++;else{point=next;blocked=0;move(g,point,true);}
                }
                e.setValue(new Ghost(g.id(),p,g.level(),point,g.age()+1,0,g.stalk(),g.mine(),g.fleeAge()+1,blocked));
                continue;
            }
            if(WatcherPolicy.startsFlee(g.mine(),action)){
                e.setValue(new Ghost(g.id(),p,g.level(),g.point(),g.age()+1,0,g.stalk(),g.mine(),0,0));
                continue;
            }
            if(action!=WatcherPolicy.Action.WAIT){
                p.connection.send(new ClientboundRemoveEntitiesPacket(g.id()));
                it.remove();
                if(action==WatcherPolicy.Action.CLOSE || action==WatcherPolicy.Action.SPOTTED){
                    boolean close=action==WatcherPolicy.Action.CLOSE;
                    if(g.mine()&&close){
                        if(RNG.nextBoolean()&&chases.start(p,g.point()))continue;
                        var blind=BuiltInRegistries.MOB_EFFECT.getOrThrow(ResourceKey.create(Registries.MOB_EFFECT,Identifier.withDefaultNamespace("blindness")));
                        if(!p.hasEffect(blind))p.addEffect(new MobEffectInstance(blind,10,2,false,false));
                        p.connection.send(new ClientboundSoundPacket(Holder.direct(SoundEvents.AMBIENT_CAVE.value()),SoundSource.AMBIENT,g.point().x,g.point().y,g.point().z,.7f,.65f,RNG.nextLong()));
                        continue;
                    }
                    if(!g.mine()&&RNG.nextInt(3)==0)chases.start(p,g.point());
                    var effect=BuiltInRegistries.MOB_EFFECT.getOrThrow(ResourceKey.create(Registries.MOB_EFFECT,Identifier.withDefaultNamespace(close?"blindness":"darkness")));
                    if(!p.hasEffect(effect))p.addEffect(new MobEffectInstance(effect,close?100:60,0,false,false));
                    p.connection.send(new ClientboundSoundPacket(Holder.direct(SoundEvents.AMBIENT_CAVE.value()),SoundSource.AMBIENT,g.point().x,g.point().y,g.point().z,.7f,.65f,RNG.nextLong()));
                }
            }else{
                Vec3 point=g.point();
                if(WatcherPolicy.canApproach(g.stalk(),looking&&visible,g.age(),distance)){
                    Vec3 next=step(p,point,false,g.mine());
                    if(!next.equals(point)){point=next;move(g,point,false);}
                }
                e.setValue(new Ghost(g.id(),p,g.level(),point,g.age()+1,seen,g.stalk(),g.mine(),-1,0));
            }
        }
    }
    boolean hasWatcher(ServerPlayer p){var g=active.get(p.getUUID());return g!=null&&g.player()==p&&g.level()==p.level();}
    void restoreAll(){for(var g:active.values())if(g.player().level()==g.level())g.player().connection.send(new ClientboundRemoveEntitiesPacket(g.id()));active.clear();}
    void clear(){active.clear();nextId=-1;}
}
