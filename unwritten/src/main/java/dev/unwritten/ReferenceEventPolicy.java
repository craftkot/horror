package dev.unwritten;
import java.util.*;
import static dev.unwritten.HorrorDirector.Event.*;
/** Expanded reference-inspired events; context rules stay independent of Minecraft. */
final class ReferenceEventPolicy {
 private static final List<HorrorDirector.Event> ALL=List.of(PHANTOM_DISC_11, PHANTOM_DISC_13, HEARTBEAT, GLITCH_ERROR, BEHIND_TITLE, NULL_LINE, HELP_FRAME, OBFUSCATED_CHAT, CURIOUS_INTEGRITY, UNEXPECTED_DISC, HUNGER, LEAVE_EFFECT, SUDDEN_FIRE, FALSE_LIGHTNING, FLOATING_BEDROCK, PHANTOM_WATER, PHANTOM_LAVA, GHOST_BLOCKS, FALSE_HOLE, FALSE_CHUNK, GOD_REWARD, GOD_WARNING);
 static List<HorrorDirector.Event> all(){return ALL;}
 static List<HorrorDirector.Event> eligible(int stage,int karma,boolean present,HorrorDirector.Environment env){
  var out=new ArrayList<HorrorDirector.Event>();
  out.addAll(List.of(HEARTBEAT,PHANTOM_DISC_13));
  if(stage>=2)out.addAll(List.of(PHANTOM_DISC_11,BEHIND_TITLE,FLOATING_BEDROCK,PHANTOM_WATER,UNEXPECTED_DISC));
  if(stage>=3)out.addAll(List.of(GLITCH_ERROR,HELP_FRAME,OBFUSCATED_CHAT,HUNGER,GHOST_BLOCKS,FALSE_LIGHTNING));
  if(stage>=4)out.addAll(List.of(LEAVE_EFFECT,PHANTOM_LAVA,FALSE_HOLE,FALSE_CHUNK));
  if(stage>=3&&present)out.addAll(List.of(NULL_LINE,CURIOUS_INTEGRITY));
  if(stage>=3&&karma<=-20)out.add(SUDDEN_FIRE);
  if(stage>=2&&karma>=15)out.add(GOD_REWARD);
  if(stage>=2&&karma<=-15)out.add(GOD_WARNING);
  return out;
 }
 private ReferenceEventPolicy(){}
}
