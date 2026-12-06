package name.modid.client;

import java.nio.file.*;
import java.util.ArrayList;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.minecraft.client.Minecraft;
import name.modid.AiChessRatings;

final class RatingPackSetup {
    static void initialize() { ClientLifecycleEvents.CLIENT_STARTED.register(RatingPackSetup::install); }
    private static void install(Minecraft client) {
        Path marker = client.gameDirectory.toPath().resolve("config/ai-chess-ratings/transparent-rating-pack-installed");
        if (Files.exists(marker)) return;
        String filename = "AI-Chess-Ratings-Transparent-Icons.zip";
        Path target = client.getResourcePackDirectory().resolve(filename);
        try {
            Files.createDirectories(target.getParent());
            if (!Files.exists(target)) {
                Path temp = Files.createTempFile(target.getParent(), "rating-icons-", ".tmp");
                try (var input = RatingPackSetup.class.getResourceAsStream("/bundled/rating-icons.zip")) {
                    if (input == null) throw new java.io.IOException("Bundled pack missing");
                    Files.copy(input, temp, StandardCopyOption.REPLACE_EXISTING);
                    Files.move(temp, target);
                } finally { Files.deleteIfExists(temp); }
            }
            var repo = client.getResourcePackRepository();
            var previous = new ArrayList<>(repo.getSelectedIds());
            repo.reload();
            String id = "file/" + filename;
            if (!repo.isAvailable(id)) throw new java.io.IOException("Rating pack not discovered");
            if (!previous.contains(id)) previous.add(id);
            repo.setSelected(previous);
            client.options.updateResourcePacks(repo);
            Files.createDirectories(marker.getParent());
            Files.writeString(marker, "installed\n");
            AiChessRatings.LOGGER.info("Rating resource pack installed and selected");
        } catch (Exception e) { AiChessRatings.LOGGER.warn("Rating pack setup failed; retry next launch", e); }
    }
}
