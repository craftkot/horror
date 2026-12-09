package dev.unwritten;
import java.util.*;
import java.io.*;
/** Server-side policy; game adapter supplies observations once per second. */
public final class HorrorDirector {
 public enum Environment { OVERWORLD, HELP, SACRIFICE, OTHER }
 public enum Event { FOOTSTEPS, DISTANT_SILHOUETTE, ECHO, FALSE_PRESENCE, LOCAL_ANOMALY, BREATH, DOOR, TEXT, NULL_NEAR, NULL_WHISPER, MIMIC, NULL_TITLE, COORDS, FREEZE_SKY, FALSE_TIME, FALSE_JOIN, FALSE_KICK, FALSE_LEAVE, SACRIFICE, KNOCK, FALSE_MINING, BEHIND, PHANTOM_GATE, FALSE_BARRICADE, HELP_CALL, SACRIFICE_PROCESSION, NULL_ECHO, COOP_WITNESS, PHANTOM_DISC_11, PHANTOM_DISC_13, HEARTBEAT, GLITCH_ERROR, BEHIND_TITLE, NULL_LINE, HELP_FRAME, OBFUSCATED_CHAT, CURIOUS_INTEGRITY, UNEXPECTED_DISC, HUNGER, LEAVE_EFFECT, SUDDEN_FIRE, FALSE_LIGHTNING, FLOATING_BEDROCK, PHANTOM_WATER, PHANTOM_LAVA, GHOST_BLOCKS, FALSE_HOLE, FALSE_CHUNK, GOD_REWARD, GOD_WARNING, PSST, CAVE_WHISPER, RUN_TITLE, KEEP_PLAYING, RESET_ROTATION, MADNESS_TURN, UNEXPECTED_STICK, EXPERIENCE_GLITCH, UNSEEN_DAMAGE, EYES, NULL_PARTICLES, RANDOM_SONG, PHANTOM_NETHERRACK, PHANTOM_REDSTONE, FALSE_RAIN, COORDINATE_CLUE, FAKE_REJOIN, GIFT }
 public record Observation(boolean dark,boolean alone,boolean underground,boolean safe,int moralDelta,Environment environment) {
  public Observation{Objects.requireNonNull(environment,"environment");}
  public Observation(boolean dark,boolean alone,boolean underground,boolean safe,int moralDelta){this(dark,alone,underground,safe,moralDelta,Environment.OVERWORLD);}
  public Observation(boolean dark,boolean alone,boolean underground,boolean safe,int moralDelta,boolean overworld){this(dark,alone,underground,safe,moralDelta,overworld?Environment.OVERWORLD:Environment.OTHER);}
 }
 public record Decision(Event event, int stage) {}
 private final Random random;
 private int pressure, karma, cooldown, quiet=120;
 private Event last;
 private int bonemealUses;
 private int sleepCooldown;
 private boolean nullPresent;
 private int mineCooldown;
 private boolean helpBuilt;
 public record RitualSite(int x,int y,int z){}
 private RitualSite ritualSite;
 private boolean ritualHeard;
 public enum Sleep { ALLOW, GUILT, WATCHED, CALL }
 public HorrorDirector(long seed){random=new Random(seed);}
 public Optional<Decision> tick(Observation o){return tick(o,true);}
 public Optional<Decision> tick(Observation o,boolean allowEvents){return tick(o,allowEvents,2);}
 public Optional<Decision> tick(Observation o,boolean allowEvents,int players){
  int speed=players==2?1:2;
  karma=Math.clamp(karma+Math.clamp(o.moralDelta(),-10,10),-100,100);
  int environmentPressure=switch(o.environment()){case HELP->1;case SACRIFICE->2;default->0;};
  int gain=1+(o.dark()?2:0)+(o.alone()?1:0)+(o.underground()?1:0)+environmentPressure;
  // Light and familiarity slow escalation but never disable the horror director.
  int delta=o.safe()?(pressure>600?-Math.min(2,pressure-600):Math.min(speed,600-pressure)):gain*speed;
  pressure=Math.clamp(pressure+delta,0,1000);
  if(cooldown>0) cooldown=Math.max(0,cooldown-speed);
  if(sleepCooldown>0)sleepCooldown--;
  if(mineCooldown>0)mineCooldown--;
  if(quiet>0){
   quiet=Math.min(quiet,players>=2?1:10);
   if(quiet>1){quiet--;return Optional.empty();}
   if(!allowEvents)return Optional.empty();
   quiet=0;pressure=Math.max(60,pressure);
   last=random.nextBoolean()?Event.FOOTSTEPS:Event.BREATH;
   cooldown=45+random.nextInt(76);
   return Optional.of(new Decision(last,1));
  }
  if(!allowEvents||cooldown>0||pressure<60)return Optional.empty();
  int stage=Math.min(5,1+pressure/200);
  double environmentMultiplier=switch(o.environment()){case HELP->1.10;case SACRIFICE->1.25;default->1.0;};
  if(random.nextDouble()>0.008*stage*(1.0-karma/250.0)*environmentMultiplier*speed*(o.safe()?.55:1.0))return Optional.empty();
  var choices=new ArrayList<>(List.of(Event.FOOTSTEPS,Event.ECHO,Event.BREATH,Event.DOOR));
  if(stage>=2)choices.add(Event.DISTANT_SILHOUETTE);
  if(PresenceSequencePolicy.eligible(PresenceSequencePolicy.Kind.KNOCK,o.underground(),o.alone(),nullPresent,stage))choices.add(Event.KNOCK);
  if(PresenceSequencePolicy.eligible(PresenceSequencePolicy.Kind.FALSE_MINING,o.underground(),o.alone(),nullPresent,stage))choices.add(Event.FALSE_MINING);
  if(PresenceSequencePolicy.eligible(PresenceSequencePolicy.Kind.BEHIND,o.underground(),o.alone(),nullPresent,stage))choices.add(Event.BEHIND);
  if(PresenceSequencePolicy.eligible(PresenceSequencePolicy.Kind.HELP_CALL,o.underground(),o.alone(),nullPresent,stage,o.environment()))choices.add(Event.HELP_CALL);
  if(PresenceSequencePolicy.eligible(PresenceSequencePolicy.Kind.SACRIFICE_PROCESSION,o.underground(),o.alone(),nullPresent,stage,o.environment()))choices.add(Event.SACRIFICE_PROCESSION);
  if(PresenceSequencePolicy.eligible(PresenceSequencePolicy.Kind.NULL_ECHO,o.underground(),o.alone(),nullPresent,stage,o.environment()))choices.add(Event.NULL_ECHO);
  if(PresenceSequencePolicy.coopEligible(o.alone(),nullPresent,stage))choices.add(Event.COOP_WITNESS);
  if(stage>=3){choices.add(Event.FALSE_PRESENCE);choices.add(Event.TEXT);choices.add(Event.FALSE_TIME);}
  if(VisualAnomalyPolicy.allowed(VisualAnomalyPolicy.Kind.GATE,o.underground(),o.alone(),stage))choices.add(Event.PHANTOM_GATE);
  if(VisualAnomalyPolicy.allowed(VisualAnomalyPolicy.Kind.BARRICADE,o.underground(),o.alone(),stage))choices.add(Event.FALSE_BARRICADE);
  if(stage>=4)choices.add(Event.FREEZE_SKY);
  if(stage>=4){choices.add(Event.LOCAL_ANOMALY);choices.add(Event.NULL_NEAR);}
  if(nullPresent){choices.add(Event.NULL_WHISPER);choices.add(Event.NULL_TITLE);choices.add(Event.COORDS);}
  if(nullPresent&&stage>=4){choices.add(Event.MIMIC);choices.add(Event.FALSE_JOIN);choices.add(Event.FALSE_LEAVE);}
  if(nullPresent&&stage>=5)choices.add(Event.FALSE_KICK);
  if(stage>=4&&karma<=-25&&ritualSite==null&&o.environment()==Environment.OVERWORLD)choices.add(Event.SACRIFICE);
  choices.addAll(ReferenceEventPolicy.eligible(stage,karma,nullPresent,o.environment()));
  if(choices.size()>1)choices.remove(last);
  last=choices.get(random.nextInt(choices.size()));
  if(last==Event.NULL_NEAR)nullPresent=true;
  cooldown=45+random.nextInt(76);
  pressure=Math.max(0,pressure-35);
  return Optional.of(new Decision(last,stage));
 }
 public Optional<RitualSite> ritualSite(){return Optional.ofNullable(ritualSite);}
 public void rememberRitual(RitualSite site){if(ritualSite==null)ritualSite=Objects.requireNonNull(site);}
 public boolean ritualHeard(){return ritualHeard;}
 public void markRitualHeard(){if(ritualSite!=null)ritualHeard=true;}
 public boolean helpBuilt(){return helpBuilt;}
 public void markHelpBuilt(){helpBuilt=true;}
 public boolean mineReady(){return mineCooldown==0;}
 public void mineStarted(){mineCooldown=MinePolicy.COOLDOWN_SECONDS;}
 public boolean nullPresent(){return nullPresent;}
 public Sleep sleep(boolean watched){
  if(sleepCooldown>0)return Sleep.ALLOW;
  Sleep result=watched?Sleep.WATCHED:karma<0?Sleep.GUILT:karma>0&&random.nextInt(10)==0?Sleep.CALL:Sleep.ALLOW;
  if(result!=Sleep.ALLOW)sleepCooldown=180;
  return result;
 }
 public void bonemeal(){if(++bonemealUses>=5){bonemealUses=0;adjustKarma(1);}}
 public void tame(){adjustKarma(1);}
 public void trample(){adjustKarma(-5);}
 public void explosion(){adjustKarma(-3);}
 public void adjustKarma(int delta){karma=Math.clamp(karma+Math.clamp(delta,-100,100),-100,100);}
 public void write(DataOutput out)throws IOException{
  out.writeInt(7);out.writeInt(pressure);out.writeInt(karma);out.writeInt(cooldown);out.writeInt(quiet);
  out.writeUTF(last==null?"":last.name());out.writeInt(bonemealUses);out.writeInt(sleepCooldown);out.writeBoolean(nullPresent);out.writeInt(mineCooldown);out.writeBoolean(helpBuilt);
  out.writeBoolean(ritualSite!=null);if(ritualSite!=null){out.writeInt(ritualSite.x());out.writeInt(ritualSite.y());out.writeInt(ritualSite.z());}out.writeBoolean(ritualHeard);
 }
 public static HorrorDirector read(DataInput in,long seed)throws IOException{
  int version=in.readInt();if(version<1||version>7)throw new IOException("Unknown director version");
  var d=new HorrorDirector(seed);
  d.pressure=in.readInt();d.karma=in.readInt();d.cooldown=in.readInt();d.quiet=in.readInt();
  if(d.pressure<0||d.pressure>1000||Math.abs((long)d.karma)>100||d.cooldown<0||d.cooldown>120||d.quiet<0||d.quiet>120)throw new IOException("Invalid director state");
  var name=in.readUTF();
  try{d.last=name.isEmpty()?null:Event.valueOf(name);}catch(IllegalArgumentException ex){throw new IOException("Invalid event",ex);}
  if(version>=2){d.bonemealUses=in.readInt();if(d.bonemealUses<0||d.bonemealUses>=5)throw new IOException("Invalid bonemeal counter");}
  if(version>=3){d.sleepCooldown=in.readInt();if(d.sleepCooldown<0||d.sleepCooldown>180)throw new IOException("Invalid sleep cooldown");}
  if(version>=4)d.nullPresent=in.readBoolean();
  if(version>=5){d.mineCooldown=in.readInt();if(d.mineCooldown<0||d.mineCooldown>MinePolicy.COOLDOWN_SECONDS)throw new IOException("Invalid mine cooldown");}
  if(version>=6)d.helpBuilt=in.readBoolean();
  if(version>=7){if(in.readBoolean())d.ritualSite=new RitualSite(in.readInt(),in.readInt(),in.readInt());d.ritualHeard=in.readBoolean();if(d.ritualHeard&&d.ritualSite==null)throw new IOException("Ritual completion without site");}
  return d;
 }
 public int pressure(){return pressure;}
 public int karma(){return karma;}
}
