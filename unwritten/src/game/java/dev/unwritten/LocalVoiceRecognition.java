package dev.unwritten;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Local, explicitly configured Vosk subprocess. PCM is piped; no audio/transcript files. */
public final class LocalVoiceRecognition {
 private static final String SCRIPT="""
import sys, json, array
from vosk import Model, KaldiRecognizer, SetLogLevel
SetLogLevel(-1)
raw = sys.stdin.buffer.read(576001)
if len(raw) > 576000 or len(raw) % 2:
    sys.exit(2)
pcm = array.array('h')
pcm.frombytes(raw)
if sys.byteorder != 'little': pcm.byteswap()
# 48 kHz mono -> 16 kHz, simple low-pass average.
down = array.array('h', (int(sum(pcm[i:i+3])/3) for i in range(0,len(pcm)-2,3)))
if sys.byteorder != 'little': down.byteswap()
rec = KaldiRecognizer(Model(sys.argv[1]),16000)
rec.SetWords(True)
results = []
data = down.tobytes()
for i in range(0,len(data),6400):
    if rec.AcceptWaveform(data[i:i+6400]):
        results.extend(json.loads(rec.Result()).get('result',[]))
results.extend(json.loads(rec.FinalResult()).get('result',[]))
for w in results[:48]:
    print('%s\\t%.5f\\t%.5f\\t%.5f' % (w['word'],w['start'],w['end'],w['conf']))
""";
 static String model(){return System.getenv("UNWRITTEN_VOSK_MODEL");}
 public static boolean configured(){
  try{String p=model();return p!=null&&!p.isBlank()&&Files.isDirectory(Path.of(p));}
  catch(RuntimeException e){return false;}
 }
 public static List<VoiceWordBank.Word> recognize(short[] pcm,Consumer<Process> started)throws IOException,InterruptedException{
  if(!configured()||pcm.length>VoiceWordBank.MAX_UTTERANCE)return List.of();
  String python=System.getenv().getOrDefault("UNWRITTEN_VOSK_PYTHON","python");
  Process process=new ProcessBuilder(python,"-X","utf8","-c",SCRIPT,model())
      .redirectError(ProcessBuilder.Redirect.DISCARD).start();
  try{
   started.accept(process);
   try(OutputStream out=new BufferedOutputStream(process.getOutputStream())){
    for(short sample:pcm){out.write(sample&255);out.write((sample>>>8)&255);}
   }
   if(!process.waitFor(25,TimeUnit.SECONDS))return List.of();
   if(process.exitValue()!=0)return List.of();
   var words=new ArrayList<VoiceWordBank.Word>();
   try(var reader=new BufferedReader(new InputStreamReader(process.getInputStream(),StandardCharsets.UTF_8))){
    String line;
    while(words.size()<48&&(line=reader.readLine())!=null){
     String[] parts=line.split("\\t");
     if(parts.length!=4)continue;
     try{words.add(new VoiceWordBank.Word(parts[0],Double.parseDouble(parts[1]),Double.parseDouble(parts[2]),Double.parseDouble(parts[3])));}
     catch(NumberFormatException ignored){}
    }
   }
   return words;
  }finally{process.destroyForcibly();}
 }
 private LocalVoiceRecognition(){}
}
