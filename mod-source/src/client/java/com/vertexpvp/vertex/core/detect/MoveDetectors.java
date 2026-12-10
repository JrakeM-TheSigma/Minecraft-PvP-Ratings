package com.vertexpvp.vertex.core.detect;

import com.vertexpvp.vertex.core.trace.CombatEvent;
import com.vertexpvp.vertex.core.trace.ControlInput;
import com.vertexpvp.vertex.core.trace.DuelTrace;
import com.vertexpvp.vertex.core.trace.ParticipantFrame;
import java.util.List;

final class MoveDetectors {
   static final int HIT_SELECT_TICKS = 1;
   static final double RUN_IN_SPEED = 0.15;
   static final int RUN_IN_WINDOW = 10;
   static final double STRAFE_SPEED = 0.08;
   static final int STRAFE_MIN_TICKS = 8;
   static final int CIRCLE_STRAFE_RUN = 15;
   static final int CRIT_COUNTER_TICKS = 15;
   static final int DOUBLE_CRIT_TICKS = 30;
   static final int CRIT_CHAIN_GAP = 20;
   static final int CRIT_CHAIN_MIN = 3;
   static final int RESET_CRIT_LAUNCH_TICKS = 15;
   static final int DEFLECTION_AIR_WINDOW = 6;
   static final int SNEAK_TAP_GAP = 25;

   private MoveDetectors() {
   }

   static void add(DuelTrace trace, List<Integer> group, List<CombatEvent> events, int start, int end, List<Observation> obs) {
      for (int k = 0; k < group.size(); k++) {
         CombatEvent e = events.get(group.get(k));
         int a = e.attacker();
         int v = e.victim();
         int t = e.tick();
         ParticipantFrame attacker = trace.state(t - 1, a);
         ParticipantFrame victim = trace.state(t - 1, v);
         if (trace.participants().get(a).player() && e.kind() != CombatEvent.HitKind.ARROW) {
            if (k == 0) {
               runIn(trace, e, obs);
            }

            for (int j = 0; j < group.size(); j++) {
               CombatEvent h = events.get(group.get(j));
               if (j != k && h.attacker() == v && h.victim() == a && h.tick() <= t && t - h.tick() <= 1) {
                  obs.add(new Observation(t, Technique.HIT_SELECT, a, false, t == h.tick() ? "same tick as theirs" : t - h.tick() + " ticks after theirs"));
                  break;
               }
            }

            if (e.kind() == CombatEvent.HitKind.SPRINT_HIT) {
               if (!attacker.onGround() && attacker.ascending()) {
                  obs.add(new Observation(t, Technique.UPPERCUT, a, false, ""));
               }

               if (victim.onGround() && jumpedBetween(trace, v, t - 6, t - 2)) {
                  obs.add(new Observation(t, Technique.CRIT_DEFLECTION, a, !isRecorder(trace, v), "as they landed"));
               }
            }

            if (e.kind() == CombatEvent.HitKind.CRIT) {
               crits(trace, group, events, k, obs);
            }

            sneakTap(trace, group, events, k, obs);
         }
      }

      critChains(group, events, obs);

      for (int p = 0; p < trace.participants().size(); p++) {
         strafe(trace, group, events, p, start, end, obs);
      }
   }

   private static boolean isRecorder(DuelTrace trace, int p) {
      return trace.participants().get(p).recorder();
   }

   private static boolean jumpedBetween(DuelTrace trace, int p, int from, int to) {
      boolean airborne = false;

      for (int u = Math.max(0, from); u <= to + 1; u++) {
         ParticipantFrame f = trace.state(u, p);
         if (f.hurtTime() > 0) {
            return false;
         }

         airborne |= u <= to && !f.onGround();
      }

      return airborne;
   }

   private static void runIn(DuelTrace trace, CombatEvent first, List<Observation> obs) {
      int a = first.attacker();
      int v = first.victim();
      int t = first.tick();
      int from = t - 10;
      if (from >= 1) {
         int sprinting = 0;
         int grounded = 0;

         for (int u = from; u < t; u++) {
            ParticipantFrame f = trace.state(u, a);
            sprinting += f.sprinting() ? 1 : 0;
            grounded += f.onGround() ? 1 : 0;
         }

         double closing = (gap(trace, from, a, v) - gap(trace, t - 1, a, v)) / 10.0;
         double own = towards(trace, from, t - 1, a, v) / 10.0;
         if (sprinting >= 7 && grounded >= 7 && own >= 0.15 && closing > 0.0) {
            obs.add(new Observation(t, Technique.RUN_IN, a, false, String.format("closing %.2f blocks/tick", own)));
         }
      }
   }

   private static double gap(DuelTrace trace, int t, int a, int v) {
      ParticipantFrame fa = trace.state(t, a);
      ParticipantFrame fv = trace.state(t, v);
      return Math.hypot(fv.x() - fa.x(), fv.z() - fa.z());
   }

   private static double towards(DuelTrace trace, int from, int to, int a, int v) {
      ParticipantFrame a0 = trace.state(from, a);
      ParticipantFrame a1 = trace.state(to, a);
      ParticipantFrame v0 = trace.state(from, v);
      double dx = v0.x() - a0.x();
      double dz = v0.z() - a0.z();
      double len = Math.hypot(dx, dz);
      return len < 1.0E-6 ? 0.0 : ((a1.x() - a0.x()) * dx + (a1.z() - a0.z()) * dz) / len;
   }

