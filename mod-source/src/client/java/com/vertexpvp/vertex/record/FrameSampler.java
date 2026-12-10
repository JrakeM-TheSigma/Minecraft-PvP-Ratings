package com.vertexpvp.vertex.record;

import com.vertexpvp.vertex.core.trace.ControlInput;
import com.vertexpvp.vertex.core.trace.EffectState;
import com.vertexpvp.vertex.core.trace.ParticipantFrame;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

final class FrameSampler {
   private final Map<Integer, FrameSampler.Previous> previous = new HashMap<>();

   ParticipantFrame sample(LivingEntity e, boolean isLocalPlayer) {
      Vec3 pos = e.position();
      FrameSampler.Previous prev = this.previous.get(e.getId());
      Vec3 velocity = prev == null ? Vec3.ZERO : pos.subtract(prev.position());
      ControlInput input = null;
      float attackStrength = -1.0F;
      double fallDistance = -1.0;
      if (isLocalPlayer && e instanceof LocalPlayer local) {
         Input keys = local.input.keyPresses;
         input = new ControlInput(keys.forward(), keys.backward(), keys.left(), keys.right(), keys.jump(), keys.shift(), keys.sprint());
         attackStrength = local.getAttackStrengthScale(0.5F);
         fallDistance = local.fallDistance;
      }

      boolean swingStart = e.swinging && (prev == null || !prev.swinging() || e.getAttackAnim(0.0F) < prev.swingProgress());
      this.previous.put(e.getId(), new FrameSampler.Previous(pos, e.swinging, e.getAttackAnim(0.0F), e.hurtTime));
      ItemStack held = e.getMainHandItem();
      String mainHand = itemId(held);
      List<String> armor = List.of(
         itemId(e.getItemBySlot(EquipmentSlot.HEAD)),
         itemId(e.getItemBySlot(EquipmentSlot.CHEST)),
         itemId(e.getItemBySlot(EquipmentSlot.LEGS)),
         itemId(e.getItemBySlot(EquipmentSlot.FEET))
      );
      Integer selectedSlot = null;
      List<EffectState> effects = null;
      if (isLocalPlayer && e instanceof LocalPlayer local) {
         selectedSlot = local.getInventory().getSelectedSlot();
         effects = new ArrayList<>();

         for (MobEffectInstance effect : local.getActiveEffects()) {
            effects.add(new EffectState(effect.getEffect().getRegisteredName(), effect.getAmplifier(), effect.isInfiniteDuration() ? -1 : effect.getDuration()));
         }
      }

      return new ParticipantFrame(
         pos.x,
         pos.y,
         pos.z,
         e.getYRot(),
         e.getXRot(),
         e.getYHeadRot(),
         e.yBodyRot,
         velocity.x,
         velocity.y,
         velocity.z,
         e.onGround(),
         e.isSprinting(),
         e.isShiftKeyDown(),
         input,
         e.getHealth(),
         attackStrength,
         fallDistance,
         swingStart,
         e.hurtTime,
         mainHand,
         held.hasFoil(),
         itemId(e.getOffhandItem()),
         armor,
         e.getAbsorptionAmount(),
         e.isUsingItem(),
         selectedSlot,
         pingMs(e),
         effects,
         e.isBlocking(),
         e.isUsingItem() ? itemId(e.getUseItem()) : null,
         e.isUsingItem() ? e.getTicksUsingItem() : null,
         shieldCooldown(e, isLocalPlayer),
         crossbowLoaded(e)
      );
   }

   private static String itemId(ItemStack stack) {
      return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
   }

   private static Float shieldCooldown(LivingEntity e, boolean isLocalPlayer) {
      if (isLocalPlayer && e instanceof Player player) {
         ItemStack shield = e.getOffhandItem().is(Items.SHIELD) ? e.getOffhandItem() : (e.getMainHandItem().is(Items.SHIELD) ? e.getMainHandItem() : null);
         return shield == null ? null : player.getCooldowns().getCooldownPercent(shield, 0.0F);
      } else {
         return null;
      }
   }

   private static Boolean crossbowLoaded(LivingEntity e) {
      ItemStack main = e.getMainHandItem();
      ItemStack off = e.getOffhandItem();
      return !main.is(Items.CROSSBOW) && !off.is(Items.CROSSBOW)
         ? null
         : main.is(Items.CROSSBOW) && CrossbowItem.isCharged(main) || off.is(Items.CROSSBOW) && CrossbowItem.isCharged(off);
   }

   private static Integer pingMs(LivingEntity e) {
      ClientPacketListener connection = Minecraft.getInstance().getConnection();
      if (e instanceof Player && connection != null) {
         PlayerInfo info = connection.getPlayerInfo(e.getUUID());
         return info == null ? null : info.getLatency();
      } else {
         return null;
      }
   }

   void retainOnly(Set<Integer> ids) {
      this.previous.keySet().retainAll(ids);
   }

   void reset() {
      this.previous.clear();
   }

   private static record Previous(Vec3 position, boolean swinging, float swingProgress, int hurtTime) {
   }
}
