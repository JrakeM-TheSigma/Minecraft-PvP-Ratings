package name.modid.client.combat;

import java.util.ArrayDeque;
import java.util.Locale;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.effect.MobEffects;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;

/** Local-only, bounded event history. All access on the client thread. */
public final class CombatTelemetry {
    private record Event(long time, String text) {}
    private static final ArrayDeque<Event> events = new ArrayDeque<>();
    private static long lastCombat, lastSample;
    private static String lastItem = "";
    private static float lastHealth = -1;
    private static Object world;
    private record Attempt(long time, float cooldown, boolean ambiguous, boolean airborne, boolean sword) {}
    private record Chain(long time, int count) {}
    private static final Map<Integer, Chain> chains = new HashMap<>();
    private static float lastAbsorption = -1;
    private static String charge(float value) {
        return Math.round(value * 100) + "% charged";
    }
    private static final Map<Integer, Attempt> attempts = new HashMap<>();
    record Candidate(String telemetry, long created, int hits, int combo, int crits, int attacks, float damage, float startHealth, float endHealth, String enemyStart, String enemyEnd, int incoming) {}
    private static int hits, combo, crits, attacks, incoming;
    private static int focus=-1;
    private static boolean mixedTargets;
    private static String enemyStart="Unknown", enemyEnd="Unknown";
    private static float damage, startHealth=-1;
    private static long lastReview;
    private static boolean dirty;
    private static String lastUse="none", lastEffects="";
    private static boolean lastSwing;
    private static String preparation="";
    private static long preparationAt;
    private static String pendingUse="";
    private static long useEndedAt;
    private static float useStartHealth,useStartAbsorption,useStartSaturation;
    private static String useStartEffects="";
    private static boolean lowTotem;
    private static long lastMobility;
    private static double prevX,prevZ,prevDistance=-1;
    private static int prevTarget=-1;
    private static boolean positionReady;
    private static int lastHunger=-1;
    private static float lastSaturation=-1;
    private static final ArrayDeque<Candidate> reviews = new ArrayDeque<>();
    static Candidate pollReview() { return reviews.pollFirst(); }

