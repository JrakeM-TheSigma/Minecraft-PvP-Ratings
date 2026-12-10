package com.vertexpvp.vertex.core.detect;

import com.vertexpvp.vertex.core.trace.CombatEvent;
import com.vertexpvp.vertex.core.trace.DuelTrace;
import com.vertexpvp.vertex.core.trace.ParticipantFrame;
import java.util.List;

final class AxeDetectors {
   static final int SHIELD_DISABLE_TICKS = 100;
   static final int SHIELD_RAISE_TICKS = 5;
   static final int SWAP_LOOKBACK = 30;
   static final int PRELOAD_TICKS = 30;
   static final int ARROW_FLIGHT_TICKS = 40;
   static final int SHIELD_DOWN_WINDOW = 10;
   static final double SHIELD_DOWN_DISTANCE = 4.5;

   private AxeDetectors() {
   }

   static boolean isShieldEvent(CombatEvent e) {
      return e.type() == CombatEvent.Type.BLOCKED || e.type() == CombatEvent.Type.SHIELD_DISABLED;
   }

   static void add(DuelTrace trace, List<Integer> group, List<CombatEvent> events, int start, int end, List<Observation> obs) {
      for (int i = 0; i < events.size(); i++) {
         CombatEvent e = events.get(i);
         if (e.tick() >= start && e.tick() <= end && e.attacker() >= 0 && e.victim() >= 0) {
            switch (e.type()) {
               case BLOCKED:
                  obs.add(
                     e.kind() == CombatEvent.HitKind.ARROW
                        ? new Observation(e.tick(), Technique.ARROW_BLOCKED, e.victim(), false, "")
                        : new Observation(
                           e.tick(), Technique.SHIELD_BLOCK, e.victim(), false, Double.isNaN(e.range()) ? "" : String.format("range %.1f blocks", e.range())
                        )
                  );
                  break;
               case SHIELD_DISABLED:
                  disabled(trace, e, events, obs);
                  break;
               case ARROW_FIRED:
                  fired(trace, e, events, obs);
            }
         }
      }

      for (int idx : group) {
         hit(trace, events.get(idx), events, obs);
      }
   }

   private static void disabled(DuelTrace trace, CombatEvent e, List<CombatEvent> events, List<Observation> obs) {
      int a = e.attacker();
      int v = e.victim();
      int t = e.tick();
      obs.add(new Observation(t, Technique.SHIELD_DISABLED, a, false, ""));
      CombatEvent punish = null;

      for (CombatEvent h : events) {
         if (h.type() == CombatEvent.Type.HIT && h.attacker() == a && h.victim() == v && h.tick() > t && h.tick() <= t + 100) {
            punish = h;
            break;
         }
      }

      if (punish != null) {
         ParticipantFrame f = trace.state(punish.tick() - 1, a);
         String with = f.holdsSword() ? ", with the sword" : (f.holdsAxe() ? ", with the axe" : "");
         obs.add(new Observation(punish.tick(), Technique.DISABLE_PUNISHED, a, false, punish.tick() - t + " ticks after the disable" + with));
      } else {
         obs.add(new Observation(t, Technique.DISABLE_UNPUNISHED, a, false, "no hit in the 5 s it was down"));
      }

      int swapTick = -1;
      if (trace.state(t - 1, a).holdsAxe()) {
         for (int u = t - 1; u >= Math.max(1, t - 30); u--) {
            if (!trace.state(u - 1, a).holdsAxe() && trace.state(u, a).holdsAxe()) {
               swapTick = u;
               break;
            }
         }
      }

      if (swapTick >= 0) {
         obs.add(new Observation(t, Technique.AXE_SWAP_ON_SHIELD, a, false, "disabled " + (t - swapTick) + " ticks after switching to the axe"));
         boolean heldThrough = true;

         for (int ux = swapTick; ux < t; ux++) {
            ParticipantFrame f = trace.state(ux, v);
            if (!f.usingItem() || !f.holdsShield()) {
               heldThrough = false;
               break;
            }
         }

         if (heldThrough) {
            obs.add(new Observation(t, Technique.BLOCKED_INTO_AXE, v, false, "shield up through their " + (t - swapTick) + "-tick switch to the axe"));
         }
      }
   }

