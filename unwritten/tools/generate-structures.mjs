// Original modular structure templates; Minecraft 26.3 DataVersion 5023.
// Run from the repository root: node unwritten/tools/generate-structures.mjs
import {mkdirSync,writeFileSync} from "node:fs";
function buildTemplate(kind,annex){
 const archive=kind==="archive",size=[7,5,7],palette=[],blocks=new Map();
 function put(x,y,z,name,properties,nbt){
  const state={id:"minecraft:"+name,...(properties?{properties}:{})};
  let index=palette.findIndex(p=>JSON.stringify(p)===JSON.stringify(state));
  if(index<0){index=palette.length;palette.push(state);}
  blocks.set(`${x},${y},${z}`,{pos:[x,y,z],state:index,...(nbt?{nbt}:{})});
 }
 const floor=archive?"polished_deepslate":"polished_blackstone_bricks",wall=archive?"deepslate_bricks":"nether_bricks",accent=archive?"cracked_deepslate_bricks":"cracked_nether_bricks",column=archive?"chiseled_deepslate":"polished_basalt";
 // Clear only the inhabited interior of this new-world template, not surrounding terrain.
 for(let x=1;x<6;x++)for(let z=1;z<6;z++)for(let y=1;y<=3;y++)put(x,y,z,"air");
 for(const z of annex?[0]:[0,6])for(let y=1;y<=2;y++)put(3,y,z,"air");
 for(let x=0;x<7;x++)for(let z=0;z<7;z++)put(x,0,z,(x===0||x===6||z===0||z===6)?wall:floor);
 for(let z=0;z<7;z++)for(const x of [0,6]){
  for(let y=1;y<=3;y++)if(z%3===0||y===1)put(x,y,z,z%3===0?column:accent);
  if(z!==3)put(x,4,z,wall);
 }
 for(const z of [0,6])for(let x=0;x<7;x++)for(let y=1;y<=3;y++){
  if(x===3&&y<=2&&!(annex&&z===6))continue;
  put(x,y,z,y===2?accent:wall);
 }
 for(const z of [0,6])for(let x=0;x<7;x++)put(x,4,z,wall);
 for(let x=1;x<6;x++)if(x!==3)put(x,4,3,accent);
 for(const x of [1,5]){put(x,1,3,column);put(x,2,3,"soul_lantern",{hanging:"false",waterlogged:"false"});}
 if(archive){
  if(annex){for(const x of [1,5])for(let z=1;z<=5;z++)if(z!==3)put(x,1,z,"bookshelf");put(3,1,3,"lodestone");}
  else {put(3,1,3,"chiseled_quartz_block");for(const x of [2,4])put(x,1,3,"bookshelf");}
 }else{
  put(3,1,3,annex?"chiseled_nether_bricks":"gilded_blackstone");
  for(const z of [2,4])for(const x of [2,4])put(x,0,z,"magma_block");
 }
 function joint(z,orientation,name,target,pool){
  put(3,1,z,"jigsaw",{orientation},{id:"minecraft:jigsaw",name,target,pool,final_state:"minecraft:air",joint:"aligned",selection_priority:0,placement_priority:0});
 }
 const prefix="unwritten:"+kind;
 joint(0,"north_up",prefix+(annex?"_link":"_start"),"minecraft:empty","minecraft:empty");
 if(!annex)joint(6,"south_up",prefix+"_out",prefix+"_link",prefix+"_annex");
 return {DataVersion:5023,size,palette,blocks:[...blocks.values()].sort((a,b)=>a.pos[1]-b.pos[1]||a.pos[2]-b.pos[2]||a.pos[0]-b.pos[0]),entities:[]};
}
function encodeNbt(root){
 const out=[];
 function u16(n){out.push((n>>>8)&255,n&255)}
 function i32(n){out.push((n>>>24)&255,(n>>>16)&255,(n>>>8)&255,n&255)}
 function str(s){if([...s].some(c=>c.charCodeAt(0)>127))throw Error("ASCII only");u16(s.length);for(const c of s)out.push(c.charCodeAt(0));}
 function tag(v){return typeof v==="string"?8:typeof v==="number"?3:Array.isArray(v)?9:10;}
 function payload(v,t){
  if(t===3)i32(v);
  else if(t===8)str(v);
  else if(t===9){const elem=v.length?tag(v[0]):0;out.push(elem);i32(v.length);for(const a of v){if(tag(a)!==elem)throw Error("mixed NBT list");payload(a,elem);}}
  else if(t===10){for(const [k,a] of Object.entries(v)){const type=tag(a);out.push(type);str(k);payload(a,type);}out.push(0);}
  else throw Error("unsupported");
 }
 out.push(10);str("");payload(root,10);return out;
}
function gzipStored(bytes){
 const o=[31,139,8,0,0,0,0,0,0,255];
 let offset=0;
 do{const len=Math.min(65535,bytes.length-offset);o.push(offset+len===bytes.length?1:0,len&255,len>>>8,(~len)&255,((~len)>>>8)&255);for(let i=0;i<len;i++)o.push(bytes[offset+i]);offset+=len;}while(offset<bytes.length);
 let crc=0xffffffff;
 for(const n of bytes){crc^=n;for(let i=0;i<8;i++)crc=(crc>>>1)^((crc&1)?0xedb88320:0);}
 for(const n of [(crc^0xffffffff)>>>0,bytes.length>>>0])for(let i=0;i<4;i++)o.push((n>>>(8*i))&255);
 return o;
}
const root="unwritten/src/main/resources/data/unwritten/structure";
mkdirSync(root,{recursive:true});
for(const kind of ["archive","crypt"])for(const annex of [false,true])writeFileSync(root+"/"+kind+(annex?"_annex":"_main")+".nbt",Buffer.from(gzipStored(encodeNbt(buildTemplate(kind,annex)))));
