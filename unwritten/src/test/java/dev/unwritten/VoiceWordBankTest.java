package dev.unwritten;
import java.util.*;
public final class VoiceWordBankTest {
 public static void main(String[] args){
  var a=new VoiceWordBank();var b=new VoiceWordBank();var rng=new Random(1);
  short[] pcm=new short[48000];Arrays.fill(pcm,0,12000,(short)1000);Arrays.fill(pcm,24000,36000,(short)2000);
  a.learn(pcm,List.of(new VoiceWordBank.Word("ИДИ",0,.25,.98)));
  b.learn(pcm,List.of(new VoiceWordBank.Word("сюда",.5,.75,.98)));
  check(a.compose(VoiceWordBank.Context.APPROACH,rng).isEmpty(),"incomplete sentence");
  check(b.compose(VoiceWordBank.Context.APPROACH,rng).isEmpty(),"no mixing speakers");
  a.learn(pcm,List.of(new VoiceWordBank.Word("сюда",.5,.75,.98),new VoiceWordBank.Word("password",0,.2,1),new VoiceWordBank.Word("беги",0,.2,.1),new VoiceWordBank.Word("стой",0,Double.NaN,1),new VoiceWordBank.Word("я",0,9,1)));
  check(a.size()==2,"only valid relevant words");
  var p=a.compose(VoiceWordBank.Context.APPROACH,rng).orElseThrow();
  check(p.text().equals("иди сюда"),"new complete phrase");
  check(p.pcm()[1000]==1000&&p.pcm()[13000]==0&&p.pcm()[15000]==2000,"actual ordered waveform and pause");
  check(a.compose(VoiceWordBank.Context.MIRROR,rng).isEmpty(),"context selection");
  a.clear();check(a.size()==0&&a.compose(VoiceWordBank.Context.APPROACH,rng).isEmpty(),"erasure");
 }
 private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
}
