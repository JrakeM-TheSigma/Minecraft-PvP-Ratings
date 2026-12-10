package name.modid.client.combat;

import java.nio.file.Files;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class VertexReviewCommand {
    private VertexReviewCommand() {}

    public static void run(FabricClientCommandSource source) {
        var client = Minecraft.getInstance();
        var level = client.level;
        var input = FabricLoader.getInstance().getConfigDir()
                .resolve("ai-chess-ratings/vertex-sword-insights.json");
        CompletableFuture.runAsync(() -> {
            try {
                if (!Files.isRegularFile(input)) throw new IllegalArgumentException("Missing config/ai-chess-ratings/vertex-sword-insights.json");
                if (Files.size(input) > 2_000_000) throw new IllegalArgumentException("Vertex export is too large.");
                try (var reader = Files.newBufferedReader(input)) {
                    var fixes = VertexSwordReview.load().review(reader);
                    client.execute(() -> {
                        if (client.level != level) return;
                        if (fixes.isEmpty()) source.sendFeedback(Component.literal("No supported sword fixes in this replay."));
                        else fixes.forEach(fix -> source.sendFeedback(Component.literal("Vertex: " + fix)));
                    });
                }
            } catch (Exception error) {
                client.execute(() -> {
                    if (client.level == level) source.sendError(Component.literal("Vertex review unavailable. " + error.getMessage()));
                });
            }
        });
    }
}
