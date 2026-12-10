package name.modid.client;

import java.io.IOException;
import java.nio.file.Path;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.minecraft.network.chat.Component;
import com.mojang.brigadier.arguments.StringArgumentType;
import name.modid.AiChessRatings;
import name.modid.client.combat.GameplayVisionWatcher;

public class AiChessRatingsClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		name.modid.client.combat.DevLogSync.initialize();
		GameplayVisionWatcher.initialize();
		name.modid.client.combat.VertexRecording.initialize();
        RatingPackSetup.initialize();
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if(screen instanceof net.minecraft.client.gui.screens.TitleScreen) {
                net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.afterRender(screen).register((current, graphics, mouseX, mouseY, tickDelta) -> {
                    String version=net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("ai-chess-ratings").map(c->c.getMetadata().getVersion().getFriendlyString()).orElse("unknown");
                    graphics.drawString(client.font,"Ai Chess Ratings "+version,4,4,0xFFFFFFFF,true);
                });
            }
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommandManager.literal("chessreview").executes(context -> {
                    name.modid.client.combat.VertexReviewCommand.run(context.getSource());
                    return 1;
                })));
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
				dispatcher.register(ClientCommandManager.literal("aichessfeedback")
						.then(ClientCommandManager.argument("rating", StringArgumentType.word())
								.then(ClientCommandManager.argument("reason", StringArgumentType.greedyString())
										.executes(context -> saveFeedback(
												context.getSource(),
												StringArgumentType.getString(context, "rating"),
												StringArgumentType.getString(context, "reason")))))
						.executes(context -> {
							context.getSource().sendFeedback(Component.literal(
									"Usage: /aichessfeedback <rating|none> <your short reason>"));
							return 1;
						})));
	}

	private static int saveFeedback(
			net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource source,
			String rating,
			String reason) {
		try {
			Path savedExample = GameplayVisionWatcher.saveLatestFeedback(rating, reason);
			source.sendFeedback(Component.literal("Saved local feedback example: " + savedExample.getFileName()));
			return 1;
		} catch (IllegalArgumentException exception) {
			source.sendError(Component.literal(exception.getMessage()));
		} catch (IOException exception) {
			AiChessRatings.LOGGER.error("Could not save the local feedback example.", exception);
			source.sendError(Component.literal("Could not save feedback. See latest.log for details."));
		}
		return 0;
	}
}