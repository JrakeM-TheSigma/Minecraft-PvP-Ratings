package com.vertexpvp.vertex.core.detect;

import com.vertexpvp.vertex.core.timeline.FightTimeline;
import com.vertexpvp.vertex.core.trace.CombatEvent;
import com.vertexpvp.vertex.core.trace.ControlInput;
import com.vertexpvp.vertex.core.trace.DuelTrace;
import com.vertexpvp.vertex.core.trace.ParticipantFrame;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class InteractionDetector {
   public static final int EXCHANGE_GAP_TICKS = 20;
   static final int CONTEXT_BEFORE = 10;
   static final int CONTEXT_AFTER = 10;
   static final int RESPONSE_WINDOW = 6;
   static final int HIT_BACK_WINDOW = 12;
   static final int WHIFF_PUNISH_WINDOW = 15;
   static final int JUMP_IN_LOOKBACK = 15;
   static final double THREE_BLOCK_MIN = 2.6;
   static final double CLOSE_RANGE_MAX = 1.6;
   static final double WHIFF_MAX_DISTANCE = 5.0;
   static final double RISING_MIN_VY = 0.05;
   static final double JUMP_START_MIN_VY = 0.2;
   static final float FULL_CHARGE = 0.9F;
   static final double REACH = 3.0;
   static final int RECENT_SWING_WINDOW = 12;
   static final double WHIFF_REACH = 3.3;
   static final int BAIT_LOOKBACK = 6;

   public List<Interaction> detect(DuelTrace trace) {
      List<CombatEvent> events = trace.events();
      List<Integer> hits = new ArrayList<>();
      List<Integer> activity = new ArrayList<>();

      for (int i = 0; i < events.size(); i++) {
         CombatEvent e = events.get(i);
         if (e.attacker() >= 0 && e.victim() >= 0) {
            if (e.type() == CombatEvent.Type.HIT) {
               hits.add(i);
               activity.add(i);
            } else if (AxeDetectors.isShieldEvent(e)) {
               activity.add(i);
            }
         }
      }

      hits.sort(Comparator.comparingInt(ix -> events.get(ix).tick()));
      activity.sort(Comparator.comparingInt(ix -> events.get(ix).tick()));
      if (!hits.isEmpty() && !trace.frames().isEmpty()) {
         List<List<Integer>> groups = new ArrayList<>();
         List<Integer> groupStarts = new ArrayList<>();
         List<Integer> current = new ArrayList<>();
         int currentStart = Integer.MAX_VALUE;
         int lastTick = Integer.MIN_VALUE;

         for (int idx : activity) {
            int tick = events.get(idx).tick();
            if (lastTick != Integer.MIN_VALUE && tick - lastTick > 20) {
               if (!current.isEmpty()) {
                  groups.add(current);
                  groupStarts.add(currentStart);
               }

               current = new ArrayList<>();
               currentStart = Integer.MAX_VALUE;
            }

            currentStart = Math.min(currentStart, tick);
            if (events.get(idx).type() == CombatEvent.Type.HIT) {
               current.add(idx);
            }

            lastTick = tick;
         }

         if (!current.isEmpty()) {
            groups.add(current);
            groupStarts.add(currentStart);
         }

         List<Observation> whiffs = findWhiffs(trace);
         FightTimeline timeline = FightTimeline.of(trace);
         List<Interaction> result = new ArrayList<>();
         int firstHitEvent = hits.get(0);

         for (int g = 0; g < groups.size(); g++) {
            List<Integer> group = groups.get(g);
            CombatEvent first = events.get(group.get(0));
            CombatEvent last = events.get(group.get(group.size() - 1));
            int start = Math.max(0, Math.min(first.tick(), groupStarts.get(g)) - 10);
            int end = Math.min(trace.lastTick(), last.tick() + 10);
            List<Observation> obs = new ArrayList<>();
            int[] hitsBy = new int[trace.participants().size()];
            CombatEvent[] previousBy = new CombatEvent[trace.participants().size()];

            for (int idx : group) {
               CombatEvent e = events.get(idx);
               hitsBy[e.attacker()]++;
               if (idx == firstHitEvent) {
                  obs.add(new Observation(e.tick(), Technique.FIRST_HIT, e.attacker(), false, ""));
               }

               obs.addAll(this.hitObservations(trace, e, previousBy[e.attacker()], events, idx == group.get(0)));
               previousBy[e.attacker()] = e;
            }

            addCombos(group, events, obs);
            MoveDetectors.add(trace, group, events, start, end, obs);
            TemporalDetectors.add(trace, timeline, group, events, obs);
            AxeDetectors.add(trace, group, events, start, end, obs);
            if (hitsBy.length == 2 && hitsBy[0] > 0 && hitsBy[1] > 0) {
               obs.add(new Observation(first.tick(), Technique.TRADE, -1, false, hitsBy[0] + " vs " + hitsBy[1] + " hits"));
            }

            addWhiffs(trace, whiffs, group, events, start, end, obs);
            obs.sort(Comparator.comparingInt(Observation::tick));
            result.add(new Interaction(g, start, end, first.tick(), hitsBy, List.copyOf(group), List.copyOf(obs)));
         }

         return result;
      } else {
         return List.of();
      }
   }

   private List<Observation> hitObservations(DuelTrace trace, CombatEvent e, CombatEvent previousSameAttacker, List<CombatEvent> events, boolean opening) {
      List<Observation> obs = new ArrayList<>();
      int a = e.attacker();
      int v = e.victim();
      int t = e.tick();
      ParticipantFrame attackerBefore = trace.state(t - 1, a);
      ParticipantFrame victimBefore = trace.state(t - 1, v);
      boolean attackerIsPlayer = trace.participants().get(a).player();
      if (e.kind() == CombatEvent.HitKind.ARROW) {
         return obs;
      } else {
         switch (e.kind()) {
            case CRIT:
               obs.add(new Observation(t, Technique.CRIT_LANDED, a, false, ""));
               break;
            case SPRINT_HIT:
               Technique tech = attackerBefore.descending() ? Technique.FALLING_SPRINT_HIT : Technique.SPRINT_HIT_LANDED;
               obs.add(new Observation(t, tech, a, false, ""));
               if (previousSameAttacker != null) {
                  obs.add(new Observation(t, Technique.SPRINT_RESET, a, false, ""));
               }
               break;
            case WEAK:
               obs.add(new Observation(t, Technique.WEAK_HIT, a, false, ""));
               break;
            case STRONG:
               if (attackerIsPlayer && previousSameAttacker != null) {
                  obs.add(
                     new Observation(
                        t, Technique.NO_SPRINT_RESET, a, false, "follow-up " + Math.max(1, t - previousSameAttacker.tick()) + " ticks after your last hit"
                     )
                  );
               }
         }

         if (e.predictedKind() != null && e.serverConfirmed() && e.predictedKind() != e.kind() && (isSpecial(e.predictedKind()) || isSpecial(e.kind()))) {
            obs.add(new Observation(t, Technique.SERVER_DISAGREED, a, false, "expected " + label(e.predictedKind()) + ", server counted " + label(e.kind())));
         }

         if (attackerIsPlayer && e.kind() != CombatEvent.HitKind.MOB) {
            if (e.range() >= 2.6) {
               obs.add(new Observation(t, Technique.THREE_BLOCK_HIT, a, false, String.format("range %.1f blocks", e.range())));
            } else if (e.range() <= 1.6) {
               obs.add(new Observation(t, Technique.CLOSE_RANGE_HIT, a, false, String.format("range %.1f blocks", e.range())));
            }
         }

         if (isSTap(trace, a, t)) {
            obs.add(new Observation(t, Technique.S_TAP, a, false, ""));
         }

         boolean victimInputsKnown = victimBefore.input() != null;
         if (victimBefore.ascending() && victimBefore.vy() > 0.05) {
            obs.add(new Observation(t, Technique.HIT_WHILE_RISING, v, !victimInputsKnown, ""));
         }

         if (isFailedJumpIn(trace, v, t, events)) {
            obs.add(new Observation(t, Technique.FAILED_JUMP_IN, v, !victimInputsKnown, ""));
         }

         if (victimBefore.sneaking()) {
            obs.add(new Observation(t, Technique.CROUCHING_WHEN_HIT, v, false, ""));
         }

         if (opening && victimBefore.attackStrength() >= 0.0F) {
            double gap = e.range() > 0.0 ? e.range() : victimBefore.distanceTo(attackerBefore);
            if (victimBefore.attackStrength() >= 0.9F && gap > 0.1 && gap <= 3.0) {
               obs.add(new Observation(t, Technique.BEATEN_TO_THE_HIT, v, false, String.format("charged and %.1f blocks away when their hit landed", gap)));
            } else if (victimBefore.attackStrength() < 0.9F && swungWithin(trace, v, t - 12, t - 1)) {
               obs.add(new Observation(t, Technique.NOT_RECHARGED, v, false, String.format("%.0f%%", victimBefore.attackStrength() * 100.0F)));
            }
         }

         if (e.kind() == CombatEvent.HitKind.STRONG && attackerBefore.onGround() && !attackerBefore.sprinting() && landsHitBetween(events, v, a, t + 1, t + 12)
            )
          {
            obs.add(new Observation(t, Technique.SWEEP_COUNTERED, a, false, "hit back within 12 ticks"));
         }

         if (victimInputsKnown) {
            boolean jumpReset = isJumpReset(trace, v, t);
            boolean backedOff = heldBack(trace, v, t + 1, t + 6, 2);
            boolean hitBack = landsHitBetween(events, v, a, t + 1, t + 12);
            if (jumpReset) {
               obs.add(new Observation(t, Technique.JUMP_RESET, v, false, ""));
            }

            if (backedOff) {
               obs.add(new Observation(t, Technique.BACKED_OFF_AFTER_HIT, v, false, ""));
            }

            if (e.kind() == CombatEvent.HitKind.SPRINT_HIT && !jumpReset && !backedOff && !hitBack) {
               obs.add(new Observation(t, Technique.NO_RESPONSE, v, false, ""));
            }
         }

         return obs;
      }
   }

   private static boolean isSpecial(CombatEvent.HitKind kind) {
      return kind == CombatEvent.HitKind.CRIT || kind == CombatEvent.HitKind.SPRINT_HIT;
   }

   static String label(CombatEvent.HitKind kind) {
      return switch (kind) {
         case CRIT -> "a crit";
         case SPRINT_HIT -> "a sprint hit";
         case WEAK -> "a weak hit";
         case STRONG -> "a normal hit";
         case MOB -> "a mob hit";
         case ARROW -> "an arrow";
         case UNKNOWN -> "an unclassified hit";
      };
   }

   private static boolean isSTap(DuelTrace trace, int p, int t) {
      ControlInput atHit = trace.state(t - 1, p).input();
      if (atHit != null && !atHit.back()) {
         int held = 0;

         for (int u = t - 8; u <= t - 1; u++) {
            ControlInput in = trace.state(u, p).input();
            if (in != null && in.back()) {
               held++;
            }
         }

         return held >= 1 && held <= 4;
      } else {
         return false;
      }
   }

   private static boolean isJumpReset(DuelTrace trace, int v, int t) {
      if (!trace.state(t - 1, v).onGround() && !trace.state(t - 2, v).onGround()) {
         return false;
      } else {
         for (int u = t - 1; u <= t + 2; u++) {
            ControlInput in = trace.state(u, v).input();
            if (in != null && in.jump()) {
               return true;
            }
         }

         return false;
      }
   }

   private static boolean swungWithin(DuelTrace trace, int p, int from, int to) {
      for (int u = Math.max(0, from); u <= Math.min(to, trace.lastTick()); u++) {
         if (trace.state(u, p).swingStart()) {
            return true;
         }
      }

      return false;
   }

   private static boolean heldBack(DuelTrace trace, int p, int from, int to, int minTicks) {
      int held = 0;

      for (int u = from; u <= Math.min(to, trace.lastTick()); u++) {
         ControlInput in = trace.state(u, p).input();
         if (in != null && in.back()) {
            held++;
         }
      }

      return held >= minTicks;
   }

   private static boolean landsHitBetween(List<CombatEvent> events, int attacker, int victim, int from, int to) {
      for (CombatEvent e : events) {
         if (e.type() == CombatEvent.Type.HIT && e.attacker() == attacker && e.victim() == victim && e.tick() >= from && e.tick() <= to) {
            return true;
         }
      }

      return false;
   }

   private static boolean isFailedJumpIn(DuelTrace trace, int v, int t, List<CombatEvent> events) {
      if (trace.state(t - 1, v).onGround()) {
         return false;
      } else if (landsHitBetween(events, v, trace.opponentOf(v), t - 40, t - 1)) {
         return false;
      } else {
         for (int j = t - 1; j >= Math.max(1, t - 15); j--) {
            ParticipantFrame before = trace.state(j - 1, v);
            ParticipantFrame at = trace.state(j, v);
            if (before.onGround() && !at.onGround() && at.vy() > 0.2) {
               return !landsHitBetween(events, v, trace.opponentOf(v), j, t - 1);
            }

            if (at.onGround()) {
               return false;
            }
         }

         return false;
      }
   }

   private static void addCombos(List<Integer> group, List<CombatEvent> events, List<Observation> obs) {
      int streakAttacker = -1;
      int streak = 0;
      int streakStart = 0;

      for (int idx : group) {
         CombatEvent e = events.get(idx);
         if (e.attacker() == streakAttacker) {
            streak++;
         } else {
            if (streak >= 3) {
               obs.add(new Observation(streakStart, Technique.COMBO, streakAttacker, false, streak + " hits in a row"));
            }

            streakAttacker = e.attacker();
            streak = 1;
            streakStart = e.tick();
         }
      }

      if (streak >= 3) {
         obs.add(new Observation(streakStart, Technique.COMBO, streakAttacker, false, streak + " hits in a row"));
      }
   }

   private static List<Observation> findWhiffs(DuelTrace trace) {
      List<Observation> whiffs = new ArrayList<>();

      for (int p = 0; p < trace.participants().size(); p++) {
         if (trace.participants().get(p).player()) {
            int opp = trace.opponentOf(p);

            for (int t = 0; t <= trace.lastTick(); t++) {
               ParticipantFrame f = trace.state(t, p);
               if (f.swingStart() && !(f.distanceTo(trace.state(t, opp)) > 5.0)) {
                  boolean matched = false;

                  for (CombatEvent e : trace.events()) {
                     if (e.attacker() == p && e.type() != CombatEvent.Type.DEATH && Math.abs(e.tick() - t) <= 2) {
                        matched = true;
                        break;
                     }
                  }

                  if (!matched) {
                     boolean estimated = !trace.participants().get(p).recorder();
                     whiffs.add(new Observation(t, Technique.WHIFF, p, estimated, whiffCause(trace, p, opp, t)));
                  }
               }
            }
         }
      }

      return whiffs;
   }

   public static String whiffCause(DuelTrace trace, int p, int opp, int t) {
      ParticipantFrame me = trace.state(t, p);
      ParticipantFrame them = trace.state(t, opp);
      double d = Math.hypot(them.x() - me.x(), them.z() - me.z());
      int t0 = Math.max(0, t - 6);
      ParticipantFrame meBefore = trace.state(t0, p);
      ParticipantFrame themBefore = trace.state(t0, opp);
      double before = Math.hypot(themBefore.x() - meBefore.x(), themBefore.z() - meBefore.z());
      if (d > 3.3) {
         double dx = meBefore.x() - themBefore.x();
         double dz = meBefore.z() - themBefore.z();
         double len = Math.max(1.0E-6, Math.hypot(dx, dz));
         double away = -((them.x() - themBefore.x()) * dx + (them.z() - themBefore.z()) * dz) / len;
         return before <= 3.3 && away > 0.3
            ? String.format("baited: they backed out of reach just before (%.1f -> %.1f blocks)", before, d)
            : String.format("out of reach: swung from %.1f blocks", d);
      } else {
         double off = Math.min(aimError(me, them), aimError(trace.state(Math.max(0, t - 1), p), trace.state(Math.max(0, t - 1), opp)));
         return off > 0.0
            ? String.format("aim off: crosshair %.0f� off their body at %.1f blocks", off, d)
            : String.format("unclear: in reach (%.1f blocks) and on target, but the server didn't count it", d);
      }
   }

   static double aimError(ParticipantFrame me, ParticipantFrame them) {
      double dx = them.x() - me.x();
      double dz = them.z() - me.z();
      double d = Math.max(0.3, Math.hypot(dx, dz));
      double toward = Math.toDegrees(Math.atan2(-dx, dz));
      double yawOff = Math.abs((((double)me.yaw() - toward) % 360.0 + 540.0) % 360.0 - 180.0);
      double yawSlack = Math.toDegrees(Math.atan2(0.4, d));
      double eye = me.y() + 1.62;
      double pitchHead = Math.toDegrees(Math.atan2(eye - (them.y() + 1.8), d));
      double pitchFeet = Math.toDegrees(Math.atan2(eye - them.y(), d));
      double pitchOff = (double)me.pitch() < pitchHead
         ? pitchHead - (double)me.pitch()
         : ((double)me.pitch() > pitchFeet ? (double)me.pitch() - pitchFeet : 0.0);
      return Math.hypot(Math.max(0.0, yawOff - yawSlack), pitchOff);
   }

   private static void addWhiffs(
      DuelTrace trace, List<Observation> whiffs, List<Integer> group, List<CombatEvent> events, int start, int end, List<Observation> obs
   ) {
      for (Observation w : whiffs) {
         int punishIdx = -1;

         for (int i = 0; i < events.size(); i++) {
            CombatEvent e = events.get(i);
            if (e.type() == CombatEvent.Type.HIT && e.attacker() == trace.opponentOf(w.actor()) && e.tick() > w.tick() && e.tick() <= w.tick() + 15) {
               punishIdx = i;
               break;
            }
         }

         if (punishIdx >= 0) {
            if (group.contains(punishIdx)) {
               CombatEvent punish = events.get(punishIdx);
               obs.add(w);
               obs.add(new Observation(punish.tick(), Technique.WHIFF_PUNISHED, w.actor(), false, punish.tick() - w.tick() + " ticks after the miss"));
            }
         } else if (w.tick() >= start && w.tick() <= end) {
            obs.add(w);
         }
      }
   }
}
