package com.vertexpvp.vertex.core.detect;

public enum Technique {
   CRIT_LANDED("Crit", Technique.Level.FUNDAMENTAL, "A fully charged hit while falling and not sprinting: 1.5x damage, little knockback."),
   SPRINT_HIT_LANDED("Sprint hit", Technique.Level.FUNDAMENTAL, "A fully charged hit while sprinting: normal damage, extra knockback that pushes them away."),
   FALLING_SPRINT_HIT("Falling sprint hit", Technique.Level.ADVANCED, "A sprint hit thrown on the way down from a jump, keeping the extra knockback."),
   WEAK_HIT("Weak hit", Technique.Level.FUNDAMENTAL, "A hit thrown before your attack recharged: much less damage and knockback."),
   NO_SPRINT_RESET("No sprint reset", Technique.Level.CORE, "A follow-up hit without re-sprinting first, so it lost the extra knockback."),
   SPRINT_RESET(
      "Sprint reset (W-tap)",
      Technique.Level.CORE,
      "Letting go of W (or sprint) briefly after a hit and pressing it again, so the next hit is a sprint hit too."
   ),
   THREE_BLOCK_HIT("Edge-of-reach hit", Technique.Level.CORE, "A hit landed from about 3 blocks, the edge of reach, where they can't easily hit back."),
   CLOSE_RANGE_HIT("Close-range hit", Technique.Level.FUNDAMENTAL, "A hit landed from very close, where knockback buys little space and trades are likely."),
   S_TAP("S-tap", Technique.Level.CORE, "Tapping S just before or after a hit to keep spacing, so they land short and you stay in reach."),
   HIT_WHILE_RISING("Hit while rising", Technique.Level.CORE, "Getting hit on the way up from a jump, when you can't crit back yet."),
   FAILED_JUMP_IN("Failed jump-in", Technique.Level.CORE, "Jumping toward them and getting hit before you could land anything."),
   CROUCHING_WHEN_HIT("Crouching when hit", Technique.Level.FUNDAMENTAL, "Getting hit while crouching, which slows you and makes you easy to follow up on."),
   JUMP_RESET("Jump reset", Technique.Level.CORE, "Jumping right as their hit lands, which cuts the knockback so you stay close."),
   BACKED_OFF_AFTER_HIT("Backed off after a hit", Technique.Level.CORE, "Moving away right after getting hit to reset the fight instead of trading."),
   NO_RESPONSE("No response", Technique.Level.FUNDAMENTAL, "Taking a sprint hit and doing nothing about it: no jump reset, no backing off, no hit back."),
   COMBO("Combo", Technique.Level.CORE, "Three or more hits in a row without being hit back."),
   TRADE("Trade", Technique.Level.FUNDAMENTAL, "Both players landed hits in the same exchange."),
   FIRST_HIT("First hit", Technique.Level.FUNDAMENTAL, "The first hit of the fight."),
   WHIFF("Whiff", Technique.Level.FUNDAMENTAL, "A swing that missed while they were close, which resets your attack for nothing."),
   WHIFF_PUNISHED("Whiff punished", Technique.Level.CORE, "A missed swing that they answered with a hit while you were recharging."),
   SERVER_DISAGREED(
      "Server disagreed", Technique.Level.FUNDAMENTAL, "Your game showed one kind of hit but the server counted another, usually from ping or a sprint desync."
   ),
   BEATEN_TO_THE_HIT("Beaten to the hit", Technique.Level.CORE, "Both of you were charged and in reach, and they clicked first."),
   NOT_RECHARGED("Not recharged", Technique.Level.CORE, "They hit you while your attack was still recharging from a recent swing."),
   SWEEP_COUNTERED("Sweep countered", Technique.Level.ADVANCED, "A grounded, non-sprinting full hit (a sweep, little knockback) that got hit straight back."),
   RUN_IN("Run in", Technique.Level.FUNDAMENTAL, "Sprinting straight into reach on the ground to open the exchange."),
   SNEAK_TAP("Sneak-tap", Technique.Level.CORE, "Tapping sneak between hits so the next one is a sprint hit again."),
   STRAFE("Strafe", Technique.Level.CORE, "Moving left or right relative to them during the exchange, so their aim and line are off."),
   CIRCLE_STRAFE("Circle strafe", Technique.Level.CORE, "Holding one strafe direction while landing hits, so they struggle to aim back."),
   HIT_SELECT("Hit select", Technique.Level.CORE, "Landing your hit in the same moment theirs lands on you."),
   UPPERCUT("Uppercut", Technique.Level.CORE, "A sprint hit thrown while hopping forward, still rising."),
   RESET_CRIT("Reset crit (P-crit)", Technique.Level.ADVANCED, "A crit off the launch from their hit, without pressing jump."),
   CRIT_COUNTER("Crit counter", Technique.Level.ADVANCED, "Answering their crit with a crit of your own."),
   DOUBLE_CRIT("Double crit", Technique.Level.ADVANCED, "Landing a crit, taking their hit back, then critting again off its knockback."),
   CRIT_CHAIN("Crit chain", Technique.Level.ADVANCED, "Three or more crits in a row without being hit back."),
   BAIT("Bait", Technique.Level.CORE, "Backing off so they chase, then hitting them as they arrive."),
   CRIT_DEFLECTION("Crit deflection", Technique.Level.ADVANCED, "Sprint-hitting them the moment they land from a jump, when their crit chance is gone."),
   SHIELD_BLOCK("Shield block", Technique.Level.FUNDAMENTAL, "Their melee hit landed on your raised shield: no damage, and you slide back a little."),
   ARROW_BLOCKED("Arrow blocked", Technique.Level.FUNDAMENTAL, "Their arrow hit your raised shield and did nothing."),
   LATE_BLOCK("Late block", Technique.Level.CORE, "You started raising the shield but it wasn't up yet (it takes 5 ticks), so the hit got through."),
   SHIELD_DOWN(
      "Shield down", Technique.Level.FUNDAMENTAL, "Hit while holding a shield you weren't raising, though they'd been close and you weren't attacking."
   ),
   SHIELD_DISABLED("Shield disabled", Technique.Level.CORE, "An axe hit their raised shield, which knocks it out for 5 seconds."),
   DISABLE_PUNISHED("Disable punished", Technique.Level.CORE, "A hit landed while their shield was still disabled by your axe."),
   DISABLE_UNPUNISHED(
      "Disable not punished", Technique.Level.CORE, "Your axe disabled their shield but you didn't land a hit in the 5 seconds before it came back."
   ),
   AXE_SWAP_ON_SHIELD("Axe switch on a shield", Technique.Level.CORE, "Switching to the axe while they held the shield up, then disabling it."),
   BLOCKED_INTO_AXE("Blocked into the axe", Technique.Level.CORE, "Kept the shield up while they switched to the axe, so it got disabled."),
   AXE_CRIT("Axe crit", Technique.Level.CORE, "A crit with the axe: the hardest-hitting melee attack in the kit."),
   ARROW_LANDED("Arrow hit", Technique.Level.FUNDAMENTAL, "An arrow from your bow or crossbow hit them."),
   ARROW_MISSED("Arrow missed", Technique.Level.FUNDAMENTAL, "An arrow you shot didn't hit them or their shield."),
   CROSSBOW_PRELOADED(
      "Crossbow preloaded", Technique.Level.CORE, "A crossbow shot fired straight away because you loaded it earlier, so there was no wind-up for them to see."
   ),
   BACKSTAB("Backstab", Technique.Level.ADVANCED, "A hit that got past their raised shield by coming from the side or behind, where the shield doesn't cover.");

