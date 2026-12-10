package com.vertexpvp.vertex.core.detect;

import java.util.List;

public record Interaction(int index, int startTick, int endTick, int anchorTick, int[] hitsBy, List<Integer> eventIndices, List<Observation> observations) {
   public boolean has(Technique technique, int actor) {
      for (Observation o : this.observations) {
         if (o.technique() == technique && o.actor() == actor) {
            return true;
         }
      }

      return false;
   }

   public long count(Technique technique, int actor) {
      return this.observations.stream().filter(o -> o.technique() == technique && o.actor() == actor).count();
   }

   public Observation first(Technique technique, int actor) {
      for (Observation o : this.observations) {
         if (o.technique() == technique && o.actor() == actor) {
            return o;
         }
      }

      return null;
   }

   public boolean contains(double tick) {
      return tick >= (double)this.startTick && tick <= (double)this.endTick;
   }
}
