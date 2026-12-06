package name.modid.client.combat;

import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.zip.*;
import java.io.*;
import com.google.gson.*;
import net.fabricmc.loader.api.FabricLoader;
import name.modid.AiChessRatings;

final class ManagedAi {
    private static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("ai-chess-ratings/managed-ai").toAbsolutePath();
    private static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(15)).build();
    private static volatile Process process;
    private static volatile boolean ready;
    private static volatile long budgetMs = 2000;
    static long budgetMs() { return budgetMs; }
    private static volatile String status = "Preparing AI";
    static boolean ready() { return ready && process != null && process.isAlive(); }
    static String status() { return ready() ? null : status; }
    static void initialize() {
        Runtime.getRuntime().addShutdownHook(new Thread(ManagedAi::stop));
        Thread worker = new Thread(ManagedAi::run, "pvp-managed-ai"); worker.setDaemon(true); worker.start();
    }
    private static void stop() { Process p = process; if (p != null) p.destroyForcibly(); ready = false; }
    private static void run() {
        try {
            if (!System.getProperty("os.name").toLowerCase().contains("win")) throw new IOException("Automatic runtime currently supports Windows x64 only");
            Files.createDirectories(DIR);
            Path model = DIR.resolve("qwen2.5-0.5b-instruct-q4_k_m.gguf");
            status = "Downloading AI model";
            download("https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf", model);
            var release = JsonParser.parseString(HTTP.send(HttpRequest.newBuilder(URI.create("https://api.github.com/repos/ggml-org/llama.cpp/releases/tags/b13002")).timeout(Duration.ofSeconds(30)).build(), HttpResponse.BodyHandlers.ofString()).body()).getAsJsonObject();
            boolean gpu = false;
            try { Process probe = new ProcessBuilder("nvidia-smi", "-L").redirectErrorStream(true).start(); gpu = probe.waitFor(5, java.util.concurrent.TimeUnit.SECONDS) && probe.exitValue()==0; if(probe.isAlive()) probe.destroyForcibly(); } catch(Exception ignored) {}
            for (String backend : gpu ? new String[]{"vulkan", "cuda", "cpu"} : new String[]{"vulkan", "cpu"}) {
                try { launch(release, model, backend); break; } catch(Exception e) { stop(); AiChessRatings.LOGGER.warn("AI backend {} failed", backend, e); }
            }
            if (!ready()) throw new IOException("No AI backend started");
            while (ready()) Thread.sleep(2000);
            status = "AI stopped; reviews paused";
        } catch(Exception e) { stop(); status = "AI setup failed; see log"; AiChessRatings.LOGGER.error("Automatic AI setup failed", e); }
    }
    private static void launch(JsonObject release, Path model, String backend) throws Exception {
        boolean gpu = !backend.equals("cpu");
        status = gpu ? "Installing GPU AI runtime" : "Installing CPU AI runtime";
        Path folder = DIR.resolve(backend + "-b13002"); Files.createDirectories(folder);
        String runtime = switch(backend) { case "vulkan" -> "bin-win-vulkan-x64.zip"; case "cuda" -> "bin-win-cuda-12.4-x64.zip"; default -> "bin-win-cpu-x64.zip"; };
        JsonObject asset = asset(release, runtime);
        Path marker=folder.resolve(".installed");
        if(!Files.isRegularFile(marker)) {
            unpack(asset, folder);
            if (backend.equals("cuda")) unpack(asset(release, "cudart-llama-bin-win-cuda-12.4-x64.zip"), folder);
            Files.writeString(marker,"b13002");
        }
        Path exe; try(var paths = Files.walk(folder)) { exe = paths.filter(p -> p.getFileName().toString().equals("llama-server.exe")).findFirst().orElseThrow(); }
        status = "Starting local AI";
        process = new ProcessBuilder(exe.toString(), "-m", model.toString(), "--host", "127.0.0.1", "--port", "8089", "-ngl", gpu ? "99" : "0", "-c", "2048", "-np", "1", "-t", "2", "-b", "64", "-ub", "32", "-lv", "3").directory(exe.getParent().toFile()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(DIR.resolve(backend + "-server.log").toFile())).start();
        for(int i=0;i<120;i++) { if(!process.isAlive()) throw new IOException("AI process exited"); try { if(HTTP.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:8089/health")).timeout(Duration.ofSeconds(1)).build(),HttpResponse.BodyHandlers.discarding()).statusCode()==200) { benchmark(); ready=true; AiChessRatings.LOGGER.info("Managed AI ready: {}, deadline {} ms", backend, budgetMs); return; } } catch(IOException ignored) {} Thread.sleep(500); }
        throw new IOException("AI startup timeout");
    }
    static void warmCombat() throws Exception { benchmark(); }
    private static void benchmark() throws Exception {
        status = "Benchmarking AI";
        JsonObject body = new JsonObject(); body.addProperty("model", "local"); body.addProperty("max_tokens", 48); body.addProperty("temperature", 0);
        JsonArray messages = new JsonArray(); JsonObject msg = new JsonObject(); msg.addProperty("role", "user"); msg.addProperty("content", "Review local Minecraft PvP only. Unknown attribution is not a mistake. No live advice. Return a short JSON rating and explanation. " + "Window: attempts 2, probable hits 1, combo 1, local damage 4, starting HP 20, ending HP 16. Outgoing damage unknown. ".repeat(5)); messages.add(msg); body.add("messages", messages);
        long start = System.nanoTime();
        var response = HTTP.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:8089/v1/chat/completions")).timeout(Duration.ofSeconds(30)).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(), HttpResponse.BodyHandlers.ofString());
        if(response.statusCode()!=200) throw new IOException("Benchmark HTTP " + response.statusCode());
        long elapsed = (System.nanoTime()-start)/1_000_000;
        budgetMs = Math.max(2000, Math.min(20000, elapsed * 2 + 500));
        DevLogSync.record("benchmark_ms="+elapsed);
        AiChessRatings.LOGGER.info("AI benchmark: {} ms", elapsed);
    }
    private static JsonObject asset(JsonObject release, String suffix) throws IOException { for(var item:release.getAsJsonArray("assets")) { var a=item.getAsJsonObject(); String name=a.get("name").getAsString(); if(name.endsWith(suffix) && (suffix.startsWith("cudart") || !name.startsWith("cudart"))) return a; } throw new IOException("Release asset missing: "+suffix); }
    private static void unpack(JsonObject asset, Path folder) throws Exception {
        Path archive=DIR.resolve(asset.get("name").getAsString()); download(asset.get("browser_download_url").getAsString(),archive);
        if(Files.size(archive)!=asset.get("size").getAsLong()) { Files.delete(archive); throw new IOException("Runtime size mismatch"); }
        if(asset.has("digest") && !asset.get("digest").isJsonNull()) { String expected=asset.get("digest").getAsString(); if(expected.startsWith("sha256:")) { var md=java.security.MessageDigest.getInstance("SHA-256"); try(var in=Files.newInputStream(archive)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)md.update(b,0,n);} if(!expected.substring(7).equalsIgnoreCase(java.util.HexFormat.of().formatHex(md.digest()))) {Files.delete(archive);throw new IOException("Runtime checksum mismatch");} } }
        try(var zip=new ZipInputStream(Files.newInputStream(archive))) { ZipEntry e; while((e=zip.getNextEntry())!=null) { Path p=folder.resolve(e.getName()).normalize(); if(!p.startsWith(folder)) throw new IOException("Unsafe ZIP path"); if(e.isDirectory()) Files.createDirectories(p); else {Files.createDirectories(p.getParent()); Files.copy(zip,p,StandardCopyOption.REPLACE_EXISTING);} } }
    }
    private static void download(String url, Path dest) throws Exception { if(Files.isRegularFile(dest)&&Files.size(dest)>0)return; Path tmp=dest.resolveSibling(dest.getFileName()+".part"); var r=HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(30)).build(),HttpResponse.BodyHandlers.ofFile(tmp)); if(r.statusCode()!=200){Files.deleteIfExists(tmp);throw new IOException("Download HTTP "+r.statusCode());} Files.move(tmp,dest,StandardCopyOption.REPLACE_EXISTING); }
}
