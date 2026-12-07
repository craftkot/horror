package dev.unwritten;

import java.util.Arrays;

/** Bounded 16 kHz IMA-ADPCM mono phrase; fits a serverbound custom payload. */
public final class MicAudio {
 public static final int RATE=16000,MAX_BYTES=30000,MAX_SAMPLES=(MAX_BYTES-4)*2;
 private static final int[] STEP={7,8,9,10,11,12,13,14,16,17,19,21,23,25,28,31,34,37,41,45,50,55,60,66,73,80,88,97,107,118,130,143,157,173,190,209,230,253,279,307,337,371,408,449,494,544,598,658,724,796,876,963,1060,1166,1282,1411,1552,1707,1878,2066,2272,2499,2749,3024,3327,3660,4026,4428,4871,5358,5894,6484,7132,7845,8630,9493,10442,11487,12635,13899,15289,16818,18500,20350,22385,24623,27086,29794,32767};
 private static final int[] INDEX={-1,-1,-1,-1,2,4,6,8};
 private static final class State{
  int predicted,index;
  int decode(int nibble){
   int step=STEP[index],delta=step>>3;
   if((nibble&4)!=0)delta+=step;
   if((nibble&2)!=0)delta+=step>>1;
   if((nibble&1)!=0)delta+=step>>2;
   predicted=Math.max(-32768,Math.min(32767,predicted+((nibble&8)!=0?-delta:delta)));
   index=Math.max(0,Math.min(88,index+INDEX[nibble&7]));
   return predicted;
  }
  int encode(int sample){
   int diff=sample-predicted,code=0,step=STEP[index];
   if(diff<0){code=8;diff=-diff;}
   if(diff>=step){code|=4;diff-=step;}
   if(diff>=step/2){code|=2;diff-=step/2;}
   if(diff>=step/4)code|=1;
   decode(code);return code;
  }
 }
 public static byte[] encode(short[] pcm48){
  int n=pcm48.length/3;
  if(n<RATE/10||n>MAX_SAMPLES)return new byte[0];
  byte[] out=new byte[4+(n+1)/2];
  out[0]=(byte)(n>>>24);out[1]=(byte)(n>>>16);out[2]=(byte)(n>>>8);out[3]=(byte)n;
  State s=new State();
  for(int i=0;i<n;i++){
   int sample=(pcm48[3*i]+pcm48[3*i+1]+pcm48[3*i+2])/3;
   int code=s.encode(sample),at=4+i/2;
   out[at]|=(byte)(code<<((i&1)*4));
  }
  return out;
 }
 public static int samples(byte[] data){
  if(data==null||data.length<5||data.length>MAX_BYTES)return 0;
  int n=((data[0]&255)<<24)|((data[1]&255)<<16)|((data[2]&255)<<8)|(data[3]&255);
  return n>=RATE/10&&n<=MAX_SAMPLES&&data.length==4+(n+1)/2?n:0;
 }
 public static short[] decode(byte[] data){
  int n=samples(data);if(n==0)return new short[0];
  short[] out=new short[n];State s=new State();
  for(int i=0;i<n;i++)out[i]=(short)s.decode((data[4+i/2]>>>((i&1)*4))&15);
  return out;
 }
 private MicAudio(){}
}
