import com.google.gson.Gson;
import com.vertexpvp.vertex.core.ReplayCodec;
import com.vertexpvp.vertex.core.coach.PatternMiner;
import com.vertexpvp.vertex.core.detect.InteractionDetector;
import com.vertexpvp.vertex.core.trace.ParticipantFrame;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Run with Java 25 and the original Vertex and Gson JARs on the classpath. */
class ExportVertexSword {
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Expected input replay and output JSON paths");
        var trace = ReplayCodec.decode(Files.readAllBytes(Path.of(args[0]))).trace();
        if (trace.participants().size() != 2 || trace.frames().isEmpty()) {
            throw new IllegalArgumentException("Expected a two-player sword replay");
        }
        boolean[] usedSword = new boolean[2];
        for (var tick : trace.frames()) {
            for (int player = 0; player < 2; player++) {
                ParticipantFrame frame = tick.of(player);
                String main = frame.mainHand();
                if (!empty(frame.offHand()) || (!empty(main) && !main.endsWith("_sword"))) {
                    throw new IllegalArgumentException("Replay contains a mixed or unsupported kit");
                }
                if (!empty(main)) usedSword[player] = true;
            }
        }
        if (!usedSword[0] || !usedSword[1]) throw new IllegalArgumentException("Both players must use swords");
        var interactions = new InteractionDetector().detect(trace);
        var candidates = PatternMiner.mine(trace, interactions);
        Path output = Path.of(args[1]).toAbsolutePath();
        Files.createDirectories(output.getParent());
        Files.writeString(output, new Gson().toJson(List.of(Map.of("kit", "sword", "candidates", candidates))));
    }

    private static boolean empty(String item) {
        return item != null && (item.isEmpty() || item.equals("minecraft:air"));
    }
}
