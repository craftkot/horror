package dev.unwritten;
import java.util.ArrayList;
import java.util.List;
/** Small, nonpersistent shapes rendered only to one viewer. */
final class VisualAnomalyPolicy {
 enum Kind { MARKER, GATE, BARRICADE }
 enum Material { OBSIDIAN, DARK_BRICKS, CRACKED_BRICKS, CRYING_OBSIDIAN }
 record Cell(int across,int y,Material material){}
 static List<Cell> shape(Kind kind){
  var cells=new ArrayList<Cell>();
  switch(kind){
   case MARKER -> cells.add(new Cell(0,0,Material.OBSIDIAN));
   case GATE -> {
    for(int side:new int[]{-1,1})for(int y=0;y<3;y++)cells.add(new Cell(side,y,y==1?Material.CRACKED_BRICKS:Material.DARK_BRICKS));
    for(int x=-1;x<=1;x++)cells.add(new Cell(x,3,x==0?Material.CRYING_OBSIDIAN:Material.DARK_BRICKS));
   }
   case BARRICADE -> {
    for(int x=-1;x<=1;x++)for(int y=0;y<2;y++)cells.add(new Cell(x,y,x==0?Material.CRACKED_BRICKS:Material.DARK_BRICKS));
   }
  }
  return List.copyOf(cells);
 }
 static boolean allowed(Kind kind,boolean underground,boolean alone,int stage){
  return alone&&switch(kind){case MARKER->stage>=4;case GATE->stage>=3;case BARRICADE->underground&&stage>=4;};
 }
 private VisualAnomalyPolicy(){}
}