   private final String label;
   private final Technique.Level level;
   private final String definition;

   private Technique(String label, Technique.Level level, String definition) {
      this.label = label;
      this.level = level;
      this.definition = definition;
   }

   public String label() {
      return this.label;
   }

   public Technique.Level level() {
      return this.level;
   }

   public String definition() {
      return this.definition;
   }

   public Technique buildsOn() {
      return switch (this) {
         case FALLING_SPRINT_HIT, NO_SPRINT_RESET, SPRINT_RESET -> SPRINT_HIT_LANDED;
         default -> null;
         case S_TAP, COMBO -> SPRINT_RESET;
         case FAILED_JUMP_IN -> HIT_WHILE_RISING;
         case WHIFF_PUNISHED -> WHIFF;
         case NOT_RECHARGED -> WEAK_HIT;
         case SWEEP_COUNTERED -> CLOSE_RANGE_HIT;
         case SNEAK_TAP -> SPRINT_RESET;
         case CIRCLE_STRAFE -> STRAFE;
         case HIT_SELECT, UPPERCUT, CRIT_DEFLECTION -> SPRINT_HIT_LANDED;
         case RESET_CRIT, CRIT_CHAIN -> CRIT_LANDED;
         case CRIT_COUNTER, DOUBLE_CRIT -> RESET_CRIT;
         case BAIT -> BACKED_OFF_AFTER_HIT;
         case ARROW_BLOCKED, LATE_BLOCK, SHIELD_DOWN, BLOCKED_INTO_AXE -> SHIELD_BLOCK;
         case DISABLE_PUNISHED, DISABLE_UNPUNISHED, AXE_SWAP_ON_SHIELD -> SHIELD_DISABLED;
         case AXE_CRIT -> CRIT_LANDED;
         case ARROW_MISSED, CROSSBOW_PRELOADED -> ARROW_LANDED;
         case BACKSTAB -> SHIELD_BLOCK;
      };
   }

   public boolean practisable() {
      return switch (this) {
         case CRIT_LANDED, SPRINT_HIT_LANDED, FALLING_SPRINT_HIT, SPRINT_RESET, THREE_BLOCK_HIT, S_TAP, JUMP_RESET, BACKED_OFF_AFTER_HIT, COMBO, RUN_IN, SNEAK_TAP, STRAFE, CIRCLE_STRAFE, HIT_SELECT, UPPERCUT, RESET_CRIT, CRIT_COUNTER, DOUBLE_CRIT, CRIT_CHAIN, BAIT, CRIT_DEFLECTION, SHIELD_BLOCK, ARROW_BLOCKED, SHIELD_DISABLED, DISABLE_PUNISHED, AXE_SWAP_ON_SHIELD, AXE_CRIT, ARROW_LANDED, CROSSBOW_PRELOADED, BACKSTAB -> true;
         default -> false;
      };
   }

   public static enum Level {
      FUNDAMENTAL("Fundamentals"),
      CORE("Core skills"),
      ADVANCED("Advanced");

      private final String label;

      private Level(String label) {
         this.label = label;
      }

      public String label() {
         return this.label;
      }
   }
}
