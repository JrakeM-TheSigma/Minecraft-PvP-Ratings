package name.modid.client.combat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.imageio.ImageIO;

import name.modid.AiChessRatings;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;

public final class GameplayVisionWatcher {
	private static final long FRAME_INTERVAL_NANOS = 200_000_000L;
	private static final int FRAME_SEQUENCE_SIZE = 10;
	private static final int FRAME_WIDTH = 384;
	private static final int MAX_VISIBLE_CARDS = 3;
	private static final long CARD_LIFETIME_MS = 60_000L;
	private static final int PANEL_WIDTH = 228;
	private static final ArrayDeque<byte[]> RECENT_FRAMES = new ArrayDeque<>();
	private static final ArrayDeque<ReviewCard> CARDS = new ArrayDeque<>();
	private static final AtomicBoolean SCREENSHOT_PENDING = new AtomicBoolean();
	private static final AtomicBoolean IMAGE_ENCODING = new AtomicBoolean();
	private static final ExecutorService IMAGE_ENCODER = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "ai-chess-ratings-frame-encoder");
		thread.setDaemon(true);
		return thread;
	});
	private static long lastFrameCaptureNanos;
	private static volatile List<byte[]> lastFeedbackFrames = List.of();
	private static String lastRating;
	private static String lastRatingExplanation;
	private static String lastOutcome;
	private static long lastOutcomeShownAt;

	private GameplayVisionWatcher() {
	}

	public static void initialize() {
		HybridReview.initialize();
		CombatTelemetry.initialize();
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> { if(client.level!=null && client.player!=null) HybridReview.tick(client.level, observation -> onObservation(observation, List.of())); });
		HudElementRegistry.addLast(AiChessRatings.id("gameplay_vision"), GameplayVisionWatcher::render);
	}

	private static void render(GuiGraphics graphics, DeltaTracker tickCounter) {
		Minecraft client = Minecraft.getInstance();
		if (client.player == null || client.level == null) {
			clearSession();
			return;
		}


		long now = Util.getMillis();
		CARDS.removeIf(card -> now - card.createdAt >= CARD_LIFETIME_MS);

		if (client.options.hideGui || client.screen != null) {
			return;
		}

		int x = 10;
		int y = 10;
		String status = ManagedAi.status();
		if (status != null) {
			List<FormattedCharSequence> statusLines = client.font.split(
					Component.literal(status), PANEL_WIDTH - 18);
			int panelHeight = 24 + statusLines.size() * 10;
			drawPanel(graphics, x, y, panelHeight, 0xFF55B7E8);
			graphics.drawString(client.font, "Local PvP AI", x + 10, y + 6, 0xFF55B7E8, true);
			int lineY = y + 18;
			for (FormattedCharSequence line : statusLines) {
				graphics.drawString(client.font, line, x + 10, lineY, 0xFFE6EAF0);
				lineY += 10;
			}
			y += panelHeight + 6;
		}

		for (ReviewCard card : CARDS) {
			String shortText=card.description;
            while(client.font.width(shortText)>PANEL_WIDTH-18 && shortText.length()>1) shortText=shortText.substring(0,shortText.length()-1);
            List<FormattedCharSequence> lines = client.font.split(Component.literal(shortText), PANEL_WIDTH - 18);
			int panelHeight = 28 + lines.size() * 10;
			drawPanel(graphics, x, y, panelHeight, card.color);
			String iconPath = "textures/gui/ratings/" + card.title.toLowerCase(Locale.ROOT) + ".png";
            var texture = AiChessRatings.id(iconPath);
            if (client.getResourceManager().getResource(texture).isPresent()) {
                graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x + 10, y + 4, 0f, 0f, 16, 16, 32, 32, 32, 32);
            } else {
                graphics.drawString(client.font, card.icon, x + 10, y + 8, card.color, true);
            }
            graphics.drawString(client.font, card.title, x + 30, y + 8, card.color, true);
			String age = Math.max(0L, (now - card.createdAt) / 1000L) + "s";
			graphics.drawString(client.font, age, x + PANEL_WIDTH - 10 - client.font.width(age), y + 6, 0xFFADB5C2, true);
			int lineY = y + 23;
			for (FormattedCharSequence line : lines) {
				graphics.drawString(client.font, line, x + 10, lineY, 0xFFE6EAF0);
				lineY += 10;
			}
			y += panelHeight + 6;
		}
	}

	private static void drawPanel(GuiGraphics graphics, int x, int y, int height, int accent) {
		graphics.fill(x, y, x + PANEL_WIDTH, y + height, 0xD0000000 | (((accent >> 16 & 255) * 30 / 100) << 16) | (((accent >> 8 & 255) * 30 / 100) << 8) | ((accent & 255) * 30 / 100));
		graphics.fill(x, y, x + 3, y + height, accent);
	}

	private static void captureIfDue(Minecraft client) {
		long now = System.nanoTime();
		if (!LocalVisionRuntime.canCaptureFrame()
				|| now - lastFrameCaptureNanos < FRAME_INTERVAL_NANOS
				|| !SCREENSHOT_PENDING.compareAndSet(false, true)) {
			return;
		}
		lastFrameCaptureNanos = now;
		try {
			Screenshot.takeScreenshot(client.getMainRenderTarget(), image -> encodeScreenshot(image));
		} catch (RuntimeException exception) {
			SCREENSHOT_PENDING.set(false);
			AiChessRatings.LOGGER.warn("Could not capture a Minecraft frame for local review.", exception);
		}
	}

	private static void encodeScreenshot(com.mojang.blaze3d.platform.NativeImage image) {
		if (!IMAGE_ENCODING.compareAndSet(false, true)) {
			image.close();
			SCREENSHOT_PENDING.set(false);
			return;
		}
		try {
			IMAGE_ENCODER.execute(() -> {
				try {
					recordFrame(encodeJpeg(image));
				} catch (IOException | RuntimeException exception) {
					AiChessRatings.LOGGER.warn("Could not prepare a captured frame for local review.", exception);
				} finally {
					image.close();
					IMAGE_ENCODING.set(false);
					SCREENSHOT_PENDING.set(false);
				}
			});
		} catch (RejectedExecutionException exception) {
			image.close();
			IMAGE_ENCODING.set(false);
			SCREENSHOT_PENDING.set(false);
			AiChessRatings.LOGGER.warn("Could not queue a captured frame for local review.", exception);
		}
	}

	private static byte[] encodeJpeg(com.mojang.blaze3d.platform.NativeImage source) throws IOException {
		int width = FRAME_WIDTH;
		int height = Math.max(1, Math.round((float) source.getHeight() * width / source.getWidth()));
		BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		for (int y = 0; y < height; y++) {
			int sourceY = y * source.getHeight() / height;
			for (int x = 0; x < width; x++) {
				int sourceX = x * source.getWidth() / width;
				scaled.setRGB(x, y, source.getPixel(sourceX, sourceY));
			}
		}
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		if (!ImageIO.write(scaled, "jpg", output)) {
			throw new IOException("No JPEG encoder is available.");
		}
		return output.toByteArray();
	}

	private static void recordFrame(byte[] frame) {
		List<byte[]> sequence = null;
		synchronized (RECENT_FRAMES) {
			RECENT_FRAMES.addLast(frame);
			while (RECENT_FRAMES.size() > FRAME_SEQUENCE_SIZE) {
				RECENT_FRAMES.removeFirst();
			}
			if (RECENT_FRAMES.size() == FRAME_SEQUENCE_SIZE) {
				List<byte[]> all = new ArrayList<>(RECENT_FRAMES);
				sequence = List.of(all.get(all.size()-1));
			}
		}
		if (sequence != null) {
			List<byte[]> reviewFrames = List.copyOf(sequence);
			Minecraft.getInstance().execute(() -> {
				String telemetry = CombatTelemetry.snapshot();
				if (telemetry != null) LocalVisionRuntime.analyze(reviewFrames, telemetry,
					observation -> onObservation(observation, reviewFrames));
			});
		}
	}

	private static void onObservation(
			LocalVisionRuntime.Observation observation,
			List<byte[]> reviewFrames) {
		lastFeedbackFrames = reviewFrames;
		long now = Util.getMillis();
		if (!observation.outcome().equals("none")) {
			if (!observation.outcome().equals(lastOutcome) || now - lastOutcomeShownAt > 30_000L) {
				boolean victory = observation.outcome().equals("win");
				addCard(new ReviewCard(
						victory ? "Victory" : "Defeat",
						victory ? "♕" : "×",
						observation.explanation(),
						victory ? ChatFormatting.GREEN.getColor() : ChatFormatting.RED.getColor()));
				lastOutcome = observation.outcome();
				lastOutcomeShownAt = now;
			}
			return;
		}

		String normalizedRating = observation.rating().toLowerCase(Locale.ROOT);
		if (normalizedRating.equals("none") || normalizedRating.equals("unrated") || observation.explanation().isBlank()) {
			return;
		}
        // Each hybrid candidate is consumed once. Identical wording can describe distinct attacks.
        Rating rating = Rating.fromName(observation.rating());
        addCard(new ReviewCard(rating.label, rating.icon, observation.explanation(), switch (rating) { case BRILLIANT -> 0x26C2A3; case GREAT -> 0x749BBF; case BEST, EXCELLENT -> 0x81B64C; case GOOD -> 0x95B776; case BOOK -> 0xD4A37C; case INACCURACY -> 0xF7C631; case MISTAKE -> 0xFFA459; case BLUNDER -> 0xFA412D; case MISS -> 0xFF7668; default -> 0xAAAAAA; }));
        AiChessRatings.LOGGER.info("Combat review: {} — {}", rating.label, observation.explanation());
	}

	public static Path saveLatestFeedback(String rating, String explanation) throws IOException {
		return LocalVisionRuntime.saveFeedbackExample(lastFeedbackFrames, rating, explanation);
	}

	private static void addCard(ReviewCard card) {
		CARDS.addFirst(card);
		while (CARDS.size() > MAX_VISIBLE_CARDS) {
			CARDS.removeLast();
		}
	}

	private static void clearSession() {
        HybridReview.clear();
		synchronized (RECENT_FRAMES) {
			RECENT_FRAMES.clear();
		}
		CARDS.clear();
		lastRating = null;
		lastRatingExplanation = null;
		lastOutcome = null;
		lastFrameCaptureNanos = 0;
		lastFeedbackFrames = List.of();
	}

	private record ReviewCard(String title, String icon, String description, int color, long createdAt) {
		private ReviewCard(String title, String icon, String description, int color) {
			this(title, icon, description, color | 0xFF000000, Util.getMillis());
		}
	}

	private enum Rating {
		UNRATED("Unrated", "?", ChatFormatting.GRAY),
		BLUNDER("Blunder", "!!", ChatFormatting.DARK_RED),
		MISS("Miss", "x", ChatFormatting.GRAY),
		MISTAKE("Mistake", "!", ChatFormatting.RED),
		INACCURACY("Inaccuracy", "·", ChatFormatting.GOLD),
		BOOK("Book", "♙", ChatFormatting.AQUA),
		GOOD("Good", "✓", ChatFormatting.GREEN),
		EXCELLENT("Excellent", "★", ChatFormatting.GREEN),
		BEST("Best", "◆", ChatFormatting.AQUA),
		GREAT("Great", "✦", ChatFormatting.LIGHT_PURPLE),
		BRILLIANT("Brilliant", "✧", ChatFormatting.LIGHT_PURPLE);

		private final String label;
		private final String icon;
		private final ChatFormatting color;

		Rating(String label, String icon, ChatFormatting color) {
			this.label = label;
			this.icon = icon;
			this.color = color;
		}

		private static Rating fromName(String name) {
			for (Rating rating : values()) {
				if (rating.label.equalsIgnoreCase(name)) {
					return rating;
				}
			}
			throw new IllegalArgumentException("Unsupported model rating: " + name);
		}
	}
}
