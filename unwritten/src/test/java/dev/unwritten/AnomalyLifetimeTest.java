package dev.unwritten;
public class AnomalyLifetimeTest {
 public static void main(String[] args){
  if(AnomalyLifetime.expired(0,225,true,true))throw new AssertionError("premature expiry");
  if(!AnomalyLifetime.expired(200,225,true,true))throw new AssertionError("timeout");
  if(!AnomalyLifetime.expired(5,64,true,true))throw new AssertionError("near");
  if(!AnomalyLifetime.expired(5,1024,true,true))throw new AssertionError("far");
  if(!AnomalyLifetime.expired(5,225,false,true)||!AnomalyLifetime.expired(5,225,true,false))throw new AssertionError("eligibility");
  if(!AnomalyLifetime.expired(5,Double.NaN,true,true))throw new AssertionError("invalid distance");
  var gate=VisualAnomalyPolicy.shape(VisualAnomalyPolicy.Kind.GATE);
  if(gate.size()!=9||gate.stream().anyMatch(c->c.across()==0&&c.y()<3))throw new AssertionError("open gate");
  var wall=VisualAnomalyPolicy.shape(VisualAnomalyPolicy.Kind.BARRICADE);
  if(wall.size()!=6||wall.stream().anyMatch(c->c.y()>1))throw new AssertionError("wall");
  for(var kind:VisualAnomalyPolicy.Kind.values()){
   var cells=VisualAnomalyPolicy.shape(kind);
   if(cells.size()!=cells.stream().map(c->c.across()+":"+c.y()).distinct().count())throw new AssertionError("duplicate block");
  }
  if(!VisualAnomalyPolicy.allowed(VisualAnomalyPolicy.Kind.GATE,false,true,3)
     ||VisualAnomalyPolicy.allowed(VisualAnomalyPolicy.Kind.GATE,false,false,5)
     ||VisualAnomalyPolicy.allowed(VisualAnomalyPolicy.Kind.BARRICADE,false,true,5)
     ||!VisualAnomalyPolicy.allowed(VisualAnomalyPolicy.Kind.BARRICADE,true,true,4))throw new AssertionError("context eligibility");
 }
}
