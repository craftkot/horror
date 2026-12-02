package dev.unwritten;
import java.util.*;
import java.io.*;
/** Bounded, per-player memory of visited areas and repeated routines. */
public final class PlayerHistory {
 public record Area(String dimension,int x,int z) {
  public Area { Objects.requireNonNull(dimension); }
  public static Area at(String dimension,int x,int z){return new Area(dimension,Math.floorDiv(x,32),Math.floorDiv(z,32));}
 }
 public record Bed(String dimension,int x,int y,int z){public Bed{Objects.requireNonNull(dimension);}}
 /**
  * Exact origin to restore after a future mod-owned dimension trip.
  * This is data only: game code must still validate the destination world,
  * build height, collision and a safe standing position before teleporting.
  */
 public record ReturnAnchor(String dimension,double x,double y,double z,float yaw,float pitch){
  public ReturnAnchor {
   Objects.requireNonNull(dimension,"dimension");
   if(dimension.length()>256||!dimension.matches("[a-z0-9_.-]+:[a-z0-9/._-]+"))
    throw new IllegalArgumentException("Invalid return dimension id");
   if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)||
      Math.abs(x)>30_000_000d||Math.abs(z)>30_000_000d||y< -4096d||y>4096d)
    throw new IllegalArgumentException("Invalid return position");
   if(!Float.isFinite(yaw)||!Float.isFinite(pitch)||pitch< -90f||pitch>90f)
    throw new IllegalArgumentException("Invalid return rotation");
  }
 }
 private final LinkedHashMap<Area,Integer> visits=new LinkedHashMap<>(16,.75f,true);
 private Bed bed;
 private ReturnAnchor returnAnchor;
 private boolean returnRecoveryPending;
 private MemoryTrail trail=new MemoryTrail();
 public enum Landmark { MEMORIAL, GATE }
 private final EnumSet<Landmark> landmarks=EnumSet.noneOf(Landmark.class);
 public boolean discover(Landmark landmark){return landmarks.add(Objects.requireNonNull(landmark));}
 public boolean discovered(Landmark landmark){return landmarks.contains(landmark);}
 public boolean allLandmarks(){return landmarks.size()==Landmark.values().length;}
 private final EnumSet<ShrineTrialPolicy.Kind> completedTrials=EnumSet.noneOf(ShrineTrialPolicy.Kind.class);
 private boolean epilogueSeen;
 boolean completeTrial(ShrineTrialPolicy.Kind kind){return completedTrials.add(Objects.requireNonNull(kind));}
 boolean completedTrial(ShrineTrialPolicy.Kind kind){return completedTrials.contains(kind);}
 boolean epilogueReady(){return allLandmarks()&&completedTrials.size()==2&&returnAnchor==null&&!epilogueSeen;}
 boolean epilogueSeen(){return epilogueSeen;}
 boolean completeEpilogue(){if(!epilogueReady())return false;epilogueSeen=true;return true;}
 MemoryTrail trail(){return trail;}
 public void rememberBed(Bed value){bed=Objects.requireNonNull(value);}
 public Optional<Bed> bed(){return Optional.ofNullable(bed);}
 /** Keeps the first origin until a successful return explicitly clears it. */
 public boolean rememberReturnAnchor(ReturnAnchor value){
  Objects.requireNonNull(value);
  if(returnAnchor!=null)return false;
  returnAnchor=value;
  return true;
 }
 public Optional<ReturnAnchor> returnAnchor(){return Optional.ofNullable(returnAnchor);}
 /** Persisted intent to finish the return after a story death, including across logout/restart. */
 public boolean returnRecoveryPending(){return returnRecoveryPending;}
 public boolean markReturnRecoveryPending(){
  if(returnAnchor==null)return false;
  returnRecoveryPending=true;
  return true;
 }
 /** Call only after a dimension transfer to the saved origin actually succeeds. */
 public Optional<ReturnAnchor> clearReturnAnchor(){
  var previous=returnAnchor;
  returnAnchor=null;
  returnRecoveryPending=false;
  return Optional.ofNullable(previous);
 }
 private Area current;
 private int dwell;
 public void observe(Area area){
  if(!area.equals(current)){current=area;dwell=0;visits.merge(area,1,(a,b)->Math.min(10000,a+b));}
  else dwell=Math.min(100000,dwell+1);
  while(visits.size()>256)visits.remove(visits.keySet().iterator().next());
 }
 public int familiarity(Area area){return visits.getOrDefault(area,0);}
 public int dwell(){return dwell;}
 public void write(DataOutput out)throws IOException{
  out.writeInt(7);out.writeInt(visits.size());
  for(var e:visits.entrySet()){out.writeUTF(e.getKey().dimension());out.writeInt(e.getKey().x());out.writeInt(e.getKey().z());out.writeInt(e.getValue());}
  out.writeBoolean(bed!=null);
  if(bed!=null){out.writeUTF(bed.dimension());out.writeInt(bed.x());out.writeInt(bed.y());out.writeInt(bed.z());}
  out.writeBoolean(returnAnchor!=null);
  if(returnAnchor!=null){
   out.writeUTF(returnAnchor.dimension());out.writeDouble(returnAnchor.x());out.writeDouble(returnAnchor.y());out.writeDouble(returnAnchor.z());
   out.writeFloat(returnAnchor.yaw());out.writeFloat(returnAnchor.pitch());
  }
  trail.write(out);
  out.writeByte((discovered(Landmark.MEMORIAL)?1:0)|(discovered(Landmark.GATE)?2:0));
  out.writeByte((completedTrial(ShrineTrialPolicy.Kind.HELP)?1:0)|(completedTrial(ShrineTrialPolicy.Kind.SACRIFICE)?2:0)|(epilogueSeen?4:0));
  out.writeBoolean(returnRecoveryPending);
 }
 public static PlayerHistory read(DataInput in)throws IOException{
  int version=in.readInt();if(version<1||version>7)throw new IOException("Unknown history version");
  int count=in.readInt();if(count<0||count>256)throw new IOException("Invalid history size");
  var h=new PlayerHistory();
  for(int i=0;i<count;i++){var a=new Area(in.readUTF(),in.readInt(),in.readInt());int v=in.readInt();if(v<1||v>10000)throw new IOException("Invalid visits");h.visits.put(a,v);}
  if(version>=2&&in.readBoolean())h.bed=new Bed(in.readUTF(),in.readInt(),in.readInt(),in.readInt());
  if(version>=3&&in.readBoolean()){
   try{
    h.returnAnchor=new ReturnAnchor(in.readUTF(),in.readDouble(),in.readDouble(),in.readDouble(),in.readFloat(),in.readFloat());
   }catch(IllegalArgumentException ex){throw new IOException("Invalid return anchor",ex);}
  }
  if(version>=4)h.trail=MemoryTrail.read(in);
  if(version>=5){int bits=in.readUnsignedByte();if(bits>3)throw new IOException("Invalid landmark flags");if((bits&1)!=0)h.discover(Landmark.MEMORIAL);if((bits&2)!=0)h.discover(Landmark.GATE);}
  if(version>=6){
   int bits=in.readUnsignedByte();
   if(bits>7||((bits&4)!=0&&((bits&3)!=3||!h.allLandmarks())))throw new IOException("Invalid story progress");
   if((bits&1)!=0)h.completeTrial(ShrineTrialPolicy.Kind.HELP);
   if((bits&2)!=0)h.completeTrial(ShrineTrialPolicy.Kind.SACRIFICE);
   h.epilogueSeen=(bits&4)!=0;
  }
  if(version>=7){
   h.returnRecoveryPending=in.readBoolean();
   if(h.returnRecoveryPending&&h.returnAnchor==null)throw new IOException("Pending story recovery without a return anchor");
  }
  return h;
 }
}
