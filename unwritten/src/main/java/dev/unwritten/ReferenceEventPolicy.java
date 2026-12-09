package dev.unwritten;
import java.util.*;
import static dev.unwritten.HorrorDirector.Event.*;
/** Expanded reference-inspired events; context rules stay independent of Minecraft. */
final class ReferenceEventPolicy {
 private static final List<HorrorDirector.Event> ALL=List.of(PHANTOM_DISC_11, PHANTOM_DISC_13, HEARTBEAT, GLITCH_ERROR, BEHIND_TITLE, NULL_LINE, HELP_FRAME, OBFUSCATED_CHAT, CURIOUS_INTEGRITY, UNEXPECTED_DISC, HUNGER, LEAVE_EFFECT, SUDDEN_FIRE, FALSE_LIGHTNING, FLOATING_BEDROCK, PHANTOM_WATER, PHANTOM_LAVA, GHOST_BLOCKS, FALSE_HOLE, FALSE_CHUNK, GOD_REWARD, GOD_WARNING, PSST, CAVE_WHISPER, RUN_TITLE, KEEP_PLAYING, RESET_ROTATION, MADNESS_TURN, UNEXPECTED_STICK, EXPERIENCE_GLITCH, UNSEEN_DAMAGE, EYES, NULL_PARTICLES, RANDOM_SONG, PHANTOM_NETHERRACK, PHANTOM_REDSTONE, FALSE_RAIN, COORDINATE_CLUE, FAKE_REJOIN, GIFT);
 static List<HorrorDirector.Event> all(){return ALL;}
 static List<HorrorDirector.Event> eligible(int stage,int karma,boolean present,HorrorDirector.Environment env){
  var out=new ArrayList<HorrorDirector.Event>();
  out.addAll(List.of(HEARTBEAT,PHANTOM_DISC_13,PSST));
  if(stage>=2)out.addAll(List.of(PHANTOM_DISC_11,BEHIND_TITLE,FLOATING_BEDROCK,PHANTOM_WATER,UNEXPECTED_DISC,UNEXPECTED_STICK,CAVE_WHISPER,PHANTOM_NETHERRACK,PHANTOM_REDSTONE));
  if(stage>=3)out.addAll(List.of(GLITCH_ERROR,HELP_FRAME,OBFUSCATED_CHAT,HUNGER,GHOST_BLOCKS,FALSE_LIGHTNING,RESET_ROTATION,EXPERIENCE_GLITCH,EYES,KEEP_PLAYING,FAKE_REJOIN));
  if(stage>=4)out.addAll(List.of(LEAVE_EFFECT,PHANTOM_LAVA,FALSE_HOLE,FALSE_CHUNK,RUN_TITLE,MADNESS_TURN,UNSEEN_DAMAGE,RANDOM_SONG));
  if(stage>=3&&env==HorrorDirector.Environment.OVERWORLD)out.add(FALSE_RAIN);
  if(stage>=3&&present)out.addAll(List.of(NULL_LINE,CURIOUS_INTEGRITY,NULL_PARTICLES,COORDINATE_CLUE));
  if(stage>=4&&present&&karma>=0)out.add(GIFT);
  if(stage>=3&&karma<=-20)out.add(SUDDEN_FIRE);
  if(stage>=2&&karma>=15)out.add(GOD_REWARD);
  if(stage>=2&&karma<=-15)out.add(GOD_WARNING);
  return out;
 }
 private ReferenceEventPolicy(){}
}
