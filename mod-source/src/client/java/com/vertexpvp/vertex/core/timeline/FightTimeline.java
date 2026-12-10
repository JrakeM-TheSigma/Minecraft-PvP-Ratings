package com.vertexpvp.vertex.core.timeline;

import com.vertexpvp.vertex.core.trace.DuelTrace;
import com.vertexpvp.vertex.core.trace.ParticipantFrame;
import java.util.ArrayList;
import java.util.List;

public final class FightTimeline {
   static final double APPROACH_SPEED = 0.1;
   static final double RETREAT_SPEED = 0.08;
   static final double STRAFE_SPEED = 0.08;
   static final double STANDOFF_MIN = 2.5;
   static final double STANDOFF_MAX = 6.0;
   static final int MIN_PHASE_TICKS = 3;
   private final FightTimeline.State[][] states;
   private final List<List<FightTimeline.Phase>> phases = new ArrayList<>();

   private FightTimeline(DuelTrace trace) {
      int n = trace.participants().size();
      int ticks = trace.lastTick() + 1;
      this.states = new FightTimeline.State[n][ticks];

      for (int p = 0; p < n; p++) {
         for (int t = 0; t < ticks; t++) {
            this.states[p][t] = classify(trace, p, t);
         }

         this.phases.add(this.merge(p, this.states[p]));
      }
   }

   public static FightTimeline of(DuelTrace trace) {
      return new FightTimeline(trace);
   }

   public FightTimeline.State stateAt(int participant, int tick) {
      return this.states[participant][Math.max(0, Math.min(tick, this.states[participant].length - 1))];
   }

   public FightTimeline.Phase phaseAt(int participant, int tick) {
      for (FightTimeline.Phase ph : this.phases.get(participant)) {
         if (ph.from() <= tick && tick <= ph.to()) {
            return ph;
         }
      }

      List<FightTimeline.Phase> all = this.phases.get(participant);
      return all.get(all.size() - 1);
   }

   public List<FightTimeline.Phase> phases(int participant) {
      return List.copyOf(this.phases.get(participant));
   }

   public List<FightTimeline.Phase> between(int participant, int from, int to) {
      List<FightTimeline.Phase> out = new ArrayList<>();

      for (FightTimeline.Phase ph : this.phases.get(participant)) {
         if (ph.to() >= from && ph.from() < to) {
            out.add(new FightTimeline.Phase(participant, ph.state(), Math.max(from, ph.from()), Math.min(to - 1, ph.to())));
         }
      }

      return out;
   }

   public String leadUp(int participant, int tick, int window) {
      List<String> parts = new ArrayList<>();

      for (FightTimeline.Phase ph : this.between(participant, Math.max(0, tick - window), tick)) {
         if (ph.ticks() >= 3) {
            parts.add(String.format("%s %.1f s", ph.state().label(), ph.seconds()));
         }
      }

      return parts.isEmpty() ? "nothing clear" : String.join("  ", parts.subList(Math.max(0, parts.size() - 3), parts.size()));
   }

   public FightTimeline.State dominant(int participant, int from, int to) {
      int[] count = new int[FightTimeline.State.values().length];

      for (int t = Math.max(0, from); t < Math.min(to, this.states[participant].length); t++) {
         count[this.stateAt(participant, t).ordinal()]++;
      }

      FightTimeline.State best = FightTimeline.State.STANDOFF;
      int bestCount = -1;

      for (FightTimeline.State s : FightTimeline.State.values()) {
         if (count[s.ordinal()] >= bestCount) {
            best = count[s.ordinal()] > bestCount ? s : best;
            bestCount = Math.max(bestCount, count[s.ordinal()]);
         }
      }

      return best;
   }

   static FightTimeline.State classify(DuelTrace trace, int p, int t) {
      ParticipantFrame now = trace.state(t, p);
      if (now.hurtTime() > 0) {
         return FightTimeline.State.KNOCKED_BACK;
      } else if (now.blocking() != null ? !now.blocking() : !now.usingItem() || !holdsShield(now)) {
         if (!now.onGround()) {
            return FightTimeline.State.AIRBORNE;
         } else if (t == 0) {
            return distance(trace, p, t) <= 2.5 ? FightTimeline.State.CLOSE : FightTimeline.State.STANDOFF;
         } else {
            int o = trace.opponentOf(p);
            ParticipantFrame before = trace.state(t - 1, p);
            ParticipantFrame them = trace.state(t - 1, o);
            double lx = them.x() - before.x();
            double lz = them.z() - before.z();
            double len = Math.hypot(lx, lz);
            if (len > 1.0E-6) {
               double mx = now.x() - before.x();
               double mz = now.z() - before.z();
               double toward = (mx * lx + mz * lz) / len;
               double side = (mx * lz - mz * lx) / len;
               if (toward > 0.1 && toward >= Math.abs(side)) {
                  return FightTimeline.State.APPROACH;
               }

               if (-toward > 0.08 && -toward >= Math.abs(side)) {
                  return FightTimeline.State.RETREAT;
               }

               if (Math.abs(side) > 0.08) {
                  return side > 0.0 ? FightTimeline.State.STRAFE_LEFT : FightTimeline.State.STRAFE_RIGHT;
               }
            }

            double d = distance(trace, p, t);
            return d > 2.5 && d <= 6.0 ? FightTimeline.State.STANDOFF : FightTimeline.State.CLOSE;
         }
      } else {
         return FightTimeline.State.BLOCKING;
      }
   }

   private static boolean holdsShield(ParticipantFrame f) {
      return "minecraft:shield".equals(f.offHand()) || "minecraft:shield".equals(f.mainHand());
   }

   private static double distance(DuelTrace trace, int p, int t) {
      ParticipantFrame a = trace.state(t, p);
      ParticipantFrame b = trace.state(t, trace.opponentOf(p));
      return Math.hypot(b.x() - a.x(), b.z() - a.z());
   }

   private List<FightTimeline.Phase> merge(int p, FightTimeline.State[] s) {
      List<FightTimeline.Phase> out = new ArrayList<>();
      int from = 0;

      for (int t = 1; t <= s.length; t++) {
         if (t == s.length || s[t] != s[from]) {
            FightTimeline.Phase ph = new FightTimeline.Phase(p, s[from], from, t - 1);
            if (out.isEmpty() || ph.ticks() >= 3 && out.get(out.size() - 1).state() != ph.state()) {
               out.add(ph);
            } else {
               FightTimeline.Phase prev = out.remove(out.size() - 1);
               out.add(new FightTimeline.Phase(p, prev.state(), prev.from(), ph.to()));
            }

            from = t;
         }
      }

      if (out.size() > 1 && out.get(0).ticks() < 3) {
         FightTimeline.Phase first = out.remove(0);
         FightTimeline.Phase next = out.remove(0);
         out.add(0, new FightTimeline.Phase(p, next.state(), first.from(), next.to()));
      }

      return out;
   }

   public static record Phase(int participant, FightTimeline.State state, int from, int to) {
      public int ticks() {
         return this.to - this.from + 1;
      }

      public double seconds() {
         return (double)this.ticks() / 20.0;
      }
   }

   public static enum State {
      APPROACH("approach"),
      RETREAT("back off"),
      STRAFE_LEFT("strafe left"),
      STRAFE_RIGHT("strafe right"),
      AIRBORNE("jump"),
      KNOCKED_BACK("knocked back"),
      BLOCKING("block"),
      STANDOFF("stand off"),
      CLOSE("close in");

      private final String label;

      private State(String label) {
         this.label = label;
      }

      public String label() {
         return this.label;
      }
   }
}

