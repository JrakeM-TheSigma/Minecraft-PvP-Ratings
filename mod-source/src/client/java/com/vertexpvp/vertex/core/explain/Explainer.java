package com.vertexpvp.vertex.core.explain;

import com.vertexpvp.vertex.core.detect.Interaction;
import com.vertexpvp.vertex.core.trace.DuelTrace;
import java.util.List;

public interface Explainer {
   String id();

   List<Explanation> explain(DuelTrace var1, List<Interaction> var2);
}
