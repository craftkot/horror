package dev.unwritten.client;

import dev.unwritten.MicAudio;
import javax.sound.sampled.*;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

/** Short, local stereo playback. Gains are refreshed by the game thread from the mimic's position. */
final class MicPlayback implements AutoCloseable {
 private static final AudioFormat FORMAT=new AudioFormat(MicAudio.RATE,16,2,true,false);
 private final short[] pcm;
 private final AtomicBoolean live=new AtomicBoolean(true);
 private volatile SourceDataLine line;
 private volatile Gains gains=new Gains(0,0);
 private record Gains(double left,double right){}
 MicPlayback(byte[] encoded){pcm=MicAudio.decode(encoded);}
 void position(double distance,double pan){
  double volume=.7*Math.max(0,1-distance/18);
  pan=Math.max(-1,Math.min(1,pan));
  gains=new Gains(volume*Math.sqrt((1-pan)/2),volume*Math.sqrt((1+pan)/2));
 }
 boolean running(){return live.get();}
 void start(){
  Thread t=new Thread(this::play,"Unwritten-mimic-voice");t.setDaemon(true);t.start();
 }
 private void play(){
  byte[] bytes=new byte[320*4];
  try{
   if(pcm.length==0)return;
   var opened=AudioSystem.getSourceDataLine(FORMAT);line=opened;
   opened.open(FORMAT,bytes.length*4);
   if(!live.get())return;
   opened.start();
   for(int at=0;at<pcm.length&&live.get();){
    int n=Math.min(320,pcm.length-at);var g=gains;
    for(int i=0;i<n;i++){
     short l=(short)(pcm[at+i]*g.left()),r=(short)(pcm[at+i]*g.right());
     int j=4*i;bytes[j]=(byte)l;bytes[j+1]=(byte)(l>>8);bytes[j+2]=(byte)r;bytes[j+3]=(byte)(r>>8);
    }
    if(!live.get())break;
    opened.write(bytes,0,n*4);at+=n;
   }
   if(live.get())opened.drain();
  }catch(Exception|LinkageError ignored){}
  finally{Arrays.fill(bytes,(byte)0);Arrays.fill(pcm,(short)0);close();}
 }
 @Override public void close(){
  live.set(false);Arrays.fill(pcm,(short)0);
  var current=line;if(current!=null){try{current.close();}catch(RuntimeException ignored){}}
 }
}
