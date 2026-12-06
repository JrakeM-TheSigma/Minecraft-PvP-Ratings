package name.modid.client.combat;

import com.google.gson.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import net.fabricmc.loader.api.FabricLoader;
import name.modid.AiChessRatings;

/** Temporary, opt-in diagnostic uploader. No raw Minecraft logs are read. */
public final class DevLogSync {
    private static final Path CONFIG = FabricLoader.getInstance().getConfigDir().resolve("ai-chess-ratings/dev-log-sync.properties");
    private static final URI TARGET = URI.create("https://api.github.com/repos/JrakeM-TheSigma/Minecraft-PvP-Ratings/contents/dev-logs/JrakeM/latest.log");
    private static final ArrayDeque<String> EVENTS = new ArrayDeque<>();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private static volatile boolean enabled;
    private static String lastUploaded = "";
    public static void initialize() {
        Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r,"pvp-dev-log-sync"); t.setDaemon(true); return t; }).scheduleWithFixedDelay(DevLogSync::upload,0,60,TimeUnit.SECONDS);
    }
    // Call only with fixed diagnostic labels and numeric metrics, never arbitrary game text.
    public static synchronized void record(String event) {
        if (!enabled) return;
        if (!event.matches("[A-Za-z0-9 _=.,:-]{1,200}")) return;
        EVENTS.addLast(Instant.now()+" "+event);
        while (EVENTS.size()>500) EVENTS.removeFirst();
    }
    public static void detail(String category,String value) {
        // Only callers supplying bounded gameplay evidence, knowledge IDs or AI judgment.
        String clean=value.replaceAll("[^A-Za-z0-9 _=.,:;()/#+\\-]", " ").replaceAll(" +"," ");
        for(int i=0;i<Math.min(clean.length(),1800);i+=160) record((category+" "+clean.substring(i,Math.min(i+160,clean.length()))).replaceAll("[^A-Za-z0-9 _=.,:-]"," "));
    }
    private static HttpRequest.Builder request(String token) {
        return HttpRequest.newBuilder(TARGET).timeout(Duration.ofSeconds(20)).header("Authorization","Bearer "+token).header("Accept","application/vnd.github+json").header("X-GitHub-Api-Version","2022-11-28");
    }
    private static void upload() {
        try {
            Properties p=new Properties();
            if(Files.exists(CONFIG)) try(var reader=Files.newBufferedReader(CONFIG)){p.load(reader);}
            String token=p.getProperty("token","").strip();
            enabled=Boolean.parseBoolean(p.getProperty("enabled","false")) && !token.isBlank();
            if(!enabled) { synchronized(DevLogSync.class){EVENTS.clear();} return; }
            String snapshot; synchronized(DevLogSync.class){snapshot=String.join("\n",EVENTS);}
            if(snapshot.isBlank() || snapshot.equals(lastUploaded)) return;
            var get=HTTP.send(request(token).GET().build(),HttpResponse.BodyHandlers.ofString());
            JsonObject body=new JsonObject();
            if(get.statusCode()==200) body.addProperty("sha",JsonParser.parseString(get.body()).getAsJsonObject().get("sha").getAsString());
            else if(get.statusCode()!=404) { AiChessRatings.LOGGER.warn("Dev log sync read HTTP {}",get.statusCode()); return; }
            body.addProperty("message","Update opt-in PvP diagnostics");
            body.addProperty("content",Base64.getEncoder().encodeToString(snapshot.getBytes(StandardCharsets.UTF_8)));
            body.addProperty("branch","main");
            var put=HTTP.send(request(token).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString(body.toString())).build(),HttpResponse.BodyHandlers.discarding());
            if(put.statusCode()==200 || put.statusCode()==201) {lastUploaded=snapshot; AiChessRatings.LOGGER.info("Dev log sync uploaded");}
            else AiChessRatings.LOGGER.warn("Dev log sync write HTTP {}",put.statusCode());
        } catch(Exception e){AiChessRatings.LOGGER.warn("Dev log sync failed: {}",e.getClass().getSimpleName());}
    }
}
