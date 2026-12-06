package name.modid.client.mixin;
import name.modid.client.combat.CombatTelemetry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(ClientPacketListener.class)
public class OpponentEventMixin {
    @Inject(method="handleEntityEvent", at=@At("TAIL"))
    private void ratings$entityEvent(ClientboundEntityEventPacket packet, CallbackInfo ci) {
        var level = Minecraft.getInstance().level;
        if (level != null && packet.getEventId() == EntityEvent.PROTECTED_FROM_DEATH && packet.getEntity(level) instanceof Player p) CombatTelemetry.totem(p);
    }
}
