package dev.unwritten;
import java.util.*;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.network.PacketDistributor;

/** Only the intended viewer receives these entries. Never creates a real server player. */
final class SocialAnomalies {
 private record Ghost(ServerPlayer viewer,UUID id,String name,ServerPlayer skinSource,Object world,int age,boolean started,boolean offlineFriend){}
 private final Map<UUID,Ghost> active=new HashMap<>();
 private record Pending(ServerPlayer viewer,UUID requestId,Object world,int age){}
 private final Map<UUID,Pending> pending=new HashMap<>();
 private record Hidden(ServerPlayer viewer,ServerPlayer target,Object world,UUID copyId,int age,boolean started){}
 private final Map<UUID,Hidden> hidden=new HashMap<>();
 private final Random rng=new Random();
 boolean busy(ServerPlayer viewer){return pending.containsKey(viewer.getUUID())||active.containsKey(viewer.getUUID())||hidden.containsKey(viewer.getUUID());}
 void join(ServerPlayer viewer,List<ServerPlayer> online){
  if(busy(viewer)||!viewer.isAlive()||viewer.isCreative()||viewer.isSpectator())return;
  UUID requestId=UUID.randomUUID();
  pending.put(viewer.getUUID(),new Pending(viewer,requestId,viewer.level(),0));
  PacketDistributor.sendToPlayer(viewer,new FriendAliasRequestPayload(requestId));
 }
 Optional<UUID> pendingRequestId(ServerPlayer viewer){
  var request=pending.get(viewer.getUUID());
  return request!=null&&request.viewer()==viewer?Optional.of(request.requestId()):Optional.empty();
 }
 String activeName(ServerPlayer viewer){
  var ghost=active.get(viewer.getUUID());
  return ghost==null?null:ghost.name();
 }
 void acceptFriendAlias(ServerPlayer viewer,UUID requestId,String alias,List<ServerPlayer> online){
  var request=pending.get(viewer.getUUID());
  if(request==null||request.viewer()!=viewer||!request.requestId().equals(requestId))return;
  pending.remove(viewer.getUUID());
  if(!online.contains(viewer)||!viewer.isAlive()||viewer.isCreative()||viewer.isSpectator()||viewer.level()!=request.world())return;
  if(Boolean.getBoolean("unwritten.clientWorldSmokeServer"))
   LogUtils.getLogger().info("UNWRITTEN_CI_FRIEND_ALIAS_RESPONSE_OK");
  startGhost(viewer,online,alias,requestId);
 }
 private void startGhost(ServerPlayer viewer,List<ServerPlayer> online,String alias,UUID requestId){
  var occupied=online.stream().map(p->p.getGameProfile().name()).toList();
  var accepted=FriendAliasPolicy.accept(alias,occupied);
  boolean offlineFriend=accepted.isPresent();
  String name=accepted.orElseGet(()->SocialPolicy.choose(occupied,rng).orElse(null));
  if(name==null)return;
  UUID id=requestId; // Correlate the private profile with the client's preloaded skin.
  var source=MimicEncounter.chooseSource(viewer,online,rng);
  MimicEncounter.sendProfile(viewer,id,name,source,true,offlineFriend);
  viewer.sendSystemMessage(Component.translatable("multiplayer.player.joined",Component.literal(name)).withStyle(ChatFormatting.YELLOW));
  active.put(viewer.getUUID(),new Ghost(viewer,id,name,source,viewer.level(),0,false,offlineFriend));
 }
 private void tickPending(List<ServerPlayer> online){
  var it=pending.entrySet().iterator();
  while(it.hasNext()){
   var entry=it.next();var request=entry.getValue();var viewer=request.viewer();
   if(!online.contains(viewer)||!viewer.isAlive()||viewer.isCreative()||viewer.isSpectator()||viewer.level()!=request.world()){
    it.remove();continue;
   }
   if(request.age()+1>=FriendAliasPolicy.REQUEST_TIMEOUT_TICKS){
    it.remove();startGhost(viewer,online,"",request.requestId());
   }else entry.setValue(new Pending(viewer,request.requestId(),request.world(),request.age()+1));
  }
 }
 void hideReal(ServerPlayer viewer,List<ServerPlayer> online){
  if(busy(viewer))return;
  var candidates=online.stream().filter(p->SocialPolicy.canHide(p==viewer,p.level()==viewer.level(),p.distanceToSqr(viewer))&&p.isAlive()&&!p.isSpectator()).toList();
  if(candidates.isEmpty())return;
  var target=candidates.get(rng.nextInt(candidates.size()));
  hidden.put(viewer.getUUID(),new Hidden(viewer,target,viewer.level(),UUID.randomUUID(),0,false));
  PacketDistributor.sendToPlayer(viewer,new TabPayload(target.getUUID(),true,false));
 }
 void tick(List<ServerPlayer> online,MimicEncounter mimics,ChaseEncounter chases,Apparitions apparitions){
  tickPending(online);
  tickHidden(online,mimics,chases,apparitions);
  var it=active.entrySet().iterator();
  while(it.hasNext()){
   var e=it.next();var ghost=e.getValue();var p=ghost.viewer();
   if(!online.contains(p)){
    var replacement=MimicEncounter.replacementViewer(p,online);
    if(replacement!=null)remove(ghost,replacement,false);
    it.remove();continue;
   }
   boolean conflict=online.stream().anyMatch(real->real.getGameProfile().name().equalsIgnoreCase(ghost.name()));
   if(!p.isAlive()||p.isCreative()||p.isSpectator()||p.level()!=ghost.world()||conflict||SocialPolicy.expired(ghost.age()+1)){
    mimics.cancelIdentity(p,ghost.id());
    remove(ghost,!conflict&&p.isAlive()&&!p.isCreative()&&!p.isSpectator());it.remove();
   }else {
    int cue=SocialPolicy.ghostCue(ghost.age());
    if(cue!=0)whisper(p,ghost.name(),"event.unwritten.social.ghost."+cue);
    boolean started=ghost.started();
    if(SocialPolicy.ghostRevealOpportunity(ghost.age(),started)&&!mimics.active(p)&&!chases.hasChase(p)&&!apparitions.hasWatcher(p))
     started=ghost.offlineFriend()?mimics.startFriend(p,ghost.id(),ghost.name(),ghost.skinSource()):mimics.start(p,ghost.id(),ghost.name(),ghost.skinSource());
    e.setValue(new Ghost(p,ghost.id(),ghost.name(),ghost.skinSource(),ghost.world(),ghost.age()+1,started,ghost.offlineFriend()));
   }
  }
 }
 private void tickHidden(List<ServerPlayer> online,MimicEncounter mimics,ChaseEncounter chases,Apparitions apparitions){
  var it=hidden.entrySet().iterator();
  while(it.hasNext()){
   var entry=it.next();var h=entry.getValue();var p=h.viewer();var target=h.target();
   if(!online.contains(p)){
    var replacement=MimicEncounter.replacementViewer(p,online);
    if(replacement!=null)PacketDistributor.sendToPlayer(replacement,new TabPayload(target.getUUID(),false,false));
    it.remove();continue;
   }
   boolean connected=online.contains(target);
   boolean eligible=p.isAlive()&&!p.isCreative()&&!p.isSpectator()&&p.level()==h.world();
   boolean far=connected&&target.isAlive()&&!target.isSpectator()&&SocialPolicy.canHide(false,p.level()==target.level(),p.distanceToSqr(target));
   boolean stillCopy=mimics.activeIdentity(p,h.copyId());
   if(!eligible||!far||SocialPolicy.endHidden(h.age(),h.started(),stillCopy)){
    mimics.cancelIdentity(p,h.copyId());
    PacketDistributor.sendToPlayer(p,new TabPayload(target.getUUID(),false,connected&&eligible));
    it.remove();continue;
   }
   if(SocialPolicy.departureCue(h.age()))whisper(p,target.getGameProfile().name(),"event.unwritten.social.departure");
   boolean started=h.started();
   if(!started&&SocialPolicy.copyOpportunity(h.age())&&!mimics.active(p)&&!chases.hasChase(p)&&!apparitions.hasWatcher(p)){
    started=mimics.startCopy(p,h.copyId(),target);
   }
   entry.setValue(new Hidden(p,target,h.world(),h.copyId(),h.age()+1,started));
  }
 }
 private static void whisper(ServerPlayer viewer,String name,String key){
  // A local narrative system message, not a signed player chat or a real message from the named account.
  viewer.sendSystemMessage(Component.translatable("commands.message.display.incoming",
   Component.literal(name),Component.translatable(key)).withStyle(ChatFormatting.GRAY,ChatFormatting.ITALIC));
 }
 private void remove(Ghost g,boolean announce){remove(g,g.viewer(),announce);}
 private void remove(Ghost g,ServerPlayer recipient,boolean announce){
  recipient.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(g.id())));
  if(announce)recipient.sendSystemMessage(Component.translatable("multiplayer.player.left",Component.literal(g.name())).withStyle(ChatFormatting.YELLOW));
 }
 void restoreAll(){pending.clear();active.values().forEach(g->remove(g,false));active.clear();hidden.values().forEach(h->PacketDistributor.sendToPlayer(h.viewer(),new TabPayload(h.target().getUUID(),false,false)));hidden.clear();}
 void clear(){pending.clear();active.clear();hidden.clear();}
}
