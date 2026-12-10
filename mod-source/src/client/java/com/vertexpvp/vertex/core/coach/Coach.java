package com.vertexpvp.vertex.core.coach;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.vertexpvp.vertex.core.detect.Interaction;
import com.vertexpvp.vertex.core.trace.DuelTrace;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class Coach {
   private static final String RESOURCE = "/assets/ai-chess-ratings/vertex/ranker.json";
   private static final List<String> FALLBACK_FAMILIES = List.of(
      "whiff",
      "answered",
      "recharge",
      "beaten",
      "baited",
      "lost-start",
      "decisive",
      "strength",
      "air",
      "crit-against",
      "broken",
      "unpunished-break",
      "late-block",
      "arrows-missed",
      "no-response"
   );
   private static Coach instance;
   private final List<String> families;
   private final double[] weights;
   private final double bias;
   private final boolean trained;
   private double[] axeWeights;
   private double axeBias;

   private Coach(List<String> families, double[] weights, double bias, boolean trained) {
      this.families = families;
      this.weights = weights;
      this.bias = bias;
      this.trained = trained;
   }

   private static double[] kitWeights(JsonObject o, String kit, int size) {
      if (o.has("kits") && o.getAsJsonObject("kits").has(kit)) {
         JsonObject k = o.getAsJsonObject("kits").getAsJsonObject(kit);
         if (k.has("use_baseline") && k.get("use_baseline").getAsBoolean()) {
            return null;
         } else {
            JsonArray w = k.getAsJsonArray("weights");
            if (w.size() != size) {
               return null;
            } else {
               double[] out = new double[size];

               for (int i = 0; i < size; i++) {
                  out[i] = w.get(i).getAsDouble();
               }

               return out;
            }
         }
      } else {
         return null;
      }
   }

   public static synchronized Coach get() {
      if (instance == null) {
         instance = load();
      }

      return instance;
   }

   private static Coach load() {
      try (InputStream in = Coach.class.getResourceAsStream("/assets/ai-chess-ratings/vertex/ranker.json")) {
         if (in != null) {
            JsonObject o = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            List<String> fams = new ArrayList<>();
            o.getAsJsonArray("families").forEach(e -> fams.add(e.getAsString()));
            JsonArray w = o.getAsJsonArray("weights");
            double[] weights = new double[w.size()];

            for (int i = 0; i < weights.length; i++) {
               weights[i] = w.get(i).getAsDouble();
            }

            if (weights.length == fams.size() + 6) {
               double[] sword = kitWeights(o, "sword", weights.length);
               double swordBias = sword != null ? o.getAsJsonObject("kits").getAsJsonObject("sword").get("bias").getAsDouble() : o.get("bias").getAsDouble();
               Coach c = new Coach(fams, sword != null ? sword : weights, swordBias, true);
               c.axeWeights = kitWeights(o, "axe", weights.length);
               if (c.axeWeights != null) {
                  c.axeBias = o.getAsJsonObject("kits").getAsJsonObject("axe").get("bias").getAsDouble();
               }

               return c;
            }
         }

         return new Coach(FALLBACK_FAMILIES, null, 0.0, false);
      } catch (Exception var12) {
         return new Coach(FALLBACK_FAMILIES, null, 0.0, false);
      }
   }

   public boolean trained() {
      return this.trained;
   }

   public double score(Insight c) {
      return this.score(c, false);
   }

   public double score(Insight c, boolean axe) {
      double[] w = axe ? this.axeWeights : this.weights;
      if (w == null) {
         return c.hp() + 0.1 * (double)c.count();
      } else {
         double[] x = this.features(c);
         double s = axe ? this.axeBias : this.bias;

         for (int i = 0; i < x.length; i++) {
            s += w[i] * x[i];
         }

         return s;
      }
   }

   double[] features(Insight c) {
      String fam = c.kind().split(":")[0];
      double[] x = new double[this.families.size() + 6];
      int i = this.families.indexOf(fam);
      if (i >= 0) {
         x[i] = 1.0;
      }

      int k = this.families.size();
      x[k] = Math.log1p((double)c.count());
      x[k + 1] = c.hp();
      x[k + 2] = c.features().getOrDefault("exchange_share", 0.0);
      x[k + 3] = c.features().getOrDefault("share", 0.0);
      x[k + 4] = c.features().getOrDefault("punished", 0.0);
      x[k + 5] = c.polarity() == Insight.Polarity.FIX ? 1.0 : 0.0;
      return x;
   }

   public List<Insight> top(DuelTrace trace, List<Interaction> interactions, int n) {
      List<Insight> all = new ArrayList<>(PatternMiner.mine(trace, interactions));
      boolean axe = PatternMiner.isAxeKit(trace);
      all.sort(Comparator.<Insight>comparingDouble(cx -> this.score(cx, axe)).reversed());
      List<Insight> out = new ArrayList<>();
      Set<String> seen = new HashSet<>();

      for (Insight c : all) {
         if (seen.add(c.kind().split(":")[0])) {
            out.add(c);
         }

         if (out.size() == n) {
            break;
         }
      }

      return out;
   }
}
