package dev.unwritten;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

/** The independent atmospheric layer: the player's old route becomes a private echo. */
final class MemoryHaunts {
    private static final int STEP_INTERVAL=18;
    private record Echo(ServerPlayer player,ServerLevel level,List<MemoryTrail.Point> path,int age){}
    private final Map<UUID,Echo> active=new HashMap<>();

    boolean busy(ServerPlayer p){return active.containsKey(p.getUUID());}
    void observe(ServerPlayer p,PlayerHistory history) {
        history.trail().second();
        history.trail().observe(point(p));
    }
    boolean maybeStart(ServerPlayer p,PlayerHistory history,int pressure,boolean alone,boolean blocked) {
        if(blocked||busy(p)||!alone||!history.trail().ready()||!eligible(p))return false;
        int familiarity=history.familiarity(PlayerHistory.Area.at(p.level().dimension().identifier().toString(),
                p.blockPosition().getX(),p.blockPosition().getZ()));
        if(familiarity<2||pressure<60&&familiarity<3||p.getRandom().nextInt(100)!=0)return false;
        return start(p,history);
    }
    boolean start(ServerPlayer p,PlayerHistory history) {
        if(busy(p)||!eligible(p)||!history.trail().ready())return false;
        double yaw=Math.toRadians(p.getYRot());
        var path=history.trail().replay(point(p),-Math.sin(yaw),Math.cos(yaw));
        if(path.isEmpty()||path.stream().anyMatch(pos->!p.level().hasChunkAt(pos.x(),pos.z())))return false;
        history.trail().started(180+p.getRandom().nextInt(181));
        active.put(p.getUUID(),new Echo(p,p.level(),path,0));
        return true;
    }
    void tick(List<ServerPlayer> players,Predicate<ServerPlayer> directThreat) {
        var it=active.entrySet().iterator();
        while(it.hasNext()) {
            var entry=it.next();var echo=entry.getValue();var p=echo.player();
            if(!players.contains(p)||!eligible(p)||p.level()!=echo.level()||directThreat.test(p)) {it.remove();continue;}
            if(echo.age()%STEP_INTERVAL==0) {
                int index=echo.age()/STEP_INTERVAL;
                if(index>=echo.path().size()){it.remove();continue;}
                var at=echo.path().get(index);
                if(!p.level().hasChunkAt(at.x(),at.z())||p.distanceToSqr(at.x()+.5,at.y(),at.z()+.5)>1024){it.remove();continue;}
                // Original positions, not sounds that follow the current camera.
                var sound=p.level().canSeeSky(new net.minecraft.core.BlockPos(at.x(),at.y(),at.z()))
                        ?SoundEvents.GRASS_STEP:SoundEvents.STONE_STEP;
                p.connection.send(new ClientboundSoundPacket(Holder.direct(sound),SoundSource.AMBIENT,
                        at.x()+.5,at.y()+.1,at.z()+.5,.65f+index*.1f,.88f+index*.04f,p.getRandom().nextLong()));
            }
            entry.setValue(new Echo(p,echo.level(),echo.path(),echo.age()+1));
        }
    }
    private static MemoryTrail.Point point(ServerPlayer p){
        var pos=p.blockPosition();return new MemoryTrail.Point(p.level().dimension().identifier().toString(),pos.getX(),pos.getY(),pos.getZ());
    }
    private static boolean eligible(ServerPlayer p){return p.isAlive()&&!p.isCreative()&&!p.isSpectator()&&!p.isRemoved();}
    void clear(){active.clear();}
}
