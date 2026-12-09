package dev.unwritten;
public class DirectorTest {
 public static void main(String[] args){
  var newEvents=ReferenceEventPolicy.all();
  if(newEvents.size()!=22||new java.util.HashSet<>(newEvents).size()!=newEvents.size())throw new AssertionError("reference catalog");
  for(var kind:newEvents){
   boolean found=false;
   for(int stage=1;stage<=5;stage++)for(int karma:new int[]{-100,0,100})for(var env:HorrorDirector.Environment.values())
    if(ReferenceEventPolicy.eligible(stage,karma,true,env).contains(kind))found=true;
   if(!found)throw new AssertionError("unreachable reference event "+kind);
  }
  if(ReferenceEventPolicy.eligible(5,100,true,HorrorDirector.Environment.OVERWORLD).contains(HorrorDirector.Event.GOD_WARNING)
    ||ReferenceEventPolicy.eligible(5,-100,true,HorrorDirector.Environment.OVERWORLD).contains(HorrorDirector.Event.GOD_REWARD))throw new AssertionError("karma gates");
  var d=new HorrorDirector(42);
  var dangerous=new HorrorDirector.Observation(true,true,true,false,-1);
  int previous=-1000, count=0;
  var selected=java.util.EnumSet.noneOf(HorrorDirector.Event.class);
  for(int i=0;i<10000;i++){
   var e=d.tick(dangerous);
   if(e.isPresent()){
    if(i-previous<45)throw new AssertionError("event interval");
    previous=i;count++;selected.add(e.orElseThrow().event());
   }
  }
  if(!selected.contains(HorrorDirector.Event.KNOCK)||!selected.contains(HorrorDirector.Event.FALSE_MINING))throw new AssertionError("new contextual event choices");
  if(count==0||d.karma()!=-100)throw new AssertionError("progression");
  for(int i=0;i<500;i++)d.tick(new HorrorDirector.Observation(false,false,false,true,1));
  if(d.pressure()>600||d.karma()!=100)throw new AssertionError("lit area recovery");
  var bright=new HorrorDirector.Observation(false,false,false,true,0);
  var pair=new HorrorDirector(7);var solo=new HorrorDirector(7);var trio=new HorrorDirector(7);
  if(pair.tick(bright,false,2).isPresent()||pair.tick(bright,true,2).isEmpty())throw new AssertionError("paired intro respects busy state");
  for(int i=0;i<9;i++)if(solo.tick(bright,true,1).isPresent())throw new AssertionError("solo intro delay");
  if(solo.tick(bright,true,1).isEmpty()||trio.tick(bright,true,3).isEmpty())throw new AssertionError("solo/trio intro");
  int pairBefore=pair.pressure(),trioBefore=trio.pressure();
  for(int i=0;i<20;i++){pair.tick(bright,false,2);trio.tick(bright,false,3);}
  if(trio.pressure()-trioBefore!=2*(pair.pressure()-pairBefore))throw new AssertionError("non-pair progression speed");
  int lastSolo=0;boolean soloEvent=false;
  for(int i=1;i<2000;i++){if(solo.tick(bright,true,1).isPresent()){if(i-lastSolo<23)throw new AssertionError("solo cooldown");lastSolo=i;soloEvent=true;}}
  if(!soloEvent)throw new AssertionError("lit solo events");
  var otherWorld=new HorrorDirector(99);
  var otherObservation=new HorrorDirector.Observation(true,true,true,false,-1,false);
  for(int i=0;i<20000;i++)if(otherWorld.tick(otherObservation).map(e->e.event()==HorrorDirector.Event.SACRIFICE).orElse(false))throw new AssertionError("Sacrifice event outside the Overworld");
  var overworldPressure=new HorrorDirector(101);var helpPressure=new HorrorDirector(101);var sacrificePressure=new HorrorDirector(101);
  for(int i=0;i<30;i++){
   overworldPressure.tick(new HorrorDirector.Observation(true,true,true,false,0,HorrorDirector.Environment.OVERWORLD));
   helpPressure.tick(new HorrorDirector.Observation(true,true,true,false,0,HorrorDirector.Environment.HELP));
   sacrificePressure.tick(new HorrorDirector.Observation(true,true,true,false,0,HorrorDirector.Environment.SACRIFICE));
  }
  if(!(overworldPressure.pressure()<helpPressure.pressure()&&helpPressure.pressure()<sacrificePressure.pressure()))throw new AssertionError("dimension-specific horror pressure");
  for(var env:HorrorDirector.Environment.values()){
   var local=new HorrorDirector(101);
   var events=java.util.EnumSet.noneOf(HorrorDirector.Event.class);
   var obs=new HorrorDirector.Observation(true,true,true,false,-1,env);
   for(int i=0;i<30000;i++)local.tick(obs).ifPresent(e->events.add(e.event()));
   if(events.contains(HorrorDirector.Event.HELP_CALL)!=(env==HorrorDirector.Environment.HELP)
     ||events.contains(HorrorDirector.Event.SACRIFICE_PROCESSION)!=(env==HorrorDirector.Environment.SACRIFICE))
      throw new AssertionError("dimension-exclusive event selection "+env);
  }
 }
}