   private static void crits(DuelTrace trace, List<Integer> group, List<CombatEvent> events, int k, List<Observation> obs) {
      CombatEvent e = events.get(group.get(k));
      int a = e.attacker();
      int v = e.victim();
      int t = e.tick();
      CombatEvent previous = k > 0 ? events.get(group.get(k - 1)) : null;
      if (previous != null && previous.attacker() == v && previous.kind() == CombatEvent.HitKind.CRIT && t - previous.tick() <= 15) {
         obs.add(new Observation(t, Technique.CRIT_COUNTER, a, false, t - previous.tick() + " ticks after their crit"));
      }

      boolean theirHitSince = false;

      for (int j = k - 1; j >= 0; j--) {
         CombatEvent h = events.get(group.get(j));
         if (t - h.tick() > 30) {
            break;
         }

         if (h.attacker() == v) {
            theirHitSince = true;
         } else if (h.attacker() == a) {
            if (h.kind() == CombatEvent.HitKind.CRIT && theirHitSince) {
               obs.add(new Observation(t, Technique.DOUBLE_CRIT, a, false, ""));
            }
            break;
         }
      }

      ControlInput keys = trace.state(t - 1, a).input();
      if (keys != null) {
         boolean launched = false;
         int j = k - 1;

         while (j >= 0) {
            CombatEvent hx = events.get(group.get(j));
            if (t - hx.tick() <= 15) {
               if (hx.attacker() != v || hx.victim() != a) {
                  j--;
                  continue;
               } else {
                  launched = true;

                  for (int u = hx.tick(); u < t; u++) {
                     ControlInput in = trace.state(u, a).input();
                     if (in == null || in.jump()) {
                        return;
                     }
                  }
               }
            }
            break;
         }

         if (launched) {
            obs.add(new Observation(t, Technique.RESET_CRIT, a, false, "no jump pressed"));
         }
      }
   }

   private static void critChains(List<Integer> group, List<CombatEvent> events, List<Observation> obs) {
      int runOwner = -1;
      int runLength = 0;
      int lastTick = 0;

      for (int idx : group) {
         CombatEvent e = events.get(idx);
         boolean continues = e.kind() == CombatEvent.HitKind.CRIT && e.attacker() == runOwner && e.tick() - lastTick <= 20;
         if (continues) {
            runLength++;
         } else {
            report(runOwner, runLength, lastTick, obs);
            runOwner = e.kind() == CombatEvent.HitKind.CRIT ? e.attacker() : -1;
            runLength = e.kind() == CombatEvent.HitKind.CRIT ? 1 : 0;
         }

         lastTick = e.tick();
      }

      report(runOwner, runLength, lastTick, obs);
   }

   private static void report(int owner, int length, int tick, List<Observation> obs) {
      if (owner >= 0 && length >= 3) {
         obs.add(new Observation(tick, Technique.CRIT_CHAIN, owner, false, length + " crits in a row"));
      }
   }

   private static void sneakTap(DuelTrace trace, List<Integer> group, List<CombatEvent> events, int k, List<Observation> obs) {
      CombatEvent e = events.get(group.get(k));
      if (e.kind() == CombatEvent.HitKind.SPRINT_HIT) {
         for (int j = k - 1; j >= 0; j--) {
            CombatEvent prev = events.get(group.get(j));
            if (prev.attacker() == e.attacker()) {
               if (e.tick() - prev.tick() > 25) {
                  return;
               }

               for (int u = prev.tick() + 1; u < e.tick(); u++) {
                  if (trace.state(u, e.attacker()).sneaking()) {
                     obs.add(new Observation(e.tick(), Technique.SNEAK_TAP, e.attacker(), false, ""));
                     return;
                  }
               }

               return;
            }
         }
      }
   }

   private static void strafe(DuelTrace trace, List<Integer> group, List<CombatEvent> events, int p, int start, int end, List<Observation> obs) {
      if (trace.participants().get(p).player()) {
         int o = trace.opponentOf(p);
         int sideways = 0;
         int run = 0;
         int bestRun = 0;
         int lastSign = 0;

         for (int u = Math.max(1, start); u <= end; u++) {
            ParticipantFrame now = trace.state(u, p);
            ParticipantFrame before = trace.state(u - 1, p);
            ParticipantFrame them = trace.state(u - 1, o);
            if (now.hurtTime() > 0) {
               run = 0;
               lastSign = 0;
            } else {
               double lx = them.x() - before.x();
               double lz = them.z() - before.z();
               double len = Math.hypot(lx, lz);
               if (len < 0.5) {
                  run = 0;
                  lastSign = 0;
               } else {
                  double side = ((now.x() - before.x()) * lz - (now.z() - before.z()) * lx) / len;
                  int sign = side > 0.08 ? 1 : (side < -0.08 ? -1 : 0);
                  if (sign != 0) {
                     sideways++;
                     run = sign == lastSign ? run + 1 : 1;
                     bestRun = Math.max(bestRun, run);
                  } else {
                     run = 0;
                  }

                  lastSign = sign;
               }
            }
         }

         if (sideways >= 8) {
            int anchor = events.get(group.get(0)).tick();
            long hits = group.stream().filter(i -> events.get(i).attacker() == p).count();
            if (bestRun >= 15 && hits >= 2L) {
               obs.add(new Observation(anchor, Technique.CIRCLE_STRAFE, p, false, bestRun + " ticks one way"));
            } else {
               obs.add(new Observation(anchor, Technique.STRAFE, p, false, sideways + " ticks sideways"));
            }
         }
      }
   }
}
