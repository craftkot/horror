package dev.unwritten;
import java.util.*;
import java.util.random.RandomGenerator;
public final class SocialPolicy {
 public static final int DURATION=600;
 private static final List<String> NAMES=List.of("Null","Absent_","Player_404","NobodyHere","Unknown_");
 public static boolean isFictionalName(String name){return name!=null&&NAMES.stream().anyMatch(name::equalsIgnoreCase);}
 public static Optional<String> choose(Collection<String> occupied,RandomGenerator rng){
  var names=new ArrayList<>(NAMES);
  names.removeIf(n->occupied.stream().anyMatch(n::equalsIgnoreCase));
  return names.isEmpty()?Optional.empty():Optional.of(names.get(rng.nextInt(names.size())));
 }
 public static final int MIMIC_AT=120, HIDE_TICKS=600;
 public static boolean canHide(boolean self,boolean sameWorld,double distanceSquared){return !self&&(!sameWorld||Double.isFinite(distanceSquared)&&distanceSquared>1024);}
 public static final int COPY_RETRY_END=200, CLIENT_HIDE_LIMIT=640;
 public static boolean copyOpportunity(int age){return age>=MIMIC_AT&&age<=COPY_RETRY_END&&age%20==0;}
 public static boolean endHidden(int age,boolean copyStarted,boolean copyActive){return age>=HIDE_TICKS||(copyStarted&&!copyActive)||(age>COPY_RETRY_END&&!copyStarted);}
 public static boolean shouldReveal(int age){return age==MIMIC_AT;}
 public static boolean ghostRevealOpportunity(int age,boolean started){return !started&&copyOpportunity(age);}
 public static int ghostCue(int age){return switch(age){case 40->1;case 100->2;default->0;};}
 public static boolean departureCue(int age){return age==60;}
 public static boolean expired(int age){return age>=DURATION;}
 private SocialPolicy(){}
}
