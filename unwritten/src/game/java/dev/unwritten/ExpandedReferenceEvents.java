package dev.unwritten;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerRotationPacket;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Bounded, per-viewer adaptations. Never edits the actual world or other clients. */
final class ExpandedReferenceEvents {
 private record Cell(BlockState original,BlockState projected){}
 private record Scene(ServerPlayer player,ServerLevel world,Map<BlockPos,Cell> cells,int age,int duration,boolean heartbeat,boolean weather){}
 private final Map<UUID,Scene> active=new HashMap<>();
 boolean busy(ServerPlayer p){return active.containsKey(p.getUUID());}
 Set<BlockPos> projected(ServerPlayer p){var s=active.get(p.getUUID());return s==null?Set.of():s.cells().keySet();}
 private static boolean eligible(ServerPlayer p){return p.isAlive()&&!p.isCreative()&&!p.isSpectator()&&!p.isRemoved();}
 private static net.minecraft.network.chat.MutableComponent message(String key){return Component.translatable("event.unwritten.reference."+key);}
 private static void title(ServerPlayer p,String key){
  p.connection.send(new ClientboundSetTitlesAnimationPacket(5,40,10));
  p.connection.send(new ClientboundSetTitleTextPacket(message(key).withStyle(ChatFormatting.DARK_RED)));
 }
 private static void sound(ServerPlayer p,String id,float volume,float pitch){
  var event=BuiltInRegistries.SOUND_EVENT.getValue(Identifier.withDefaultNamespace(id));
  if(event!=null)Apparitions.soundBehind(p,event,volume,pitch);
  else Apparitions.soundBehind(p,SoundEvents.AMBIENT_CAVE.value(),volume,pitch);
 }
 private static void effect(ServerPlayer p,String id,int ticks,int amp){
  var e=BuiltInRegistries.MOB_EFFECT.getOrThrow(ResourceKey.create(Registries.MOB_EFFECT,Identifier.withDefaultNamespace(id)));
  if(!p.hasEffect(e))p.addEffect(new MobEffectInstance(e,ticks,amp,false,false));
 }
 boolean start(ServerPlayer p,HorrorDirector.Event kind){
  if(!eligible(p)||busy(p))return false;
  int duration=60;boolean heartbeat=false,weather=false;Map<BlockPos,Cell> cells=Map.of();
  switch(kind){
   case PHANTOM_DISC_11->{sound(p,"music_disc.11",.55f,.9f);duration=100;}
   case PHANTOM_DISC_13->{sound(p,"music_disc.13",.55f,.9f);duration=100;}
   case HEARTBEAT->{heartbeat=true;sound(p,"entity.warden.heartbeat",.6f,.9f);duration=100;}
   case GLITCH_ERROR->{p.sendSystemMessage(message("glitch").withStyle(ChatFormatting.RED));sound(p,"block.sculk_sensor.clicking",.55f,.5f);}
   case BEHIND_TITLE->{title(p,"behind");Apparitions.soundBehind(p,SoundEvents.GRASS_STEP,.8f,.75f);}
   case NULL_LINE->title(p,"null_line");
   case HELP_FRAME->{title(p,"help");sound(p,"ambient.cave",.7f,.5f);}
   case OBFUSCATED_CHAT->p.sendSystemMessage(Component.literal("000000000000").withStyle(ChatFormatting.OBFUSCATED,ChatFormatting.GRAY));
   case CURIOUS_INTEGRITY->{title(p,"integrity");effect(p,"darkness",200,0);duration=200;}
   case UNEXPECTED_DISC->{if(!p.getInventory().add(new ItemStack(Items.MUSIC_DISC_11)))return false;}
   case HUNGER->{var food=p.getFoodData();food.setFoodLevel(Math.min(food.getFoodLevel(),1+p.getRandom().nextInt(10)));}
   case LEAVE_EFFECT->{title(p,"leave");effect(p,"slowness",160,0);effect(p,"darkness",100,0);duration=160;}
   case SUDDEN_FIRE->{if(p.isOnFire())return false;p.igniteForSeconds(2);duration=40;}
   case FALSE_LIGHTNING->{sound(p,"entity.lightning_bolt.thunder",.7f,.85f);effect(p,"blindness",12,0);}
   case FLOATING_BEDROCK,PHANTOM_WATER,PHANTOM_LAVA,GHOST_BLOCKS,FALSE_HOLE,FALSE_CHUNK,PHANTOM_NETHERRACK,PHANTOM_REDSTONE->{
    cells=plan(p,kind);if(cells.isEmpty())return false;
    cells.forEach((pos,cell)->p.connection.send(new ClientboundBlockUpdatePacket(pos,cell.projected())));
    duration=140;
   }
   case GOD_REWARD->{p.sendSystemMessage(message("god_reward").withStyle(ChatFormatting.GRAY));effect(p,"regeneration",100,0);}
   case GOD_WARNING->{p.sendSystemMessage(message("god_warning").withStyle(ChatFormatting.DARK_RED));effect(p,"weakness",200,0);duration=200;}
   case PSST->sound(p,"entity.player.breath",.28f,1.35f);
   case CAVE_WHISPER->{if(p.level().canSeeSky(p.blockPosition()))return false;p.sendSystemMessage(message("cave_whisper").withStyle(ChatFormatting.GRAY,ChatFormatting.ITALIC));sound(p,"entity.player.breath",.35f,.7f);}
   case RUN_TITLE->title(p,"run");
   case KEEP_PLAYING->title(p,"keep_playing");
   case RESET_ROTATION->rotate(p,0,0);
   case MADNESS_TURN->{rotate(p,p.getYRot()+180,-p.getXRot());title(p,"madness");sound(p,"block.sculk_sensor.clicking",.55f,.5f);}
   case UNEXPECTED_STICK->{if(!p.getInventory().add(new ItemStack(Items.STICK)))return false;}
   case EXPERIENCE_GLITCH->{int amount=1+p.getRandom().nextInt(8);p.giveExperiencePoints(p.getRandom().nextBoolean()?amount:-Math.min(amount,Math.max(0,p.totalExperience)));}
   case UNSEEN_DAMAGE->{if(p.getHealth()<=2)return false;p.hurtServer(p.level(),p.level().damageSources().generic(),1f);sound(p,"entity.player.breath",.4f,.55f);}
   case EYES->{p.level().sendParticles(p,ParticleTypes.SCULK_SOUL,true,false,p.getX(),p.getY()+1.4,p.getZ(),16,2,1.2,2,.02);}
   case NULL_PARTICLES->{p.level().sendParticles(p,ParticleTypes.SMOKE,true,false,p.getX(),p.getY()+1,p.getZ(),24,1.6,1.3,1.6,.02);}
   case RANDOM_SONG->{sound(p,"music_disc.11",.5f,.8f);effect(p,"blindness",320,1);effect(p,"slowness",320,1);effect(p,"slow_falling",320,1);duration=320;}
   case FALSE_RAIN->{if(!p.level().canHaveWeather())return false;weather=true;rain(p,1f,.2f);duration=240;}
   case COORDINATE_CLUE->{var at=p.blockPosition();p.sendSystemMessage(message("clue").append(Component.literal(" "+at.getX()+" / "+at.getZ())).withStyle(ChatFormatting.GRAY));}
   case FAKE_REJOIN->p.sendSystemMessage(Component.translatable("multiplayer.player.joined",p.getGameProfile().name()).withStyle(ChatFormatting.YELLOW));
   case GIFT->{if(!p.getInventory().add(new ItemStack(Items.DIAMOND,1)))return false;sound(p,"entity.experience_orb.pickup",.6f,.7f);}
   default->{return false;}
  }
  active.put(p.getUUID(),new Scene(p,p.level(),cells,0,duration,heartbeat,weather));
  return true;
 }
 private static void rotate(ServerPlayer p,float yaw,float pitch){
  p.setYRot(yaw);p.setXRot(pitch);
  p.connection.send(new ClientboundPlayerRotationPacket(yaw,false,pitch,false));
 }
 private static void rain(ServerPlayer p,float rain,float thunder){
  p.connection.send(new ClientboundGameEventPacket(rain>0?ClientboundGameEventPacket.START_RAINING:ClientboundGameEventPacket.STOP_RAINING,0));
  p.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.RAIN_LEVEL_CHANGE,rain));
  p.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.THUNDER_LEVEL_CHANGE,thunder));
 }
 private static Map<BlockPos,Cell> plan(ServerPlayer p,HorrorDirector.Event kind){
  var level=p.level();var origin=p.blockPosition();double yaw=Math.toRadians(p.getYRot());
  boolean removal=kind==HorrorDirector.Event.GHOST_BLOCKS||kind==HorrorDirector.Event.FALSE_HOLE||kind==HorrorDirector.Event.FALSE_CHUNK;
  for(int attempt=0;attempt<24;attempt++){
   double a=yaw+(p.getRandom().nextDouble()-.5)*1.8;
   double d=10+p.getRandom().nextDouble()*7;
   int x=(int)Math.floor(p.getX()+Math.sin(a)*d),z=(int)Math.floor(p.getZ()-Math.cos(a)*d);
   var pos=new BlockPos(x,origin.getY(),z);
   if(!level.hasChunkAt(x,z))continue;
   var map=new LinkedHashMap<BlockPos,Cell>();
   if(removal){
    int r=kind==HorrorDirector.Event.FALSE_CHUNK?3:1;
    int depth=kind==HorrorDirector.Event.FALSE_HOLE?4:2;
    for(int dx=-r;dx<=r;dx++)for(int dz=-r;dz<=r;dz++)for(int dy=-depth;dy<=0;dy++){
     if(kind==HorrorDirector.Event.GHOST_BLOCKS&&(dx+dz+dy)%2!=0)continue;
     var at=pos.offset(dx,dy,dz);
     if(level.isOutsideBuildHeight(at)||!level.hasChunkAt(at.getX(),at.getZ()))continue;
     var old=level.getBlockState(at);
     if(!old.isAir()&&old.isSolidRender()&&level.getFluidState(at).isEmpty())map.put(at,new Cell(old,Blocks.AIR.defaultBlockState()));
    }
   }else{
    var block=switch(kind){case FLOATING_BEDROCK->Blocks.BEDROCK;case PHANTOM_WATER->Blocks.WATER;case PHANTOM_LAVA->Blocks.LAVA;case PHANTOM_NETHERRACK->Blocks.NETHERRACK;case PHANTOM_REDSTONE->Blocks.REDSTONE_TORCH;default->throw new IllegalArgumentException();};
    var at=pos.above(kind==HorrorDirector.Event.FLOATING_BEDROCK?3:0);
    if(!level.isOutsideBuildHeight(at)&&level.getBlockState(at).isAir()&&level.getFluidState(at).isEmpty()&&(kind!=HorrorDirector.Event.PHANTOM_REDSTONE||level.getBlockState(at.below()).isSolidRender()))
     map.put(at,new Cell(level.getBlockState(at),block.defaultBlockState()));
   }
   if(!map.isEmpty())return Map.copyOf(map);
  }
  return Map.of();
 }
 void tick(List<ServerPlayer> players){
  var it=active.entrySet().iterator();
  while(it.hasNext()){
   var entry=it.next();var s=entry.getValue();var p=s.player();
   if(!players.contains(p)||p.level()!=s.world()){it.remove();continue;}
   boolean invalid=!eligible(p)||s.age()>=s.duration();
   for(var e:s.cells().entrySet()){
    var pos=e.getKey();
    if(!s.world().hasChunkAt(pos.getX(),pos.getZ())||!s.world().getBlockState(pos).equals(e.getValue().original())||p.position().distanceToSqr(Vec3.atCenterOf(pos))<25){invalid=true;break;}
   }
   if(invalid){restore(s);it.remove();continue;}
   if(s.weather()&&s.age()%40==0)rain(p,1f,.2f);
   if(s.heartbeat()&&s.age()>0&&s.age()%18==0)sound(p,"entity.warden.heartbeat",.6f,.9f);
   entry.setValue(new Scene(p,s.world(),s.cells(),s.age()+1,s.duration(),s.heartbeat(),s.weather()));
  }
 }
 private void restore(Scene s){
  if(s.player().level()!=s.world())return;
  if(s.weather())rain(s.player(),s.world().getRainLevel(1f),s.world().getThunderLevel(1f));
  s.cells().keySet().forEach(pos->{if(s.world().hasChunkAt(pos.getX(),pos.getZ()))s.player().connection.send(new ClientboundBlockUpdatePacket(pos,s.world().getBlockState(pos)));});
 }
 void restoreAll(){active.values().forEach(this::restore);active.clear();}
 void clear(){active.clear();}
}
