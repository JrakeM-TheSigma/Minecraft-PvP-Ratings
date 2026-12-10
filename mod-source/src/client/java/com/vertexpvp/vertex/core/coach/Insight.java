package com.vertexpvp.vertex.core.coach;

import java.util.List;
import java.util.Map;

public record Insight(
   String kind,
   Insight.Polarity polarity,
   String headline,
   String tryInstead,
   int count,
   double hp,
   List<Integer> exchanges,
   List<Integer> ticks,
   Map<String, Double> features
) {
   public static enum Polarity {
      FIX,
      STRENGTH,
      TURNING_POINT;
   }
}
