package name.modid.client.mixin;

import com.vertexpvp.vertex.record.CombatPackets;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.sounds.SoundEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ClientPacketListener.class})
public abstract class VertexPacketMixin {
   @Inject(
      method = {"handleDamageEvent"},
      at = {@At("RETURN")}
   )
   private void vertex$onDamageEvent(ClientboundDamageEventPacket packet, CallbackInfo ci) {
      CombatPackets.damage(packet.entityId(), packet.sourceCauseId(), packet.sourceDirectId());
   }

   @Inject(
      method = {"handleAnimate"},
      at = {@At("RETURN")}
   )
   private void vertex$onAnimate(ClientboundAnimatePacket packet, CallbackInfo ci) {
      CombatPackets.animate(packet.getId(), packet.getAction());
   }

   @Inject(
      method = {"handleSoundEvent"},
      at = {@At("RETURN")}
   )
   private void vertex$onSound(ClientboundSoundPacket packet, CallbackInfo ci) {
      CombatPackets.sound(((SoundEvent)packet.getSound().value()).location(), packet.getX(), packet.getY(), packet.getZ());
   }

   @Inject(
      method = {"handleSetEntityMotion"},
      at = {@At("RETURN")}
   )
   private void vertex$onMotion(ClientboundSetEntityMotionPacket packet, CallbackInfo ci) {
      CombatPackets.motion(packet.getId(), packet.getMovement().x, packet.getMovement().y, packet.getMovement().z);
   }
}
