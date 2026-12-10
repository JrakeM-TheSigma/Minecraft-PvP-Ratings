package com.vertexpvp.vertex.core.detect;

import com.vertexpvp.vertex.core.timeline.FightTimeline;
import com.vertexpvp.vertex.core.trace.CombatEvent;
import com.vertexpvp.vertex.core.trace.DuelTrace;
import java.util.List;

final class TemporalDetectors {
   static final int BAIT_WINDOW = 30;
   static final int BAIT_RETREAT_TICKS = 6;
   static final int BAIT_TURN_TICKS = 15;
   static final int BAIT_APPROACH_TICKS = 5;
   static final int BAIT_QUIET_TICKS = 12;

   private TemporalDetectors() {
   }

   static void add(DuelTrace trace, FightTimeline timeline, List<Integer> group, List<CombatEvent> events, List<Observation> obs) {
      CombatEvent first = events.get(group.get(0));
      int a = first.attacker();
      int v = first.victim();
      if (first.kind() != CombatEvent.HitKind.ARROW && trace.participants().get(a).player()) {
         int t = first.tick();
         int from = Math.max(0, t - 30);
         int retreat = 0;
         int lastRetreat = -1;
         int approach = 0;

         for (int u = from; u < t; u++) {
            if (timeline.stateAt(a, u) == FightTimeline.State.RETREAT) {
               retreat++;
               lastRetreat = u;
            }

            if (timeline.stateAt(v, u) == FightTimeline.State.APPROACH) {
               approach++;
            }
         }

         if (retreat >= 6 && approach >= 5 && lastRetreat >= t - 15) {
            for (int u = Math.max(0, t - 12); u < t - 1; u++) {
               if (trace.state(u, a).swingStart()) {
                  return;
               }
            }

            obs.add(
               new Observation(
                  t,
                  Technique.BAIT,
                  a,
                  !trace.participants().get(a).recorder(),
                  String.format("backed off %.1f s while they came in, then hit as they arrived", (double)retreat / 20.0)
               )
            );
         }
      }
   }
}
