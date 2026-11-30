package dev.unwritten;
public class DirectorTest {
 public static void main(String[] args){
  var d=new HorrorDirector(42);
  var dangerous=new HorrorDirector.Observation(true,true,true,false,-1);
  int previous=-1000, count=0;
  var selected=java.util.EnumSet.noneOf(HorrorDirector.Event.class);
  for(int i=0;i<10000;i++){
   var e=d.tick(dangerous);
   if(e.isPresent()){
    if(i<120||i-previous<45)throw new AssertionError("event interval");
    previous=i;count++;selected.add(e.orElseThrow().event());
   }
  }
  if(!selected.contains(HorrorDirector.Event.KNOCK)||!selected.contains(HorrorDirector.Event.FALSE_MINING))throw new AssertionError("new contextual event choices");
  if(count==0||d.karma()!=-100)throw new AssertionError("progression");
  for(int i=0;i<500;i++)if(d.tick(new HorrorDirector.Observation(false,false,false,true,1)).isPresent())throw new AssertionError("safe area");
  if(d.pressure()!=0||d.karma()!=100)throw new AssertionError("recovery");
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