    private record Opponent(String held, String offhand, String use, String effects, String health, int hurt) {}
    private static final Map<Integer, Opponent> opponents = new HashMap<>();
    private static final Map<Integer, Long> targets = new HashMap<>();
    public static void totem(Player p) {
        var client = Minecraft.getInstance();
        if (client.player != null && p != client.player && targets.containsKey(p.getId())) {
            add("Opponent #" + p.getId() + " totem popped (server event; attacker unknown)"); dirty=true;
            if(client.player.getHealth()<=6 && System.currentTimeMillis()-targets.get(p.getId())<=1500) lowTotem=true;
        }
    }
    private static final Map<Integer, HealthEvidence> healthEvidence = new HashMap<>();
    private static final class HealthEvidence {
        java.util.UUID uuid;
        float previous = Float.NaN;
        int hurt, unchangedHurts;
        boolean changed;
    }
    private static String healthBand(Player p) {
        HealthEvidence e = healthEvidence.computeIfAbsent(p.getId(), id -> new HealthEvidence());
        if (!p.getUUID().equals(e.uuid)) {
            e = new HealthEvidence(); e.uuid = p.getUUID(); healthEvidence.put(p.getId(), e);
        }
        float h = p.getHealth(), max = p.getMaxHealth();
        boolean valid = Float.isFinite(h) && Float.isFinite(max) && max > 0 && h >= 0 && h <= max;
        if (valid && Float.isFinite(e.previous) && h != e.previous) { e.changed=true; e.unchangedHurts=0; }
        else if (p.hurtTime > e.hurt) e.unchangedHurts++;
        e.previous=valid?h:Float.NaN; e.hurt=p.hurtTime;
        // Client scoreboard criteria may be transmitted as dummy; accept explicit heart rendering too.
        var board = p.level().getScoreboard();
        var objective = board.getDisplayObjective(net.minecraft.world.scores.DisplaySlot.BELOW_NAME);
        if (objective != null && (objective.getCriteria() == net.minecraft.world.scores.criteria.ObjectiveCriteria.HEALTH || objective.getRenderType() == net.minecraft.world.scores.criteria.ObjectiveCriteria.RenderType.HEARTS)) {
            var score = board.getPlayerScoreInfo(p, objective);
            if (score != null && Float.isFinite(max) && max > 0 && score.value() >= 0 && score.value() <= max) {
                if (valid && e.changed && Math.abs(h-score.value())>1) return "Unknown";
                return band(score.value(), max);
            }
        }
        if (!valid || !e.changed || e.unchangedHurts >= 2) return "Unknown";
        return band(h,max);
    }
    private static String band(float h,float max) {
        float ratio=h/max;
        return ratio < .25f ? "Really low" : ratio < .5f ? "Low" : ratio < .75f ? "Moderate" : "High";
    }
    private static void sampleOpponents(Minecraft client, long now) {
        targets.entrySet().removeIf(e -> now - e.getValue() > 15000);
        opponents.keySet().retainAll(targets.keySet());
        healthEvidence.keySet().retainAll(targets.keySet());
        if (client.level == null) return;
        for (Player p : client.level.players()) {
            if (p == client.player || !targets.containsKey(p.getId()) || p.distanceToSqr(client.player) > 1024 || p.isInvisibleTo(client.player)) continue;
            String held = p.getMainHandItem().getItem().toString(), off = p.getOffhandItem().getItem().toString();
            String use = "none";
            if (p.isUsingItem()) {
                var stack = p.getUseItem();
                use = stack.getItem().toString();
                var potion = stack.get(DataComponents.POTION_CONTENTS);
                if (potion != null && (potion.is(Potions.TURTLE_MASTER) || potion.is(Potions.LONG_TURTLE_MASTER) || potion.is(Potions.STRONG_TURTLE_MASTER))) use = "Turtle Master (using, not necessarily finished)";
            }
            String effects = p.hasEffect(MobEffects.RESISTANCE) && p.hasEffect(MobEffects.SLOWNESS) ? "resistance+slowness (possible Turtle Master)" : "unknown/other";
            var next = new Opponent(held, off, use, effects, healthBand(p), p.hurtTime);
            var prev = opponents.put(p.getId(), next);
            if(p.getId()==focus) { enemyEnd=next.health(); if (enemyEnd.equals("Unknown")) enemyStart="Unknown"; }
            String prefix = "Opponent #" + p.getId() + " ";
            if (prev == null || !held.equals(prev.held()) || !off.equals(prev.offhand())) add(prefix + "held=" + held + " offhand=" + off);
            if (!use.equals("none") && (prev == null || !use.equals(prev.use()))) add(prefix + "using " + use);
            if (!effects.equals("unknown/other") && (prev == null || !effects.equals(prev.effects()))) add(prefix + effects);
            if (prev != null && !next.health().equals(prev.health())) add(prefix + "health evidence band (provisional): " + next.health());
            if (prev != null && next.hurt() > prev.hurt()) {
                add(prefix + "hurt animation; source unknown");
                Attempt attempt = attempts.remove(p.getId());
                if (attempt != null && now - attempt.time() <= 1000) {
                    Chain prior = chains.get(p.getId());
                    int count = !attempt.ambiguous() && attempt.sword() ? (prior != null && now - prior.time() <= 1800 ? prior.count() + 1 : 1) : 0;
                    if (count > 0) chains.put(p.getId(), new Chain(now, count)); else chains.remove(p.getId());
                    if (!attempt.ambiguous()) { hits++; combo=Math.max(combo,count); if(attempt.airborne() && attempt.cooldown()>=0.9f) crits++; else crits=0; }
                    var local = client.player;
                    String observation = "Local " + (attempt.sword() ? "sword" : "weapon") + " attack: " + charge(attempt.cooldown()) + "; opponent hurt afterward, source unconfirmed. "
                        + (attempt.ambiguous() ? "Multiple attempts; attribution ambiguous. " : "")
                        + (count >= 2 ? "Possible combo: " + count + " attack/hurt pairs without observed local damage. " : "")
                        + (attempt.airborne() ? "Airborne attack; critical hit unconfirmed. " : "")
                        + String.format(Locale.ROOT, "Local HP %.1f/%.1f, absorption %.1f, hunger %d, saturation %.1f. Distance %.1f blocks at observation.", local.getHealth(), local.getMaxHealth(), local.getAbsorptionAmount(), local.getFoodData().getFoodLevel(), local.getFoodData().getSaturationLevel(), Math.sqrt(p.distanceToSqr(local)));
                    add(observation); dirty=true;
                }
            }
        }
    }
    static void initialize() {
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (player == Minecraft.getInstance().player && entity instanceof Player) {
                lastCombat = System.currentTimeMillis(); dirty=true; attacks++;
                targets.put(entity.getId(), lastCombat);
                Attempt previous = attempts.get(entity.getId());
                attempts.put(entity.getId(), new Attempt(lastCombat, player.getAttackStrengthScale(0), previous != null && lastCombat - previous.time() <= 1000, !player.onGround() && player.getDeltaMovement().y < 0 && !player.isSprinting(), player.getMainHandItem().getItem().toString().endsWith("_sword")));
                Player target = (Player) entity;
                if(focus==-1) { focus=target.getId(); enemyStart=healthBand(target); enemyEnd=enemyStart; }
                else if(focus!=target.getId()) mixedTargets=true;
                opponents.putIfAbsent(target.getId(), new Opponent(target.getMainHandItem().getItem().toString(), target.getOffhandItem().getItem().toString(), "none", "unknown/other", "Unknown", target.hurtTime));
                add("Local attack attempt against opponent #" + entity.getId() + "; held=" + player.getMainHandItem().getItem() + "; " + charge(player.getAttackStrengthScale(0)));
            }
            return InteractionResult.PASS;
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.level != world || client.player == null) {
                preparation=""; preparationAt=0; pendingUse=""; useEndedAt=0; lowTotem=false; events.clear(); healthEvidence.clear(); opponents.clear(); targets.clear(); attempts.clear(); chains.clear(); lastAbsorption = -1; reviews.clear(); world = client.level; lastCombat = 0; lastSample = 0; lastItem = ""; lastHealth = -1; lastReview=0; dirty=false; lastUse="none"; lastEffects=""; lastSwing=false; positionReady=false; prevTarget=-1; prevDistance=-1; lastMobility=0; lastHunger=-1; lastSaturation=-1; hits=combo=crits=attacks=0; damage=0; startHealth=-1; focus=-1; mixedTargets=false; enemyStart=enemyEnd="Unknown"; incoming=0;
            }
            if (client.player == null) return;
            var p = client.player;
            long now = System.currentTimeMillis();
            if(startHealth<0) startHealth=p.getHealth();
            if(lastHealth>=0) damage+=Math.max(0,lastHealth-p.getHealth());
            if(lastAbsorption>=0) damage+=Math.max(0,lastAbsorption-p.getAbsorptionAmount());
            String item = p.getMainHandItem().getItem().toString();
            if (!item.equals(lastItem)) { if(now-lastCombat<5000 && lastCombat>0) dirty=true; add("Local held item changed: " + item); lastItem = item; }
            if (lastHealth >= 0 && p.getHealth() < lastHealth) { lastCombat = now; dirty=true; incoming++; add("Local health decreased: " + lastHealth + " -> " + p.getHealth()); }
            if ((lastHealth >= 0 && p.getHealth() < lastHealth) || (lastAbsorption >= 0 && p.getAbsorptionAmount() < lastAbsorption)) { chains.clear(); crits=0; }
            if (lastAbsorption >= 0 && p.getAbsorptionAmount()!=lastAbsorption) { add("Local absorption changed: "+lastAbsorption+" -> "+p.getAbsorptionAmount()); dirty=true; }
            if (lastHealth>=0 && p.getHealth()>lastHealth) { add("Local health recovered: "+lastHealth+" -> "+p.getHealth()); dirty=true; }
            String use=p.isUsingItem()?p.getUseItem().getItem().toString():"none";
            if(p.isUsingItem()) { var potion=p.getUseItem().get(DataComponents.POTION_CONTENTS); if(potion!=null) use += " potion="+potion; }
            if(!use.equals(lastUse)) {
                if(lastUse.equals("none") && !use.equals("none")) { pendingUse=use; useEndedAt=0; useStartHealth=p.getHealth(); useStartAbsorption=p.getAbsorptionAmount(); useStartSaturation=p.getFoodData().getSaturationLevel(); useStartEffects=lastEffects; }
                if(use.equals("none") && !pendingUse.isEmpty()) useEndedAt=now;
                if(use.equals("none") && (lastUse.contains("golden_apple") || lastUse.startsWith("minecraft:potion") || lastUse.startsWith("potion")) && now-lastCombat>10000) { preparation=lastUse.contains("golden_apple")?"golden apple":"potion"; preparationAt=now; }
 add("Local item use changed: "+lastUse+" -> "+use+" (completion not confirmed)"); lastUse=use; dirty=true; }
            String effects=p.getActiveEffects().stream().map(e->e.getEffect().getRegisteredName()+" level "+(e.getAmplifier()+1)).sorted().collect(java.util.stream.Collectors.joining(", "));
            boolean effectsChanged=!effects.equals(lastEffects);
            if(useEndedAt>0 && now-useEndedAt>=500 && !pendingUse.isEmpty()) {
                boolean benefit=p.getHealth()>useStartHealth || p.getAbsorptionAmount()>useStartAbsorption || p.getFoodData().getSaturationLevel()>useStartSaturation || !effects.equals(useStartEffects);
                if(benefit) add("Completed item use: "+pendingUse+"; HP "+useStartHealth+" -> "+p.getHealth()+"; absorption "+useStartAbsorption+" -> "+p.getAbsorptionAmount()+"; saturation "+useStartSaturation+" -> "+p.getFoodData().getSaturationLevel()+"; effects "+effects+"; benefit observed, attribution uncertain");
                pendingUse=""; useEndedAt=0;
            }
            if(effectsChanged) { add("Local active effects changed: "+effects); lastEffects=effects; dirty=true; }
            if(!preparation.isEmpty() && now-preparationAt<=1500 && (effectsChanged || p.getAbsorptionAmount()>lastAbsorption || p.getFoodData().getSaturationLevel()>lastSaturation)) { add("Preparation: "+preparation+" (use ended and benefit observed)"); preparation=""; dirty=true; }
            if(now-preparationAt>1500) preparation="";
            int hunger=p.getFoodData().getFoodLevel(); float saturation=p.getFoodData().getSaturationLevel();
            if(lastHunger>=0 && (hunger>lastHunger || saturation>lastSaturation)) {add("Local food recovery: hunger "+hunger+", saturation "+saturation);dirty=true;}
            // Client-observed movement proxy, not proof of enchantment activation.
            Player nearby=null; double nearest=144;
            if(client.level!=null) for(Player other:client.level.players()) {
                if(other==p || !other.isAlive() || other.isSpectator() || other.isInvisibleTo(p)) continue;
                double d=other.distanceToSqr(p); if(d<nearest) {nearest=d; nearby=other;}
            }
            double moved=positionReady?Math.hypot(p.getX()-prevX,p.getZ()-prevZ):0;
            double distance=nearby==null?-1:Math.sqrt(nearest);
            boolean same=nearby!=null && nearby.getId()==prevTarget && prevDistance>=0;
            double closing=same?prevDistance-distance:0;
            if(positionReady && now-lastMobility>=650 && item.endsWith("_spear") && moved>=0.65 && moved<5 && (p.swinging || now-lastCombat<1000) && same && closing>0.15) {
                add(String.format(Locale.ROOT,"Possible spear lunge: rapid movement %.2f blocks/tick, gap %.1f to %.1f, hunger %d to %d, saturation %.1f to %.1f; activation unconfirmed",moved,prevDistance,distance,lastHunger,hunger,lastSaturation,saturation));
                dirty=true; lastMobility=now; lastCombat=now;
            }
            prevX=p.getX();prevZ=p.getZ();positionReady=true;prevTarget=nearby==null?-1:nearby.getId();prevDistance=distance;
            lastHunger=hunger;lastSaturation=saturation;
            if(p.swinging && !lastSwing && !p.isUsingItem()) {add("Local swing observed; target and hit not established");dirty=true;lastCombat=now;}
            lastSwing=p.swinging;
            lastAbsorption = p.getAbsorptionAmount();
            lastHealth = p.getHealth();
            chains.entrySet().removeIf(e -> now - e.getValue().time() > 1800);
            if (now - lastSample >= 1000) {
                lastSample = now;
                add(String.format(Locale.ROOT, "Local HP %.1f/%.1f absorption %.1f hunger %d saturation %.1f offhand %s sprint %s crouch %s ground %s yaw %.0f pitch %.0f", p.getHealth(), p.getMaxHealth(), p.getAbsorptionAmount(), p.getFoodData().getFoodLevel(), p.getFoodData().getSaturationLevel(), p.getOffhandItem().getItem(), p.isSprinting(), p.isCrouching(), p.onGround(), p.getYRot(), p.getXRot()));
            }
            attempts.entrySet().removeIf(e -> now - e.getValue().time() > 1000);
            sampleOpponents(client, now);
            prune(now);
            if(dirty && (now-lastReview>=3000 || p.getHealth()<=0)) {
                boolean swordOnly = p.getMainHandItem().getItem().toString().endsWith("_sword") && p.getInventory().getContainerSize()>0;
                for(int i=0;i<p.getInventory().getContainerSize();i++) {
                    var stack=p.getInventory().getItem(i);
                    String name=stack.getItem().toString();
                    if(!stack.isEmpty() && !name.endsWith("_sword") && !name.matches(".*_(helmet|chestplate|leggings|boots)$")) swordOnly=false;
                }
                if(!p.getOffhandItem().isEmpty()) swordOnly=false;
                StringBuilder b=new StringBuilder(swordOnly?"Observed inventory: sword and armor only. Other resources not observed.\n":"Observed inventory: mixed or unknown.\n");
                var recent=new ArrayDeque<String>();
                for(Event e:events) if(e.time()>lastReview && now-e.time()<=5000 && !e.text().startsWith("Local HP") ) {
                    String line=e.text().replaceAll("#\\d+", "").replace("minecraft:", "").replaceAll("(?<=\\d)\\.(\\d{1,2})\\d+", ".$1");
                    if(line.length()>240) line=line.substring(0,240);
                    recent.add(line); while(recent.size()>8) recent.removeFirst();
                }
                for(String line:recent) b.append(line).append('\n');
                b.append(String.format(Locale.ROOT,"Local health %.1f; absorption %.1f; hunger %d; saturation %.1f; active effects: %s",p.getHealth(),p.getAbsorptionAmount(),hunger,saturation,effects.isBlank()?"none":effects));
                if(lowTotem) b.append("\nLow health pressure: target totem popped after recent local attack; attribution uncertain.\n"); lowTotem=false;
                String observation=String.format(Locale.ROOT,"Window: attempts %d, probable hits %d, longest combo %d, possible falling crit chain %d, local damage received %.1f, starting HP %.1f, ending HP %.1f. Incoming health loss events %d. Outgoing damage unknown.\n",attacks,hits,combo,crits,damage,startHealth,p.getHealth(),incoming)+"Opponent health bands (provisional, unknown if unreliable): "+(mixedTargets?"Unknown (multiple targets)":enemyStart+" -> "+enemyEnd)+".\n"+b;
                reviews.addLast(new Candidate(observation,now,hits,combo,crits,attacks,damage,startHealth,p.getHealth(),mixedTargets?"Unknown":enemyStart,mixedTargets?"Unknown":enemyEnd,incoming)); while(reviews.size()>12) reviews.removeFirst(); lastReview=now; dirty=false; hits=combo=crits=attacks=0; damage=0; startHealth=p.getHealth(); incoming=0; focus=-1; mixedTargets=false; enemyStart=enemyEnd="Unknown";
            }
        });
    }
    private static void add(String text) {
        // Independent action candidates are captured immediately, outside trade windows.
        if(text.startsWith("Preparation:") || text.startsWith("Possible spear lunge:") || text.startsWith("Completed item use:")) {
            var p=Minecraft.getInstance().player;
            if(p!=null && lastHealth>=0) {
                long now=System.currentTimeMillis();
                reviews.addLast(new Candidate("Independent action: "+text+"\nLocal HP "+p.getHealth()+"; recent combat "+(now-lastCombat<10000),now,0,0,0,0,0,lastHealth,p.getHealth(),"Unknown","Unknown",0));
                while(reviews.size()>12) reviews.removeFirst();
            }
        }
        events.addLast(new Event(System.currentTimeMillis(), text)); prune(System.currentTimeMillis()); }
    private static void prune(long now) { while (!events.isEmpty() && (events.size() > 100 || now - events.peekFirst().time() > 15000)) events.removeFirst(); }
    static String snapshot() {
        long now = System.currentTimeMillis();
        if (lastCombat == 0 || now - lastCombat > 3000) return null;
        prune(now);
        StringBuilder b = new StringBuilder("Combat timeline; opponent hints unverified; attacks not confirmed hits.\n");
        for (Event e : events) if (now - e.time() <= 15000) b.append(e.time()-now).append("ms ").append(e.text()).append('\n');
        return b.length() > 1400 ? "Combat timeline (recent):\n" + b.substring(b.indexOf("\n", b.length()-1400)+1) : b.toString();
    }
}
