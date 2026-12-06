package name.modid.client.combat;

import com.google.gson.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import net.fabricmc.loader.api.FabricLoader;
import name.modid.AiChessRatings;

/** One bounded AI request; abstain at deadline, never display stale AI results. */
final class HybridReview {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(500)).build();
    private static final long MAX_AGE = 20_000_000_000L;
    private static final String DEFAULT = "Rate local player only. Attack attempts and hurt animations do not prove attribution. Credit forced resource use only with evidence. No live advice or exact enemy health. Unknown is not a mistake.";
    private static volatile String knowledge = DEFAULT;
    private static volatile String language = "English";
    private static volatile String profile = "{}";
    private static String loadedPlayer = "";
    private static long refreshAt;
    private static CompletableFuture<?> refresh;
    private static void refreshProfile(String player) {
        try {
            var p = KnowledgeIndex.read("personal/"+player+"/profile.json");
            var prefs = p.has("review_preferences") ? p.getAsJsonObject("review_preferences") : new JsonObject();
            String lang = prefs.has("explanation_language") ? prefs.get("explanation_language").getAsString() : "English";
            if (!lang.matches("[\\p{L} _-]{1,40}")) lang="English";
            language=lang; profile=p.toString();
            AiChessRatings.LOGGER.info("GitHub profile applied: {} language={}",player,language);
        } catch(Exception e) { AiChessRatings.LOGGER.info("GitHub profile unavailable: {}",player); }
    }
    private static void refreshInstructions() {
        try {
            var response=HTTP.send(HttpRequest.newBuilder(URI.create(URL)).timeout(Duration.ofSeconds(8)).GET().build(),HttpResponse.BodyHandlers.ofString());
            if(response.statusCode()==200 && !response.body().isBlank() && response.body().length()<=8192) {
                knowledge=response.body(); Files.createDirectories(CACHE.getParent()); Files.writeString(CACHE,knowledge);
                AiChessRatings.LOGGER.info("GitHub compact instructions applied: {} chars",knowledge.length());
            }
        } catch(Exception e) { AiChessRatings.LOGGER.info("GitHub instructions refresh unavailable"); }
    }
    private static final Path CACHE = FabricLoader.getInstance().getConfigDir().resolve("ai-chess-ratings/hybrid-knowledge.md");
    private static final String URL = "https://raw.githubusercontent.com/JrakeM-TheSigma/Minecraft-PvP-Ratings/main/runtime/compact-review.md";
    private static final URI ENDPOINT = URI.create("http://127.0.0.1:8089/v1/chat/completions");
    private static CompletableFuture<HttpResponse<String>> pending;
    private static CombatTelemetry.Candidate candidate;
    private static long deadline, retryAt;
    private static java.util.Map<String,String[]> options = java.util.Map.of();
    private static Object world;
    private static CompletableFuture<?> warmup;
    private static boolean warmed;
    static void initialize() {
        ManagedAi.initialize();
        CompletableFuture.runAsync(KnowledgeIndex::load);
        CompletableFuture.runAsync(() -> {
            try { if (Files.isRegularFile(CACHE) && Files.size(CACHE) <= 8192) knowledge = Files.readString(CACHE); } catch (Exception ignored) {}
            try {
                var response = HTTP.send(HttpRequest.newBuilder(URI.create(URL)).timeout(Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200 && response.body().length() <= 8192 && !response.body().isBlank()) {
                    knowledge = response.body(); Files.createDirectories(CACHE.getParent()); Files.writeString(CACHE, knowledge);
                }
            } catch (Exception e) { AiChessRatings.LOGGER.info("Hybrid knowledge offline; using cache/default."); }
        });
    }
    static void clear() { if (pending != null) pending.cancel(true); pending = null; candidate = null; world = null; retryAt = 0; warmed=false; if(warmup!=null) warmup.cancel(true); warmup=null; }
    static void tick(Object level, Consumer<LocalVisionRuntime.Observation> output) {
        if (world != level) { clear(); world = level; }
        long now = System.nanoTime();
        var local = net.minecraft.client.Minecraft.getInstance().player;
        if(local!=null) {
            String name=local.getGameProfile().name();
            if(name.matches("[A-Za-z0-9_]{1,16}") && (!name.equals(loadedPlayer) || now>=refreshAt) && (refresh==null || refresh.isDone())) {
                if(!name.equals(loadedPlayer)) { language="English"; profile="{}"; }
                loadedPlayer=name; refreshAt=now+300_000_000_000L;
                refresh=CompletableFuture.runAsync(()->{ refreshProfile(name); refreshInstructions(); KnowledgeIndex.load(); });
            }
        }
        if (!ManagedAi.ready()) return;
        if (!warmed) {
            if (warmup == null && now >= retryAt) {
                warmup = CompletableFuture.runAsync(() -> {
                    try { ManagedAi.warmCombat(); } catch(Exception e) { throw new CompletionException(e); }
                });
            } else if (warmup != null && warmup.isDone()) {
                if (!warmup.isCompletedExceptionally()) warmed=true;
                else { warmup=null; retryAt=now+5_000_000_000L; }
            }
            while(CombatTelemetry.pollReview()!=null) {}
            return;
        }
        if (pending != null && (pending.isDone() || now >= deadline)) {
            LocalVisionRuntime.Observation result = null;
            if (pending.isDone()) {
                try { result = parse(pending.join()); } catch (Exception e) { AiChessRatings.LOGGER.warn("AI review failed: {}", e.toString()); }
            }
            if (result == null) { DevLogSync.record(pending.isDone()?"review rejected or failed":"review deadline exceeded"); AiChessRatings.LOGGER.info("AI review unavailable; cooldown before retry"); pending.cancel(true); retryAt = now + 4_000_000_000L;  }
            else { DevLogSync.record("review rating="+result.rating()); AiChessRatings.LOGGER.info("AI review: {}", result.rating()); if (!"none".equalsIgnoreCase(result.rating())) output.accept(result); }
            pending = null; candidate = null;
        }
        CombatTelemetry.Candidate next;
        while (ManagedAi.ready() && pending == null && now >= retryAt && (next = CombatTelemetry.pollReview()) != null) {
            if (!ManagedAi.ready() || pending != null || now < retryAt || next.telemetry() == null || System.currentTimeMillis()-next.created()>15000) {  continue; }
            candidate = next; deadline = now + Math.min(MAX_AGE, ManagedAi.budgetMs() * 1_000_000L);
            options = choices(next);
            if(options.size()==1) { DevLogSync.record("candidate no eligible options"); candidate=null; continue; }
            DevLogSync.record("request options="+options.size()+" budget_ms="+ManagedAi.budgetMs());
            final var selectedOptions=options; final var review=next;
            pending = CompletableFuture.supplyAsync(() -> {
            JsonObject body = new JsonObject(); body.addProperty("model", "local"); body.addProperty("temperature", 0); body.addProperty("max_tokens", 80); body.addProperty("cache_prompt", true);
            JsonArray messages = new JsonArray(); JsonObject msg = new JsonObject(); msg.addProperty("role", "system");
            msg.addProperty("content", "Review only the local player's observed action. Select one option ID and generate a concise explanation of the selected action and its consequence. Options describe evidence, not proven tactical quality. Choose none if no decision is supported. A phrase is evidence, not proof of quality; do not select a severe or exceptional rating without evidence of avoidability or exceptional outcome. Good is routine, Excellent strong, Best superior feasible choice, Great reversal, Brilliant exceptional comeback or sacrifice. Inaccuracy minor, Mistake substantial, Blunder severe avoidable error, Miss clear unused opportunity, Book standard preparation. Death or damage alone is not an error. Probable hits and possible lunges are uncertain. Reference knowledge is not an event. Never assume opponent damage or unused resources.\nGitHub review guidance:\n"+knowledge+"\nPersonal preferences:\n"+profile+"\nWrite explanation in "+language+" only. Use 3–6 words in spaced languages or a similarly short phrase in Japanese. Return empty explanation for none. Do not copy unrelated examples.");
            messages.add(msg); JsonObject event = new JsonObject(); event.addProperty("role", "user");
            StringBuilder menu=new StringBuilder(); JsonArray ids=new JsonArray();
            selectedOptions.forEach((id,pair)->{ids.add(id); menu.append(id).append(": ").append(pair[0]).append(" - ").append(pair[1]).append("\n");});
            event.addProperty("content", "Observed:\n"+review.telemetry()+"\nReference only:\n"+KnowledgeIndex.relevant(review)+"\nChoose one ID:\n"+menu); messages.add(event); body.add("messages",messages);
            JsonObject format=JsonParser.parseString("""
                {"type":"json_schema","json_schema":{"name":"pvp_choice","strict":true,"schema":{"type":"object","properties":{"choice":{"type":"string"},"explanation":{"type":"string"}},"required":["choice","explanation"],"additionalProperties":false}}}
                """).getAsJsonObject();
            format.getAsJsonObject("json_schema").getAsJsonObject("schema").getAsJsonObject("properties").getAsJsonObject("choice").add("enum",ids); body.add("response_format",format);
            AiChessRatings.LOGGER.info("AI evidence options: {}",menu.toString().replace('\n',';'));
            try { return HTTP.send(HttpRequest.newBuilder(ENDPOINT).timeout(Duration.ofMillis(ManagedAi.budgetMs())).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(), HttpResponse.BodyHandlers.ofString()); }
            catch (Exception e) { throw new CompletionException(e); }
            });
            retryAt=now+6_000_000_000L;
        }
    }
    private static boolean eligible(String rating, CombatTelemetry.Candidate c) {
        boolean mobility=c.telemetry().contains("Possible spear lunge");
        if(mobility && c.endHealth()>0 && java.util.Set.of("Good","Excellent","Best","Great","Inaccuracy","Mistake","Miss").contains(rating)) return true;
        return switch(rating) {
            case "Brilliant" -> c.startHealth()>0 && c.startHealth()<=6 && c.endHealth()>0 && c.hits()>=4 && c.combo()>=4 && c.damage()==0;
            case "Great" -> c.startHealth()>0 && c.startHealth()<=8 && c.endHealth()>0 && c.hits()>=3 && (c.combo()>=3 || c.crits()>=3) && c.damage()<=2;
            case "Best" -> c.endHealth()>0 && ((c.hits()>=3 && c.combo()>=3 && c.damage()==0) || (c.startHealth()>0 && c.startHealth()<=6 && c.endHealth()-c.startHealth()>=4));
            case "Excellent" -> c.hits()>=3 && (c.combo()>=3 || c.crits()>=3) && c.damage()==0;
            case "Good" -> c.endHealth()>0 && c.hits()>0 && c.damage()<4 && c.incoming()<2 && !(c.endHealth()<=6 && (c.enemyEnd().equals("High") || c.enemyEnd().equals("Moderate")) && c.damage()>0);
            case "Blunder" -> (c.endHealth()<=0 && c.damage()>0) || (c.endHealth()<=4 && c.damage()>=4) || (c.damage()>=8 && c.incoming()>=2) || (c.startHealth()<=6 && c.startHealth()>0 && c.damage()>=2 && c.endHealth()<=2 && c.attacks()>0);
            case "Mistake" -> c.damage()>=3 && (c.attacks()>0 || c.incoming()>=2);
            case "Inaccuracy" -> c.endHealth()>0 && c.damage()<6 && c.incoming()<3 && (c.attacks()>=2 || c.damage()>0);
            case "Miss" -> c.attacks()>=2 && c.hits()==0; // AI must establish a clear feasible opportunity.
            case "Book" -> c.telemetry().contains("Local item use changed") && c.attacks()==0;
            default -> true;
        };
    }
    private static java.util.Map<String,String[]> choices(CombatTelemetry.Candidate c) {
        var out=new java.util.LinkedHashMap<String,String[]>(); out.put("none",new String[]{"none","Insufficient evidence"});
        boolean alive=c.endHealth()>0;
        String t=c.telemetry();
        if(alive && t.contains("Preparation: golden apple")) out.put("c"+out.size(),new String[]{"Book","Golden apple before combat"});
        if(alive && t.contains("Preparation: potion")) out.put("c"+out.size(),new String[]{"Book","Standard pre-fight potion preparation"});
        if(alive && t.contains("Low health pressure: target totem")) {
            out.put("c"+out.size(),new String[]{"Excellent","Totem popped during low-health pressure"});
            if(c.startHealth()<=8 && c.hits()>=3 && c.damage()<=2) out.put("c"+out.size(),new String[]{"Great","Low-health pressure, sustained probable hits"});
        }
        if(alive && c.hits()>0) addOptions(out,c,"Probable hits with limited health loss","Good");
        if(alive && c.combo()>=3 && c.hits()>=3) {
            addOptions(out,c,"Sustained combo without recorded damage","Excellent");
            if(c.incoming()==0) addOptions(out,c,"Combo without observed health losses","Best");
            addOptions(out,c,"Low-health combo limited incoming damage","Great");
            // No comeback outcome is established by a combo alone.
        }
        if(alive && c.crits()>=3 && c.hits()>=3) addOptions(out,c,"Possible crit chain without damage","Excellent");
        if(alive && t.contains("Possible spear lunge")) addOptions(out,c,"Possible spear lunge closed distance","Good");
        if(alive && c.endHealth()>c.startHealth() && (c.attacks()>0 || c.incoming()>0)) {
            addOptions(out,c,"Recovered health during combat window","Good");
            if(c.startHealth()<=6 && c.endHealth()-c.startHealth()>=4) addOptions(out,c,"Recovered substantially from low health","Best");
        }
        if(c.attacks()>=2 && c.hits()==0) addOptions(out,c,"Repeated swings without confirmed hits","Inaccuracy");
        if(c.damage()>0 && c.attacks()>0) {
            if(c.damage()<3) addOptions(out,c,"Minor health loss during attacks","Inaccuracy");
            addOptions(out,c,"Substantial health loss during attacks","Mistake");
            if(c.endHealth()<=4 && c.damage()>=4) addOptions(out,c,"Attack window ended critically low","Blunder");
        }
        if(c.incoming()>=2 && c.damage()>=3) addOptions(out,c,"Repeated damage depleted health","Mistake");
        if(!alive && c.damage()>0 && c.attacks()>0) addOptions(out,c,"Fatal damage during attack window","Blunder");
        return out;
    }
    private static void addOptions(java.util.Map<String,String[]> out, CombatTelemetry.Candidate c,String phrase,String... ratings) {
        for(String rating:ratings) if(eligible(rating,c) || (rating.equals("Good") && (phrase.equals("Recovered health during combat window") || phrase.equals("Food resources recovered"))) || (rating.equals("Book") && phrase.equals("Food resources recovered"))) out.put("c"+out.size(),new String[]{rating,phrase});
    }
    private static LocalVisionRuntime.Observation reject(String reason) { DevLogSync.record("reject "+reason); AiChessRatings.LOGGER.info("AI rejection: {}",reason); return null; }
    private static LocalVisionRuntime.Observation parse(HttpResponse<String> response) {
        if(response.statusCode()!=200) return reject("http status");
        var choice=JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonArray("choices").get(0).getAsJsonObject();
        String raw=choice.getAsJsonObject("message").get("content").getAsString().trim();
        AiChessRatings.LOGGER.info("AI raw response: {}",raw);
        if(!"stop".equals(choice.get("finish_reason").getAsString())) return reject("finish reason not stop");
        var obj=JsonParser.parseString(raw).getAsJsonObject();
        if(obj.size()!=2 || !obj.has("choice") || !obj.has("explanation")) return reject("invalid fields");
        String[] selected=options.get(obj.get("choice").getAsString());
        if(candidate==null || selected==null) return reject("unknown choice");
        String explanation=obj.get("explanation").getAsString().strip();
        if(!selected[0].equals("none")) {
            if(explanation.isBlank() || explanation.length()>60 || explanation.contains("\n")) return reject("invalid explanation length");
            if(language.equalsIgnoreCase("Japanese") || language.equals("日本語")) {
                if(!explanation.matches("(?s).*[\\p{IsHiragana}\\p{IsKatakana}].*")) return reject("Japanese language mismatch");
            } else if(language.equalsIgnoreCase("English")) {
                int words=explanation.split("\\s+").length;
                if(words<3 || words>6 || !explanation.matches("[A-Za-z0-9 ,.!'’-]+")) return reject("English word count or character mismatch");
            }
        }
        return new LocalVisionRuntime.Observation(selected[0],selected[0].equals("none")?"":explanation,"none");
    }
}
