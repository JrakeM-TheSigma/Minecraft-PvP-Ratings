package com.vertexpvp.vertex.core.trace;

public record CombatEvent(
   int tick,
   CombatEvent.Type type,
   int attacker,
   int victim,
   CombatEvent.HitKind kind,
   CombatEvent.HitKind predictedKind,
   boolean serverConfirmed,
   double range,
   double knockbackX,
   double knockbackY,
   double knockbackZ
) {
   public boolean hasKnockback() {
      return !Double.isNaN(this.knockbackX);
   }

   public double horizontalKnockback() {
      return this.hasKnockback() ? Math.sqrt(this.knockbackX * this.knockbackX + this.knockbackZ * this.knockbackZ) : Double.NaN;
   }

   public static enum HitKind {
      CRIT,
      SPRINT_HIT,
      STRONG,
      WEAK,
      MOB,
      ARROW,
      UNKNOWN;
   }

   public static enum Type {
      HIT,
      NO_DAMAGE,
      DEATH,
      BLOCKED,
      SHIELD_DISABLED,
      ARROW_FIRED;
   }
}
