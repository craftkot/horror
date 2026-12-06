package dev.unwritten;
import java.util.*;
import com.mojang.logging.LogUtils;
import com.mojang.authlib.GameProfile;
import com.mojang.datafixers.util.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.network.protocol.game.*;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Private vanilla-player projection. Server owns the movement policy, not a fake authenticated player. */
final class MimicEncounter {
 private static final List<EquipmentSlot> SLOTS=List.of(EquipmentSlot.MAINHAND,EquipmentSlot.OFFHAND,EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET);
 private final Random rng=new Random();
 private int nextId=-1000000000;
 private record Echo(ServerPlayer viewer,Object world,int entityId,UUID profileId,boolean ownProfile,boolean offlineFriend,ServerPlayer skinSource,MimicPolicy.Pattern pattern,Vec3 point,int ticks,LivingEntity.SwingDescription lastSwing,MimicPolicy.Phase phase,int blocked){}
 private final Map<UUID,Echo> active=new HashMap<>();
 boolean active(ServerPlayer p){return active.containsKey(p.getUUID());}
 MimicPolicy.Phase phase(ServerPlayer p){var e=active.get(p.getUUID());return e==null?null:e.phase();}
 static ServerPlayer chooseSource(ServerPlayer viewer,List<ServerPlayer> players,Random rng){
  var others=players.stream().filter(p->p!=viewer&&p.isAlive()&&!p.isSpectator()).toList();
  return others.isEmpty()?viewer:others.get(rng.nextInt(others.size()));
 }
 static void sendProfile(ServerPlayer viewer,UUID id,String name,ServerPlayer source,boolean listed){
  sendProfile(viewer,id,name,source,listed,false);
 }
 static void sendProfile(ServerPlayer viewer,UUID id,String name,ServerPlayer source,boolean listed,boolean offlineFriend){
  // An absent friend's actual skin is resolved by the viewer locally. Never
  // attach a different real player's signed texture property to that name.
  var profile=offlineFriend?new GameProfile(id,name):new GameProfile(id,name,source.getGameProfile().properties());
  var actions=EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER,ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LISTED,ClientboundPlayerInfoUpdatePacket.Action.UPDATE_GAME_MODE,ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LATENCY);
  var packet=new ClientboundPlayerInfoUpdatePacket(actions,List.<ServerPlayer>of());
  packet.entries=List.of(new ClientboundPlayerInfoUpdatePacket.Entry(id,profile,listed,50,GameType.SURVIVAL,null,true,0,null));
  viewer.connection.send(packet);
  if(!offlineFriend)net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(viewer,new SkinPayload(id,source.getUUID()));
 }
 private Vec3 point(ServerPlayer p,MimicPolicy.Pattern pattern){return new Vec3(pattern.x(p.getX()),p.getY(),pattern.z(p.getZ()));}
 private boolean clearPosition(ServerPlayer p,Vec3 v){
  var pos=BlockPos.containing(v);var level=p.level();
  if(!level.hasChunkAt(pos.getX(),pos.getZ())||!level.getBlockState(pos).isAir()||!level.getBlockState(pos.above()).isAir())return false;
  return level.noCollision(new AABB(v.x-.3,v.y,v.z-.3,v.x+.3,v.y+1.8,v.z+.3));
 }
 private boolean supported(ServerPlayer p,Vec3 v){
  var pos=BlockPos.containing(v);
  return clearPosition(p,v)&&p.level().getBlockState(pos.below()).isSolidRender()
     &&p.level().getFluidState(pos).isEmpty();
 }
 private Vec3 distantPoint(ServerPlayer p){
  double yaw=Math.toRadians(p.getYRot());
  for(int i=0;i<24;i++){
   double angle=yaw+(rng.nextDouble()-.5)*Math.PI*1.6;
   double radius=9+rng.nextDouble()*4;
   int x=(int)Math.floor(p.getX()+Math.sin(angle)*radius);
   int z=(int)Math.floor(p.getZ()-Math.cos(angle)*radius);
   for(int dy:new int[]{0,1,-1,2,-2}){
    var candidate=Vec3.atBottomCenterOf(new BlockPos(x,p.blockPosition().getY()+dy,z));
    if(supported(p,candidate)
       &&p.getLookAngle().dot(candidate.subtract(p.getEyePosition()).normalize())<.65)return candidate;
   }
  }
  return null;
 }
 private static float facing(Vec3 from,Vec3 target){
  return (float)Math.toDegrees(Math.atan2(-(target.x-from.x),target.z-from.z));
 }
 boolean start(ServerPlayer p){
  var source=chooseSource(p,p.level().getServer().getPlayerList().getPlayers(),rng);
  return start(p,UUID.randomUUID(),source.getGameProfile().name(),source,true);
 }
 boolean startCopy(ServerPlayer p,UUID id,ServerPlayer source){return start(p,id,source.getGameProfile().name(),source,true);}
 boolean activeIdentity(ServerPlayer p,UUID id){var e=active.get(p.getUUID());return e!=null&&e.profileId().equals(id);}
 boolean start(ServerPlayer p,UUID id,String name,ServerPlayer source){return start(p,id,name,source,false);}
 boolean startFriend(ServerPlayer p,UUID id,String name,ServerPlayer source){return start(p,id,name,source,false,true);}
 private boolean start(ServerPlayer p,UUID id,String name,ServerPlayer source,boolean ownProfile){return start(p,id,name,source,ownProfile,false);}
 private boolean start(ServerPlayer p,UUID id,String name,ServerPlayer source,boolean ownProfile,boolean offlineFriend){
  if(active(p)||!p.isAlive()||p.isCreative()||p.isSpectator())return false;
  var type=BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("player"));
  if(type==null)return false;
  for(int i=0;i<12;i++){
   var pattern=MimicPolicy.choose(rng);var v=point(p,pattern);
   if(!clearPosition(p,v))continue;
   var distant=distantPoint(p);
   var phase=distant==null?MimicPolicy.Phase.MIRROR:MimicPolicy.Phase.OBSERVE;
   if(distant!=null)v=distant;
   int entityId=nextId--;
   if(ownProfile)sendProfile(p,id,name,source,false);
   float yaw=phase==MimicPolicy.Phase.MIRROR?MimicPolicy.yaw(p.getYRot()):facing(v,p.position());
   float pitch=phase==MimicPolicy.Phase.MIRROR?MimicPolicy.pitch(p.getXRot()):0;
   p.connection.send(new ClientboundAddEntityPacket(entityId,id,v.x,v.y,v.z,pitch,yaw,type,0,Vec3.ZERO,yaw));
   var e=new Echo(p,p.level(),entityId,id,ownProfile,offlineFriend,source,pattern,v,0,null,phase,0);
   active.put(p.getUUID(),e);
   if(Boolean.getBoolean("unwritten.clientWorldSmokeServer"))
    LogUtils.getLogger().info("UNWRITTEN_CINEMATIC_MIMIC_START viewer={} alias={} source={} phase={} x={} y={} z={}",
      p.getGameProfile().name(),name,source.getGameProfile().name(),phase,v.x,v.y,v.z);
   appearance(e);if(phase==MimicPolicy.Phase.MIRROR)motion(e);return true;
  }
  return false;
 }
 private void appearance(Echo e){
  var source=e.skinSource();
  // The actual absent friend's equipment and settings are unknown. Show both
  // skin layers, without borrowing another person's gear.
  if(e.offlineFriend()){
   e.viewer().connection.send(new ClientboundSetEntityDataPacket(e.entityId(),List.of(
     SynchedEntityData.DataValue.create(Avatar.DATA_PLAYER_MODE_CUSTOMISATION,(byte)0x7F))));
   return;
  }
  // Preserve all enabled outer layers (hat, jacket, sleeves, pants and cape) and main arm.
  e.viewer().connection.send(new ClientboundSetEntityDataPacket(e.entityId(),List.of(
    SynchedEntityData.DataValue.create(Avatar.DATA_PLAYER_MODE_CUSTOMISATION,source.getEntityData().get(Avatar.DATA_PLAYER_MODE_CUSTOMISATION)),
    SynchedEntityData.DataValue.create(Avatar.DATA_PLAYER_MAIN_HAND,source.getEntityData().get(Avatar.DATA_PLAYER_MAIN_HAND)))));
  var equipment=new ArrayList<Pair<EquipmentSlot,ItemStack>>();
  for(var slot:SLOTS)equipment.add(Pair.of(slot,source.getItemBySlot(slot).copy()));
  e.viewer().connection.send(new ClientboundSetEquipmentPacket(e.entityId(),equipment));
 }
 private void motion(Echo e){
  var p=e.viewer();
  var pose=p.getPose()==Pose.CROUCHING?Pose.CROUCHING:Pose.STANDING;
  // Copy only crouch/sprint bits. Do not copy invisibility, fire or unrelated effects.
  byte flags=(byte)(p.getEntityData().get(Entity.DATA_SHARED_FLAGS_ID)&0x0A);
  p.connection.send(new ClientboundSetEntityDataPacket(e.entityId(),List.of(
    SynchedEntityData.DataValue.create(Entity.DATA_POSE,pose),
    SynchedEntityData.DataValue.create(Entity.DATA_SHARED_FLAGS_ID,flags))));
 }
 void tick(List<ServerPlayer> players,ChaseEncounter chases){
  var it=active.entrySet().iterator();
  while(it.hasNext()){
   var entry=it.next();var e=entry.getValue();var p=e.viewer();
   if(!players.contains(p)){
    // A respawn replaces ServerPlayer but may retain its network connection.
    // Never send stale cleanup to a new login.
    var replacement=replacementViewer(p,players);
    if(replacement!=null)remove(e,replacement);
    else VoiceHooks.cancel(e.profileId());
    it.remove();continue;
   }
   if(p.level()!=e.world()||!p.isAlive()||p.isCreative()||p.isSpectator()||chases.hasChase(p)
       ||!MimicPolicy.visibleRange(e.phase(),e.point().distanceToSqr(p.position()))){remove(e);it.remove();continue;}
   int age=e.ticks()+1,blocked=e.blocked();
   var phase=MimicPolicy.advance(e.phase(),age,false);
   var target=point(p,e.pattern());
   var v=e.point();
   if(phase==MimicPolicy.Phase.APPROACH){
    var delta=target.subtract(v);
    var candidate=v.add(delta.scale(Math.min(1,MimicPolicy.APPROACH_STEP/Math.max(.0001,delta.length()))));
    if(supported(p,candidate)){v=candidate;blocked=0;}else blocked++;
    boolean reached=v.distanceToSqr(target)<=.04&&clearPosition(p,target);
    phase=MimicPolicy.advance(phase,age,reached);
    if(reached)v=target;
    if(MimicPolicy.abandoned(phase,age,blocked)){remove(e);it.remove();continue;}
   }else if(phase==MimicPolicy.Phase.OBSERVE){
    if(!supported(p,v)){remove(e);it.remove();continue;}
   }else{
    v=target;
    if(!clearPosition(p,v)){remove(e);it.remove();continue;}
   }
   if(Boolean.getBoolean("unwritten.clientWorldSmokeServer")&&phase!=e.phase())
    LogUtils.getLogger().info("UNWRITTEN_CINEMATIC_MIMIC_PHASE viewer={} phase={} x={} y={} z={}",
      p.getGameProfile().name(),phase,v.x,v.y,v.z);
   if(MimicPolicy.reveal(phase,age,e.pattern().duration())){
    var reveal=v;remove(e);it.remove();chases.start(p,reveal);continue;
   }
   boolean mirror=phase==MimicPolicy.Phase.MIRROR;
   // Only a copy of the actual donor may use their voice; fictional friend aliases never do.
   if(e.ownProfile()){
    VoiceHooks.move(e.profileId(),v);
    if(age==30||age==160){
     var context=mirror?VoiceWordBank.Context.MIRROR:
       p.level().canSeeSky(p.blockPosition())?VoiceWordBank.Context.APPROACH:VoiceWordBank.Context.UNDERGROUND;
     VoiceHooks.speak(p,e.skinSource(),e.profileId(),v,context);
    }
   }
   if(age%2==0||phase!=e.phase()){
    float yaw=mirror?MimicPolicy.yaw(p.getYRot()):facing(v,p.position());
    float pitch=mirror?MimicPolicy.pitch(p.getXRot()):0;
    var change=new PositionMoveRotation(v,Vec3.ZERO,yaw,pitch);
    p.connection.send(ClientboundTeleportEntityPacket.teleport(e.entityId(),change,Set.of(),mirror?p.onGround():true));
    var head=new ClientboundRotateHeadPacket(p,(byte)((mirror?MimicPolicy.yaw(p.getYHeadRot()):yaw)*256f/360f));
    head.entityId=e.entityId();p.connection.send(head);
    if(mirror)motion(e);
   }
   var swing=mirror?p.getCurrentSwing():null;
   if(swing!=null&&swing!=e.lastSwing())p.connection.send(new ClientboundSwingAnimationPacket(e.entityId(),swing.hand(),swing.animation()));
   if(age%20==0)appearance(e);
   entry.setValue(new Echo(p,e.world(),e.entityId(),e.profileId(),e.ownProfile(),e.offlineFriend(),e.skinSource(),e.pattern(),v,age,swing,phase,blocked));
  }
 }
 void cancelIdentity(ServerPlayer p,UUID profileId){
  var e=active.get(p.getUUID());
  if(e!=null&&e.profileId().equals(profileId)){remove(e);active.remove(p.getUUID());}
 }
 static ServerPlayer replacementViewer(ServerPlayer previous,List<ServerPlayer> online){
  return online.stream().filter(p->p!=previous&&p.getUUID().equals(previous.getUUID())
      &&p.connection!=null&&p.connection==previous.connection).findFirst().orElse(null);
 }
 private void remove(Echo e){remove(e,e.viewer());}
 private void remove(Echo e,ServerPlayer recipient){
  VoiceHooks.cancel(e.profileId());
  if(recipient.level()==e.world())recipient.connection.send(new ClientboundRemoveEntitiesPacket(e.entityId()));
  if(e.ownProfile())recipient.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(e.profileId())));
 }
 void restoreAll(){active.values().forEach(this::remove);active.clear();}
 void clear(){active.values().forEach(e->VoiceHooks.cancel(e.profileId()));active.clear();nextId=-1000000000;}
}
