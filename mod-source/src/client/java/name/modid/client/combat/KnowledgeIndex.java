package name.modid.client.combat;
import com.google.gson.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import net.fabricmc.loader.api.FabricLoader;
import name.modid.AiChessRatings;
final class KnowledgeIndex {
    private static final String ROOT="https://raw.githubusercontent.com/JrakeM-TheSigma/Minecraft-PvP-Ratings/main/";
    private static final Path CACHE=FabricLoader.getInstance().getConfigDir().resolve("ai-chess-ratings/knowledge");
    private static final HttpClient HTTP=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private record Fact(String id,String text,String group, String searchable) {}
    private static volatile List<Fact> facts=List.of();
    static JsonObject read(String path) throws Exception {
        Path file=CACHE.resolve(path).normalize();
        if(!file.startsWith(CACHE.normalize()) || !path.matches("[a-zA-Z0-9_./-]+\\.json")) throw new IllegalArgumentException("Invalid knowledge path");
        try {
            var res=HTTP.send(HttpRequest.newBuilder(URI.create(ROOT+path)).timeout(Duration.ofSeconds(8)).build(),HttpResponse.BodyHandlers.ofString());
            if(res.statusCode()==200 && res.body().length()<200000) {
                var obj=JsonParser.parseString(res.body()).getAsJsonObject();
                Files.createDirectories(file.getParent()); Files.writeString(file,res.body()); return obj;
            }
        } catch(Exception ignored) {}
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }
    static void load() {
        var list=new ArrayList<Fact>();
        try {
            var manifest=read("manifest.json");
            for(var item:manifest.getAsJsonArray("knowledge")) {
                String path=item.getAsString();
                try {
                    var obj=read(path); int before=list.size();
                    for(var field:obj.entrySet()) {
                        if(field.getValue().isJsonArray()) {
                            int i=0; for(var element:field.getValue().getAsJsonArray()) {
                                if(element.isJsonObject() || element.isJsonPrimitive()) index(list,path,field.getKey()+"_"+(i++),element);
                            }
                        } else if(field.getValue().isJsonObject()) {
                            for(var entry:field.getValue().getAsJsonObject().entrySet()) index(list,path,entry.getKey(),entry.getValue());
                        } else if(field.getValue().isJsonPrimitive()) index(list,path,field.getKey(),field.getValue());
                    }
                    AiChessRatings.LOGGER.info("Knowledge file {}: {} entries",path,list.size()-before);
                } catch(Exception ex) { AiChessRatings.LOGGER.info("Knowledge unavailable: {}",path); }
            }
            facts=List.copyOf(list); AiChessRatings.LOGGER.info("Minecraft knowledge loaded: {} facts",facts.size());
        } catch(Exception e) { AiChessRatings.LOGGER.info("Knowledge index unavailable: {}",e.toString()); }
    }
    private static void index(List<Fact> list,String path,String key,JsonElement e) {
        String id=key; String value;
        if(e.isJsonObject()) {
            var o=e.getAsJsonObject(); if(o.has("id") && o.get("id").isJsonPrimitive()) id=o.get("id").getAsString();
            var parts=new ArrayList<String>();
            for(var field:o.entrySet()) if(!Set.of("id","tags").contains(field.getKey())) parts.add(field.getKey()+": "+(field.getValue().isJsonPrimitive()?field.getValue().getAsString():field.getValue().toString()));
            value=String.join("; ",parts);
        } else value=e.isJsonPrimitive()?e.getAsString():e.toString();
        if(!value.isBlank()) list.add(new Fact(path+":"+id,value,path,id+" "+e.toString()));
    }
    private static Set<String> words(String s) { return new HashSet<>(Arrays.asList(s.toLowerCase(Locale.ROOT).split("[^a-z0-9]+"))); }
    private record Action(String name, String pattern, String keywords) {}
    private static final List<Action> ACTIONS=List.of(
        new Action("pre-gap", "Preparation: golden apple", "pregap golden apple preparation pre fight book"),
        new Action("pre-potion", "Preparation: potion", "prepot potion preparation pre fight book"),
        new Action("low-health-totem", "Low health pressure:", "totem reversal low health aggression risk reward"),
        new Action("totem", "totem popped", "totem pressure finish"),
        new Action("lunge", "Possible spear lunge:", "spear lunge pursuit hunger saturation"),
        new Action("recovery", "Local health recovered:", "healing recovery instant health lifesaving"),
        new Action("food", "Local food recovery:", "food saturation recovery"),
        new Action("item-use", "Local item use changed:", "item use potion healing preparation shield food"),
        new Action("effects", "Local active effects changed:", "potion effects duration timing"),
        new Action("weapon-switch", "Local held item changed:", "weapon swap timing technique"),
        new Action("damage", "Local health decreased:", "damage defense overcommitment healing mistakes"));
    static String relevant(CombatTelemetry.Candidate c) {
        String telemetry=c.telemetry();
        var active=new LinkedHashMap<String,Set<String>>();
        for(var a:ACTIONS) if(telemetry.contains(a.pattern())) active.put(a.name(),words(a.keywords()));
        if(c.endHealth()<=0) active.put("death",words("blunder fatal death severe mistake"));
        if(c.attacks()>0 && c.startHealth()>0 && c.startHealth()<=6) active.put("low-health-combat",words("low health aggression risk reward reversal"));
        if(c.combo()>=3) active.put("combo",words("combo chain spacing reset"));
        if(c.crits()>=2) active.put("crit",words("critical crit timing falling"));
        if(c.attacks()>0 && c.hits()==0) active.put("unconfirmed-attacks",words("missed attacks timing charge evidence"));
        if(c.hits()>0) active.put("hits",words("attack timing hit spacing"));
        if(c.attacks()>0 && !c.enemyStart().startsWith("Unknown") && !c.enemyEnd().startsWith("Unknown")) active.put("trade",words("health trade exchange"));
        var snapshot=facts;
        var selected=new LinkedHashSet<Fact>();
        StringBuilder b=new StringBuilder();
        // One best matching entry per observed action before allocating additional space.
        for(var action:active.entrySet()) {
            var ranked=new ArrayList<>(snapshot);
            ranked.sort(Comparator.comparingInt((Fact f)->actionScore(f,action.getValue())).reversed());
            for(var f:ranked) {
                if(actionScore(f,action.getValue())<4 || selected.contains(f) || selected.size()>=6 || b.length()+f.text.length()+2>1200) continue;
                if(telemetry.contains("sword and armor only") && f.text.toLowerCase(Locale.ROOT).matches("(?s).*(potion|totem|golden apple|shield|mace|spear|anchor|crystal).*")) continue;
                selected.add(f); b.append(f.text).append('\n'); break;
            }
        }
        DevLogSync.detail("knowledge",selected.stream().map(Fact::id).toList().toString());
        DevLogSync.record("actions="+String.join(",",active.keySet())+" facts="+selected.size());
        AiChessRatings.LOGGER.info("Action retrieval {}: {} chars; selected {}",active.keySet(),b.length(),selected.stream().map(Fact::id).toList());
        return b.toString();
    }
    private static int actionScore(Fact f,Set<String> q) {
        var all=words(f.searchable); var ids=words(f.id); int score=0;
        for(String word:q) if(word.length()>2) {
            if(all.contains(word)) score+=2;
            if(ids.contains(word)) score+=4;
        }
        return score;
    }
}
