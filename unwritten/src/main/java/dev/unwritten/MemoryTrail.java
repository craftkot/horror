package dev.unwritten;

import java.io.*;
import java.util.*;

/** Bounded, local-world-only movement memory for contextual atmospheric horror. */
final class MemoryTrail {
    static final int CAPACITY=96, INITIAL_QUIET=120, MAX_COOLDOWN=360;
    static final int REVEAL_AT=36, VISUAL_LIFETIME=24, LOOK_TICKS=3;
    static boolean visualVariant(int familiarity,int pressure,double roll){
        return familiarity>=3&&pressure>=120&&Double.isFinite(roll)&&roll>=0&&roll<.35;
    }
    static boolean visualEnds(int age,int looked,boolean eligible){return !eligible||age>=REVEAL_AT+VISUAL_LIFETIME||looked>=LOOK_TICKS;}
    record Point(String dimension,int x,int y,int z) {
        Point {
            Objects.requireNonNull(dimension);
            if(dimension.length()>256||!dimension.matches("[a-z0-9_.-]+:[a-z0-9/._-]+")
                    ||Math.abs((long)x)>30_000_000L||Math.abs((long)z)>30_000_000L||y< -4096||y>4096)
                throw new IllegalArgumentException("Invalid route point");
        }
        double distanceSquared(Point p) {
            double dx=(double)x-p.x,dy=(double)y-p.y,dz=(double)z-p.z;
            return dx*dx+dy*dy+dz*dz;
        }
    }
    private final ArrayList<Point> points=new ArrayList<>();
    private int cooldown=INITIAL_QUIET;

    void observe(Point point) {
        if(!points.isEmpty()) {
            Point previous=points.getLast();
            if(previous.dimension.equals(point.dimension)&&previous.distanceSquared(point)<9) return;
        }
        if(points.size()==CAPACITY) points.removeFirst();
        points.add(point);
    }
    void second() { second(1); }
    void second(int speed) { cooldown=Math.max(0,cooldown-speed); }
    boolean ready() { return cooldown==0; }
    void started(int seconds) { cooldown=Math.clamp(seconds,180,MAX_COOLDOWN); }
    int size() { return points.size(); }
    int cooldown() { return cooldown; }

    /** Three contiguous old positions in their recorded order, behind the player's current view. */
    List<Point> replay(Point player,double forwardX,double forwardZ) {
        if(!Double.isFinite(forwardX)||!Double.isFinite(forwardZ))return List.of();
        double len=Math.hypot(forwardX,forwardZ);
        if(len<.01)return List.of();
        forwardX/=len;forwardZ/=len;
        // Never replay the four newest samples. A return to a familiar route matters.
        for(int start=points.size()-7;start>=0;start--) {
            Point a=points.get(start),b=points.get(start+1),c=points.get(start+2);
            if(!player.dimension.equals(a.dimension)||!a.dimension.equals(b.dimension)||!b.dimension.equals(c.dimension))continue;
            if(!adjacent(a,b)||!adjacent(b,c))continue;
            if(a.distanceSquared(c)<9)continue;
            if(behind(player,a,forwardX,forwardZ)&&behind(player,b,forwardX,forwardZ)&&behind(player,c,forwardX,forwardZ))
                return List.of(a,b,c);
        }
        return List.of();
    }
    private static boolean adjacent(Point a,Point b) {
        double d=a.distanceSquared(b);return d>=9&&d<=144;
    }
    private static boolean behind(Point player,Point candidate,double fx,double fz) {
        double dx=(double)candidate.x-player.x,dz=(double)candidate.z-player.z;
        double horizontal=Math.hypot(dx,dz),distance=player.distanceSquared(candidate);
        return distance>=36&&distance<=576&&horizontal>=5&&Math.abs(candidate.y-player.y)<=6
                &&(dx*fx+dz*fz)/horizontal<-.15;
    }

    void write(DataOutput out)throws IOException {
        out.writeInt(cooldown);out.writeInt(points.size());
        for(Point p:points){out.writeUTF(p.dimension);out.writeInt(p.x);out.writeInt(p.y);out.writeInt(p.z);}
    }
    static MemoryTrail read(DataInput in)throws IOException {
        var trail=new MemoryTrail();
        int cooldown=in.readInt(),count=in.readInt();
        if(cooldown<0||cooldown>MAX_COOLDOWN||count<0||count>CAPACITY)throw new IOException("Invalid route memory");
        trail.cooldown=cooldown;
        try{for(int i=0;i<count;i++)trail.points.add(new Point(in.readUTF(),in.readInt(),in.readInt(),in.readInt()));}
        catch(IllegalArgumentException ex){throw new IOException("Invalid route point",ex);}
        return trail;
    }
}
