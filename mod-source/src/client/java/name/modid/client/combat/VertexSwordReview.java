package name.modid.client.combat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

/** Ranks verified Vertex replay insights with the published sword model. */
public final class VertexSwordReview {
    private static final List<String> NUMERIC_FEATURES = List.of(
            "log_count", "hp", "exchange_share", "share", "punished", "is_fix");
    private final List<String> families;
    private final double[] weights;
    private final double bias;

    private VertexSwordReview(List<String> families, double[] weights, double bias) {
        this.families = families;
        this.weights = weights;
        this.bias = bias;
    }

    public static VertexSwordReview load() throws IOException {
        var model = VertexSwordReview.class.getResourceAsStream("/assets/ai-chess-ratings/vertex/ranker.json");
        if (model == null) throw new IOException("Vertex sword model is missing");
        try (var reader = new InputStreamReader(model, StandardCharsets.UTF_8)) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            List<String> families = strings(root.getAsJsonArray("families"));
            var features = new ArrayList<String>();
            families.forEach(family -> features.add("family=" + family));
            features.addAll(NUMERIC_FEATURES);
            JsonObject sword = root.getAsJsonObject("kits").getAsJsonObject("sword");
            JsonArray rawWeights = sword.getAsJsonArray("weights");
            if (sword.get("use_baseline").getAsBoolean() || !features.equals(strings(root.getAsJsonArray("features")))
                    || new HashSet<>(families).size() != families.size() || rawWeights.size() != features.size()) {
                throw new IOException("Unsupported Vertex sword model schema");
            }
            double[] weights = new double[rawWeights.size()];
            for (int i = 0; i < weights.length; i++) weights[i] = finite(rawWeights.get(i).getAsDouble());
            return new VertexSwordReview(families, weights, finite(sword.get("bias").getAsDouble()));
        }
    }

    /** The caller selects a completed sword-only fight before importing its CoachExport. */
    public List<String> review(Reader input) {
        JsonArray fights = JsonParser.parseReader(input).getAsJsonArray();
        if (fights.size() != 1) throw new IllegalArgumentException("Export exactly one completed sword fight.");
        JsonObject fight = fights.get(0).getAsJsonObject();
        if (!fight.has("kit") || !"sword".equals(fight.get("kit").getAsString())) {
            throw new IllegalArgumentException("Expected a sword-only export from ExportVertexSword.");
        }
        var ranked = new ArrayList<Insight>();
        for (var entry : fight.getAsJsonArray("candidates")) {
            var candidate = entry.getAsJsonObject();
            if (!"FIX".equals(candidate.get("polarity").getAsString())) continue;
            String kind = candidate.get("kind").getAsString();
            String family = kind.split(":", 2)[0];
            if (!families.contains(family) || List.of("broken", "unpunished-break", "late-block", "arrows-missed").contains(family)) continue;
            String message = candidate.get("headline").getAsString().strip();
            if (!message.isBlank()) ranked.add(new Insight(family, message, score(candidate, family)));
        }
        ranked.sort(Comparator.comparingDouble(Insight::score).reversed());
        var seen = new HashSet<String>();
        return ranked.stream().filter(insight -> seen.add(insight.family()))
                .limit(3).map(Insight::message).toList();
    }

    double score(JsonObject candidate, String family) {
        int count = candidate.get("count").getAsInt();
        if (count <= 0) throw new IllegalArgumentException("Invalid Vertex event count");
        JsonObject features = candidate.getAsJsonObject("features");
        // Vertex leaves share and punished absent for families where they do not apply.
        double[] values = {Math.log1p(count), finite(candidate.get("hp").getAsDouble()),
                finite(features.get("exchange_share").getAsDouble()), optional(features, "share"),
                optional(features, "punished"), 1.0};
        double result = bias + weights[families.indexOf(family)];
        for (int i = 0; i < values.length; i++) result += weights[families.size() + i] * values[i];
        return result;
    }

    private static List<String> strings(JsonArray array) {
        var values = new ArrayList<String>();
        array.forEach(value -> values.add(value.getAsString()));
        return values;
    }

    private static double optional(JsonObject object, String key) {
        return object.has(key) ? finite(object.get(key).getAsDouble()) : 0;
    }

    private static double finite(double value) {
        if (!Double.isFinite(value)) throw new IllegalArgumentException("Non-finite Vertex model input");
        return value;
    }

    private record Insight(String family, String message, double score) {}
}
