package com.vertexpvp.vertex.record;

import com.vertexpvp.vertex.core.trace.CombatEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

public final class ClientCritRules {
   private ClientCritRules() {
   }

   public static CombatEvent.HitKind predict(Player attacker, Entity target) {
      boolean strong = attacker.getAttackStrengthScale(0.5F) > 0.9F;
      if (!strong) {
         return CombatEvent.HitKind.WEAK;
      } else {
         boolean crit = attacker.fallDistance > 0.0
            && !attacker.onGround()
            && !attacker.onClimbable()
            && !attacker.isInWater()
            && !attacker.isMobilityRestricted()
            && !attacker.isPassenger()
            && target instanceof LivingEntity
            && !attacker.isSprinting();
         if (crit) {
            return CombatEvent.HitKind.CRIT;
         } else {
            return attacker.isSprinting() ? CombatEvent.HitKind.SPRINT_HIT : CombatEvent.HitKind.STRONG;
         }
      }
   }
}
