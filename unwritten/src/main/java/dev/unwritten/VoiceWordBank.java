package dev.unwritten;

import java.util.*;
import java.util.random.RandomGenerator;

/** A single consenting speaker's bounded, in-memory vocabulary. No raw conversation is retained. */
public final class VoiceWordBank {
 public static final int RATE=48000, MAX_UTTERANCE=RATE*6;
 public enum Context { APPROACH, MIRROR, UNDERGROUND }
 public record Word(String token,double start,double end,double confidence){}
 public record Phrase(String text,short[] pcm){}
 private static final String[][] APPROACH={
  {"иди сюда","я здесь","я рядом","подожди меня","ты где","пошли","стой"},
  {"come here","i am here","wait for me","where are you","wait"}
 };
 private static final String[][] MIRROR={
  {"не иди туда","я за тобой","ты меня слышишь","не смотри","стой тут","беги"},
  {"do not go there","i am behind you","can you hear me","do not look","run"}
 };
 private static final String[][] UNDERGROUND={
  {"смотри сюда","там кто то есть","иди сюда","я здесь","помоги","стой"},
  {"look here","someone is there","come here","i am here","help","wait"}
 };
 private static final Set<String> VOCABULARY=new HashSet<>();
 static {
  for(var group:List.of(APPROACH,MIRROR,UNDERGROUND))
   for(var language:group)for(String phrase:language)VOCABULARY.addAll(List.of(phrase.split(" ")));
 }
 private final Map<String,short[]> words=new HashMap<>();
 private String previous="";
 public static String normalize(String s){return s==null?"":s.toLowerCase(Locale.ROOT).replace('ё','е').strip();}
 public synchronized void learn(short[] pcm,List<Word> recognized){
  if(pcm==null||pcm.length>MAX_UTTERANCE||recognized==null)return;
  for(Word w:recognized){
   if(w==null)continue;
   String token=normalize(w.token());
   if(!VOCABULARY.contains(token)||!Double.isFinite(w.confidence())||w.confidence()<.65
       ||!Double.isFinite(w.start())||!Double.isFinite(w.end())||w.start()<0||w.end()<=w.start()
       ||w.end()>pcm.length/(double)RATE||w.end()-w.start()>1.4||w.end()-w.start()<.055)continue;
   int start=(int)Math.round(w.start()*RATE),end=(int)Math.round(w.end()*RATE);
   if(start<0||end>pcm.length||end<=start)continue;
   short[] clip=Arrays.copyOfRange(pcm,start,end);
   // Smooth the cut without changing pitch or speaker identity.
   int fade=Math.min(RATE/150,clip.length/3);
   for(int i=0;i<fade;i++){
    clip[i]=(short)(clip[i]*(i/(double)fade));
    clip[clip.length-1-i]=(short)(clip[clip.length-1-i]*(i/(double)fade));
   }
   short[] old=words.put(token,clip);
   if(old!=null)Arrays.fill(old,(short)0);
  }
 }
 public synchronized Optional<Phrase> compose(Context context,RandomGenerator rng){
  String[][] templates=switch(context){case APPROACH->APPROACH;case MIRROR->MIRROR;case UNDERGROUND->UNDERGROUND;};
  var complete=new ArrayList<String>();
  for(var language:templates)for(String phrase:language){
   if(Arrays.stream(phrase.split(" ")).allMatch(words::containsKey))complete.add(phrase);
  }
  if(complete.isEmpty())return Optional.empty();
  if(complete.size()>1)complete.remove(previous);
  // Prefer a complete new multi-word sentence over a single warning.
  var multi=complete.stream().filter(s->s.contains(" ")).toList();
  var choices=multi.isEmpty()?complete:multi;
  String phrase=choices.get(rng.nextInt(choices.size()));
  String[] tokens=phrase.split(" ");
  int gap=RATE/28,total=(tokens.length-1)*gap;
  for(String token:tokens)total+=words.get(token).length;
  short[] audio=new short[total];int offset=0;
  for(String token:tokens){short[] clip=words.get(token);System.arraycopy(clip,0,audio,offset,clip.length);offset+=clip.length+gap;}
  previous=phrase;
  return Optional.of(new Phrase(phrase,audio));
 }
 public synchronized int size(){return words.size();}
 public synchronized void clear(){words.values().forEach(a->Arrays.fill(a,(short)0));words.clear();previous="";}
}
