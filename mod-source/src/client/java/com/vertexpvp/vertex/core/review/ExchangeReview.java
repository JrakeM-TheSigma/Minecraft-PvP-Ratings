package com.vertexpvp.vertex.core.review;

import com.vertexpvp.vertex.core.detect.Interaction;
import com.vertexpvp.vertex.core.trace.DuelTrace;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class ExchangeReview {
   public static final int WON_BACK_TICKS = 120;
   public static final double LOST_BY = 1.0;

   private ExchangeReview() {
   }

   public static List<ExchangeReview.Outcome> of(DuelTrace trace, List<Interaction> interactions, int participant) {
      int opponent = trace.opponentOf(participant);
      List<ExchangeReview.Outcome> out = new ArrayList<>();

      for (Interaction in : interactions) {
         int from = Math.max(0, in.startTick() - 1);
         int to = Math.min(trace.lastTick(), in.endTick());
         int later = Math.min(trace.lastTick(), in.endTick() + 120);
         double dealt = healthLost(trace, opponent, from, to);
         double taken = healthLost(trace, participant, from, to);
         double laterNet = healthLost(trace, opponent, from, later) - healthLost(trace, participant, from, later);
         out.add(new ExchangeReview.Outcome(in.index(), dealt, taken, laterNet));
      }

      return out;
   }

   public static List<ExchangeReview.Outcome> worstFirst(List<ExchangeReview.Outcome> outcomes) {
      return outcomes.stream().filter(ExchangeReview.Outcome::lost).sorted(Comparator.comparingDouble(ExchangeReview.Outcome::net)).toList();
   }

   static double healthLost(DuelTrace trace, int participant, int from, int to) {
      double lost = 0.0;
      double previous = (double)trace.state(from, participant).health();

      for (int t = from + 1; t <= to; t++) {
         double h = (double)trace.state(t, participant).health();
         if (h < previous) {
            lost += previous - h;
         }

         previous = h;
      }

      return lost;
   }

   public static record Outcome(int interaction, double dealt, double taken, double laterNet) {
      public double net() {
         return this.dealt - this.taken;
      }

      public boolean lost() {
         return this.net() <= -1.0;
      }

      public boolean wonBack() {
         return this.lost() && this.laterNet >= 0.0;
      }
   }
}