   private static void fired(DuelTrace trace, CombatEvent e, List<CombatEvent> events, List<Observation> obs) {
      int a = e.attacker();
      int t = e.tick();
      ParticipantFrame before = trace.state(t - 1, a);
      if ("minecraft:crossbow".equals(before.mainHand()) || "minecraft:crossbow".equals(before.offHand())) {
         boolean usedJustBefore = false;

         for (int u = Math.max(0, t - 30); u < t - 1; u++) {
            if (trace.state(u, a).usingItem()) {
               usedJustBefore = true;
               break;
            }
         }

         if (!usedJustBefore) {
            obs.add(new Observation(t, Technique.CROSSBOW_PRELOADED, a, false, "fired without loading first"));
         }
      }

      for (CombatEvent h : events) {
         boolean arrowArrived = (h.type() == CombatEvent.Type.HIT || h.type() == CombatEvent.Type.BLOCKED)
            && h.kind() == CombatEvent.HitKind.ARROW
            && h.attacker() == a
            && h.tick() >= t
            && h.tick() <= t + 40;
         if (arrowArrived) {
            return;
         }
      }

      obs.add(new Observation(t, Technique.ARROW_MISSED, a, false, Double.isNaN(e.range()) ? "" : String.format("shot from %.1f blocks", e.range())));
   }

   private static void hit(DuelTrace trace, CombatEvent e, List<CombatEvent> events, List<Observation> obs) {
      int a = e.attacker();
      int v = e.victim();
      int t = e.tick();
      if (e.kind() == CombatEvent.HitKind.ARROW) {
         obs.add(new Observation(t, Technique.ARROW_LANDED, a, false, Double.isNaN(e.range()) ? "" : String.format("from %.1f blocks", e.range())));
      } else {
         ParticipantFrame attacker = trace.state(t - 1, a);
         ParticipantFrame victim = trace.state(t - 1, v);
         if (e.kind() == CombatEvent.HitKind.CRIT && attacker.holdsAxe()) {
            obs.add(new Observation(t, Technique.AXE_CRIT, a, false, ""));
         }

         if (victim.holdsShield()) {
            if (Boolean.TRUE.equals(victim.blocking()) && Boolean.TRUE.equals(trace.state(t - 2, v).blocking())) {
               obs.add(new Observation(t, Technique.BACKSTAB, a, false, e.kind() == CombatEvent.HitKind.CRIT ? "a crit" : ""));
            } else {
               boolean raising = victim.usingItem() && "minecraft:shield".equals(victim.useItem());
               if (raising && Boolean.FALSE.equals(victim.blocking())) {
                  Integer ticks = victim.useTicks();
                  obs.add(
                     new Observation(
                        t, Technique.LATE_BLOCK, v, false, ticks == null ? "" : "raised " + ticks + " tick" + (ticks == 1 ? "" : "s") + " before; it needs 5"
                     )
                  );
               } else {
                  if (shieldDown(trace, events, v, a, t)) {
                     obs.add(new Observation(t, Technique.SHIELD_DOWN, v, false, ""));
                  }
               }
            }
         }
      }
   }

   private static boolean shieldDown(DuelTrace trace, List<CombatEvent> events, int v, int a, int t) {
      int from = t - 10;
      if (from < 0) {
         return false;
      } else {
         for (int u = from; u < t; u++) {
            ParticipantFrame f = trace.state(u, v);
            if (f.usingItem() || f.swingStart() || !f.holdsShield()) {
               return false;
            }
         }

         if (trace.state(from, v).distanceTo(trace.state(from, a)) > 4.5) {
            return false;
         } else {
            Float cooldown = trace.state(t - 1, v).shieldCooldown();
            if (cooldown != null && cooldown > 0.0F) {
               return false;
            } else {
               for (CombatEvent d : events) {
                  if (d.type() == CombatEvent.Type.SHIELD_DISABLED && d.victim() == v && d.tick() < t && d.tick() >= t - 100) {
                     return false;
                  }
               }

               return true;
            }
         }
      }
   }
}
