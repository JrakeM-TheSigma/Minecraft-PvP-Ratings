package name.modid.client.combat;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import name.modid.AiChessRatings;

public final class LocalVisionRuntime {
	private static final String RELEASE_TAG = "b13002";
	private static final String MODEL_REVISION = "1bc3c9f74ceafd4c8d4411cc9cf188bba3798f91";
	private static final String MODEL_FILE = "SmolVLM2-2.2B-Instruct-Q4_K_M.gguf";
	private static final String PROJECTOR_FILE = "mmproj-SmolVLM2-2.2B-Instruct-Q8_0.gguf";
	private static final String RUNTIME_ARCHIVE = "llama-" + RELEASE_TAG + "-bin-win-cpu-x64.zip";
	private static final Path DATA_DIR = FabricLoader.getInstance().getConfigDir().resolve("ai-chess-ratings");
	private static final Path RUNTIME_DIR = DATA_DIR.resolve("llama-runtime");
	private static final Path SERVER_EXECUTABLE = RUNTIME_DIR.resolve("llama-server.exe");
	private static final Path MODEL_PATH = DATA_DIR.resolve(MODEL_FILE);
	private static final Path PROJECTOR_PATH = DATA_DIR.resolve(PROJECTOR_FILE);
	private static final Path RUNTIME_ARCHIVE_PATH = DATA_DIR.resolve(RUNTIME_ARCHIVE);
	private static final Artifact RUNTIME = new Artifact(
			"https://github.com/ggml-org/llama.cpp/releases/download/" + RELEASE_TAG + "/" + RUNTIME_ARCHIVE,
			RUNTIME_ARCHIVE_PATH, 25_611_608L,
			"1828900b9eb96130717f720291b344f5936c8c233ed94523dd680af0d8140f23", "llama.cpp runtime");
	private static final Artifact MODEL = new Artifact(
			"https://huggingface.co/ggml-org/SmolVLM2-2.2B-Instruct-GGUF/resolve/" + MODEL_REVISION + "/"
					+ MODEL_FILE + "?download=true",
			MODEL_PATH, 1_112_602_656L,
			"0cf76814555b8665149075b74ab6b5c1d428ea1d3d01c1918c12012e8d7c9f58", "2.2B vision model");
	private static final Artifact PROJECTOR = new Artifact(
			"https://huggingface.co/ggml-org/SmolVLM2-2.2B-Instruct-GGUF/resolve/" + MODEL_REVISION + "/"
					+ PROJECTOR_FILE + "?download=true",
			PROJECTOR_PATH, 592_523_200L,
			"ae07ea1facd07dd3230c4483b63e8cda96c6944ad2481f33d531f79e892dd024", "vision adapter");
	private static final HttpClient HTTP = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(15))
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();
	private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "ai-chess-ratings-vision");
		thread.setDaemon(true);
		return thread;
	});
	private static final AtomicBoolean STARTED = new AtomicBoolean();
	private static final AtomicBoolean ANALYSIS_RUNNING = new AtomicBoolean();
	private static volatile State state = State.NOT_STARTED;
	private static volatile String currentTask = "Preparing the local vision model.";
	private static volatile int downloadPercent;
	private static volatile String failureReason = "";
	private static volatile String analysisWarning = "";
	private static volatile long analysisStarted;
	private static volatile long nextReviewAt;
	private static volatile int serverPort;
	private static volatile Process serverProcess;

	static {
		Runtime.getRuntime().addShutdownHook(new Thread(LocalVisionRuntime::stopServer, "ai-chess-ratings-stop"));
	}

	private LocalVisionRuntime() {
	}

	public static void initialize() {
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> stopServer());
		if (!STARTED.compareAndSet(false, true)) {
			return;
		}
		WORKER.execute(() -> {
			try {
				prepareRuntime();
				startServer();
				state = State.READY;
				AiChessRatings.LOGGER.info("Local screenshot vision model is ready.");
			} catch (Exception exception) {
				reportFailure("Could not start the local screenshot vision model.", exception);
			}
		});
	}

	public static String statusText() {
		return switch (state) {
			case NOT_STARTED -> "Local vision AI is waiting to start.";
			case PREPARING -> currentTask;
			case DOWNLOADING -> "Downloading " + currentTask + ": " + downloadPercent + "%.";
			case STARTING -> "Starting the local vision model.";
			case READY -> analysisWarning.isEmpty()
					? (ANALYSIS_RUNNING.get() ? "Analyzing combat... " + ((System.nanoTime() - analysisStarted) / 1_000_000_000L) + "s" : "Ready; waiting for combat.")
					: "Vision review issue: " + analysisWarning + " Retrying.";
			case FAILED -> "Local vision AI unavailable: " + failureReason;
			case STOPPED -> "Local vision AI stopped.";
		};
	}

	public static boolean isReady() {
		return state == State.READY && serverProcess != null && serverProcess.isAlive();
	}

	public static boolean canCaptureFrame() {
		return isReady();
	}

	public static Path saveFeedbackExample(List<byte[]> frames, String rating, String explanation) throws IOException {
		String normalizedRating = null;
		for (String supportedRating : List.of("none", "Blunder", "Miss", "Mistake", "Inaccuracy", "Book",
				"Good", "Excellent", "Best", "Great", "Brilliant")) {
			if (supportedRating.equalsIgnoreCase(rating)) {
				normalizedRating = supportedRating;
				break;
			}
		}
		if (normalizedRating == null) {
			throw new IllegalArgumentException("Use one of the chess-style ratings or none.");
		}
		String cleanedExplanation = explanation == null ? "" : explanation.strip();
		if (cleanedExplanation.isEmpty() || cleanedExplanation.length() > 500) {
			throw new IllegalArgumentException("Enter a reason between 1 and 500 characters.");
		}
		if (frames.isEmpty()) {
			throw new IOException("No completed screenshot review is available to save yet.");
		}

		Path feedbackDirectory = DATA_DIR.resolve("feedback");
		Files.createDirectories(feedbackDirectory);
		String fileId = UUID.randomUUID().toString();
		Path outputPath = feedbackDirectory.resolve("example-" + fileId + ".zip");
		Path partialPath = outputPath.resolveSibling(outputPath.getFileName() + ".part");
		boolean saved = false;
		try {
			try (ZipOutputStream archive = new ZipOutputStream(Files.newOutputStream(partialPath))) {
				for (int index = 0; index < frames.size(); index++) {
					archive.putNextEntry(new ZipEntry("frame-" + (index + 1) + ".jpg"));
					archive.write(frames.get(index));
					archive.closeEntry();
				}
				JsonObject metadata = new JsonObject();
				metadata.addProperty("formatVersion", 1);
				metadata.addProperty("rating", normalizedRating);
				metadata.addProperty("explanation", cleanedExplanation);
				archive.putNextEntry(new ZipEntry("feedback.json"));
				archive.write(metadata.toString().getBytes(StandardCharsets.UTF_8));
				archive.closeEntry();
			}
			try {
				Files.move(partialPath, outputPath, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException exception) {
				Files.move(partialPath, outputPath);
			}
			saved = true;
			return outputPath;
		} finally {
			if (!saved) {
				Files.deleteIfExists(partialPath);
			}
		}
	}

	public static void analyze(List<byte[]> frames, String telemetry, Consumer<Observation> callback) {
		if (!isReady() || System.nanoTime() < nextReviewAt || !ANALYSIS_RUNNING.compareAndSet(false, true)) {
			return;
		}
		analysisStarted = System.nanoTime();
		analysisWarning = "";
		WORKER.execute(() -> {
			try {
				Observation observation = requestReview(frames, telemetry);
				analysisWarning = "";
				Minecraft.getInstance().execute(() -> callback.accept(observation));
			} catch (Exception exception) {
				reportAnalysisFailure(exception);
				if (exception instanceof java.net.http.HttpTimeoutException && state != State.STOPPED) {
					try {
						state = State.STARTING;
						Process old = serverProcess;
						if (old != null && old.isAlive()) {
							old.destroyForcibly();
							if (!old.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) throw new IOException("Old inference process did not stop");
						}
						if (WORKER.isShutdown()) return;
						startServer();
						state = State.READY;
					} catch (Exception restartError) {
						if (!WORKER.isShutdown()) reportFailure("Inference restart failed", restartError);
					}
				}
			} finally {
				nextReviewAt = System.nanoTime() + (analysisWarning.isEmpty() ? 3_000_000_000L : 15_000_000_000L);
				ANALYSIS_RUNNING.set(false);
			}
		});
	}

	private static void prepareRuntime() throws IOException, InterruptedException {
		if (!System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("windows")
				|| !System.getProperty("os.arch", "").matches("(?i)(amd64|x86_64)")) {
			throw new IOException("The bundled local vision runtime currently supports Windows x64 only.");
		}
		Files.createDirectories(DATA_DIR);
		downloadAndVerify(RUNTIME);
		downloadAndVerify(MODEL);
		downloadAndVerify(PROJECTOR);
		extractRuntime();
	}

	private static void downloadAndVerify(Artifact artifact) throws IOException, InterruptedException {
		currentTask = artifact.description;
		state = State.PREPARING;
		if (Files.isRegularFile(artifact.path)) {
			state = State.PREPARING;
			if (Files.size(artifact.path) == artifact.size && sha256(artifact.path).equals(artifact.sha256)) {
				return;
			}
			Files.deleteIfExists(artifact.path);
		}

		state = State.DOWNLOADING;
		downloadPercent = 0;
		Path partialPath = artifact.path.resolveSibling(artifact.path.getFileName() + ".part");
		Files.deleteIfExists(partialPath);
		HttpRequest request = HttpRequest.newBuilder(URI.create(artifact.url))
				.timeout(Duration.ofMinutes(30))
				.header("User-Agent", "AI-PvP-Ratings/1.0")
				.GET()
				.build();
		HttpResponse<InputStream> response = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
		if (response.statusCode() != 200) {
			try (InputStream body = response.body()) {
				throw new IOException(artifact.description + " download returned HTTP " + response.statusCode() + ".");
			}
		}

		boolean complete = false;
		try (InputStream input = response.body(); OutputStream output = Files.newOutputStream(partialPath)) {
			MessageDigest digest = sha256Digest();
			byte[] buffer = new byte[64 * 1024];
			long bytesRead = 0;
			int count;
			while ((count = input.read(buffer)) != -1) {
				output.write(buffer, 0, count);
				digest.update(buffer, 0, count);
				bytesRead += count;
				downloadPercent = (int) Math.min(100, bytesRead * 100 / artifact.size);
			}
			if (bytesRead != artifact.size) {
				throw new IOException(artifact.description + " had an unexpected file size.");
			}
			if (!HexFormat.of().formatHex(digest.digest()).equals(artifact.sha256)) {
				throw new IOException(artifact.description + " failed its SHA-256 integrity check.");
			}
			try {
				Files.move(partialPath, artifact.path, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException exception) {
				Files.move(partialPath, artifact.path, StandardCopyOption.REPLACE_EXISTING);
			}
			complete = true;
		} finally {
			if (!complete) {
				Files.deleteIfExists(partialPath);
			}
		}
	}

	private static void extractRuntime() throws IOException {
		Files.createDirectories(RUNTIME_DIR);
		Path normalizedRoot = RUNTIME_DIR.toAbsolutePath().normalize();
		try (ZipFile archive = new ZipFile(RUNTIME_ARCHIVE_PATH.toFile())) {
			Enumeration<? extends ZipEntry> entries = archive.entries();
			while (entries.hasMoreElements()) {
				ZipEntry entry = entries.nextElement();
				Path destination = normalizedRoot.resolve(entry.getName()).normalize();
				if (!destination.startsWith(normalizedRoot)) {
					throw new IOException("Runtime archive contained an invalid path.");
				}
				if (entry.isDirectory()) {
					Files.createDirectories(destination);
				} else {
					if (Files.isRegularFile(destination) && Files.size(destination) == entry.getSize()) {
						continue;
					}
					Files.createDirectories(destination.getParent());
					try (InputStream input = archive.getInputStream(entry)) {
						Files.copy(input, destination, StandardCopyOption.REPLACE_EXISTING);
					}
				}
			}
		}
		if (!Files.isRegularFile(SERVER_EXECUTABLE)) {
			throw new IOException("llama-server.exe was not present in the verified runtime archive.");
		}
	}

	private static void startServer() throws IOException, InterruptedException {
		try (ServerSocket socket = new ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"))) {
			serverPort = socket.getLocalPort();
		}
		int threads = Math.max(1, Math.min(3, Runtime.getRuntime().availableProcessors() / 2));
		List<String> command = List.of(
				SERVER_EXECUTABLE.toString(),
				"--model", MODEL_PATH.toString(),
				"--mmproj", PROJECTOR_PATH.toString(),
				"--host", "127.0.0.1",
				"--port", Integer.toString(serverPort),
				"--alias", "local-vision",
				"--threads", Integer.toString(threads),
				"--threads-batch", Integer.toString(threads),
				"--threads-http", "1",
				"--ctx-size", "2048",
				"--predict", "96",
				"--parallel", "1",
				"--gpu-layers", "0",
				"--image-max-tokens", "128",
				"--no-mmproj-offload",
				"--no-warmup",
				"--no-webui");
		serverProcess = new ProcessBuilder(command)
				.directory(RUNTIME_DIR.toFile())
				.redirectErrorStream(true)
				.redirectOutput(ProcessBuilder.Redirect.appendTo(DATA_DIR.resolve("llama-server.log").toFile()))
				.start();
		state = State.STARTING;
		for (int attempt = 0; attempt < 120; attempt++) {
			if (!serverProcess.isAlive()) {
				throw new IOException("llama-server exited during startup with code " + serverProcess.exitValue() + ".");
			}
			try {
				HttpResponse<String> response = HTTP.send(
						HttpRequest.newBuilder(URI.create(serverUrl() + "/health"))
								.timeout(Duration.ofSeconds(2))
								.GET()
								.build(),
						HttpResponse.BodyHandlers.ofString());
				if (response.statusCode() == 200) {
					return;
				}
			} catch (IOException ignored) {
			}
			Thread.sleep(500);
		}
		throw new IOException("llama-server did not become ready within 60 seconds.");
	}

	private static Observation requestReview(List<byte[]> frames, String telemetry) throws IOException, InterruptedException {
		JsonObject message = new JsonObject();
		message.addProperty("role", "user");
		message.addProperty("content", "Rate only the local player's completed PvP action from telemetry. Attacks are attempts, not confirmed hits. Opponent hints may be unreliable. Credit forced totems or Turtle Master only with evidence. No live advice or enemy health numbers. If uncertain use none. Never infer a mistake from an attack attempt alone. Explanation must be one complete sentence of 3-10 words naming a concrete observed action and consequence. Do not repeat the rating or say the local player was rated. Return JSON rating, explanation, outcome. Outcome must be none. Ratings: none, Blunder, Miss, Mistake, Inaccuracy, Book, Good, Excellent, Best, Great, Brilliant.\n" + telemetry);

		JsonArray messages = new JsonArray();
		messages.add(message);

		JsonObject requestBody = new JsonObject();
		requestBody.addProperty("model", "local-vision");
		requestBody.add("messages", messages);
		requestBody.addProperty("temperature", 0.1);
		requestBody.addProperty("max_tokens", 64);
		requestBody.add("response_format", responseFormat());

		HttpRequest request = HttpRequest.newBuilder(URI.create(serverUrl() + "/v1/chat/completions"))
				.timeout(Duration.ofSeconds(60))
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(requestBody.toString()))
				.build();
		long started = System.nanoTime();
		AiChessRatings.LOGGER.info("Submitting text-only combat review: {} characters", telemetry.length());
		HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
		AiChessRatings.LOGGER.info("Review HTTP {} after {} ms", response.statusCode(), (System.nanoTime()-started)/1_000_000L);
		if (response.statusCode() != 200) {
			throw new IOException("Local vision server returned HTTP " + response.statusCode() + ".");
		}
		JsonObject responseJson = JsonParser.parseString(response.body()).getAsJsonObject();
		JsonObject choice = responseJson.getAsJsonArray("choices").get(0).getAsJsonObject();
		if (choice.has("finish_reason") && "length".equals(choice.get("finish_reason").getAsString())) return new Observation("none", "", "none");
		String generated = choice.getAsJsonObject("message").get("content").getAsString();
		AiChessRatings.LOGGER.info("Local review response: {}", generated);
		return parseObservation(generated);
	}

	private static JsonObject responseFormat() {
		JsonArray ratings = new JsonArray();
		for (String rating : List.of("none", "Blunder", "Miss", "Mistake", "Inaccuracy", "Book",
				"Good", "Excellent", "Best", "Great", "Brilliant")) {
			ratings.add(rating);
		}
		JsonArray outcomes = new JsonArray();
		outcomes.add("none");
		outcomes.add("win");
		outcomes.add("loss");

		JsonObject properties = new JsonObject();
		properties.add("rating", enumSchema(ratings));
		properties.add("explanation", stringSchema());
		properties.add("outcome", enumSchema(outcomes));
		JsonObject schema = new JsonObject();
		schema.addProperty("type", "object");
		schema.add("properties", properties);
		JsonArray required = new JsonArray();
		required.add("rating");
		required.add("explanation");
		required.add("outcome");
		schema.add("required", required);
		schema.addProperty("additionalProperties", false);

		JsonObject jsonSchema = new JsonObject();
		jsonSchema.addProperty("name", "gameplay_review");
		jsonSchema.addProperty("strict", true);
		jsonSchema.add("schema", schema);
		JsonObject format = new JsonObject();
		format.addProperty("type", "json_schema");
		format.add("json_schema", jsonSchema);
		return format;
	}

	private static JsonObject enumSchema(JsonArray values) {
		JsonObject schema = new JsonObject();
		schema.addProperty("type", "string");
		schema.add("enum", values);
		return schema;
	}

	private static JsonObject stringSchema() {
		JsonObject schema = new JsonObject();
		schema.addProperty("type", "string");
		return schema;
	}

	private static Observation parseObservation(String generated) throws IOException {
		int start = generated.indexOf('{');
		int end = generated.lastIndexOf('}');
		if (start < 0 || end <= start) {
			throw new IOException("Vision model returned an invalid review.");
		}
		JsonObject result = JsonParser.parseString(generated.substring(start, end + 1)).getAsJsonObject();
		String rating = result.get("rating").getAsString().trim();
		for (String candidate : List.of("none", "Blunder", "Miss", "Mistake", "Inaccuracy", "Book", "Good", "Excellent", "Best", "Great", "Brilliant")) { if (candidate.equalsIgnoreCase(rating)) { rating = candidate; break; } }
		String explanation = result.get("explanation").getAsString().replaceAll("\\s+", " ").trim();
		String outcome = result.get("outcome").getAsString();
		if (!rating.equals("none") && (explanation.split("\\s+").length > 18 || explanation.length() > 160 || explanation.split("\\s+").length < 3 || !explanation.matches(".*[.!?]$") || explanation.toLowerCase(java.util.Locale.ROOT).matches(".*(was rated|due to the[.!?]|rated as|rating of).*"))) {
			return new Observation("none", "", "none");
		}
		if (!List.of("none", "Blunder", "Miss", "Mistake", "Inaccuracy", "Book",
				"Good", "Excellent", "Best", "Great", "Brilliant").contains(rating)) {
			throw new IOException("Vision model selected an unsupported rating.");
		}
		if (!List.of("none", "win", "loss").contains(outcome)) {
			throw new IOException("Vision model returned an unsupported game result.");
		}
		if ((!rating.equals("none") || !outcome.equals("none"))
				&& (explanation.isBlank()
						|| explanation.equalsIgnoreCase(rating))) {
			throw new IOException("Vision model returned a review without a useful explanation.");
		}
		if (!hasVisibleResultEvidence(outcome, explanation)) {
			outcome = "none";
		}
		return new Observation(rating, explanation, outcome);
	}

	private static boolean hasVisibleResultEvidence(String outcome, String explanation) {
		if (outcome.equals("none")) {
			return true;
		}
		boolean namesResult = outcome.equals("win")
				? explanation.matches("(?i).*\\b(win|won|victory|winner)\\b.*")
				: explanation.matches("(?i).*\\b(loss|lost|defeat|defeated)\\b.*");
		return namesResult && explanation.matches("(?i).*\\b(screen|text|says|shows)\\b.*");
	}

	private static String serverUrl() {
		return "http://127.0.0.1:" + serverPort;
	}

	private static String sha256(Path path) throws IOException {
		MessageDigest digest = sha256Digest();
		try (InputStream input = Files.newInputStream(path)) {
			byte[] buffer = new byte[64 * 1024];
			int count;
			while ((count = input.read(buffer)) != -1) {
				digest.update(buffer, 0, count);
			}
		}
		return HexFormat.of().formatHex(digest.digest());
	}

	private static MessageDigest sha256Digest() throws IOException {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException exception) {
			throw new IOException("SHA-256 is unavailable.", exception);
		}
	}

	private static void reportFailure(String message, Exception exception) {
		failureReason = exception.getMessage() == null ? message : exception.getMessage();
		if (failureReason.length() > 120) {
			failureReason = failureReason.substring(0, 117) + "...";
		}
		state = State.FAILED;
		AiChessRatings.LOGGER.error(message, exception);
	}

	private static void reportAnalysisFailure(Exception exception) {
		if (serverProcess == null || !serverProcess.isAlive()) {
			reportFailure("Local vision analysis failed.", exception);
			return;
		}
		analysisWarning = exception.getMessage() == null
				? "The model returned an unusable review."
				: exception.getMessage();
		if (analysisWarning.length() > 100) {
			analysisWarning = analysisWarning.substring(0, 97) + "...";
		}
		AiChessRatings.LOGGER.warn("Local vision review failed; it will retry on a later frame.", exception);
	}

	private static void stopServer() {
		state = State.STOPPED;
		WORKER.shutdownNow();
		Process process = serverProcess;
		if (process == null || !process.isAlive()) {
			return;
		}
		process.destroy();
		try {
			if (!process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) {
				process.destroyForcibly();
			}
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			process.destroyForcibly();
		}
	}

	public record Observation(String rating, String explanation, String outcome) {
	}

	private record Artifact(String url, Path path, long size, String sha256, String description) {
	}

	private enum State {
		NOT_STARTED,
		PREPARING,
		DOWNLOADING,
		STARTING,
		READY,
		FAILED,
		STOPPED
	}
}
