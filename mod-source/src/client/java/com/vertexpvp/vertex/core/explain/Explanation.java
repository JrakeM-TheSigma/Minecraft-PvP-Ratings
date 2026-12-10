package com.vertexpvp.vertex.core.explain;

import java.util.List;

public record Explanation(
   int interaction,
   int perspective,
   Explanation.Verdict verdict,
   String headline,
   String what,
   String why,
   String instead,
   String insteadWhy,
   String source,
   List<String> notes,
   boolean inferred
) {
   public static enum Verdict {
      GOOD,
      MISTAKE,
      NEUTRAL;
   }
}
