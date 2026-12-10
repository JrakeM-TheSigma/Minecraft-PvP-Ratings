package com.vertexpvp.vertex.core.coach;

import com.vertexpvp.vertex.core.detect.Interaction;
import com.vertexpvp.vertex.core.detect.Observation;
import com.vertexpvp.vertex.core.detect.Technique;
import com.vertexpvp.vertex.core.review.ExchangeReview;
import com.vertexpvp.vertex.core.timeline.FightTimeline;
import com.vertexpvp.vertex.core.trace.CombatEvent;
import com.vertexpvp.vertex.core.trace.DuelTrace;
import com.vertexpvp.vertex.core.trace.ParticipantFrame;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Map.Entry;

public final class PatternMiner {
   static final int ANSWER_TICKS = 10;
   static final double DECISIVE_HP = 3.0;
   private final DuelTrace trace;
   private final List<Interaction> ins;
   private final int me;
   private final int opp;
   private final List<ExchangeReview.Outcome> outcomes;
   private final FightTimeline timeline;
   private final List<Insight> out = new ArrayList<>();

   private PatternMiner(DuelTrace trace, List<Interaction> ins) {
      this.trace = trace;
      this.ins = ins;
      this.me = Math.max(0, trace.recorderIndex());
      this.opp = trace.opponentOf(this.me);
      this.outcomes = ExchangeReview.of(trace, ins, this.me);
      this.timeline = FightTimeline.of(trace);
   }

   public static List<Insight> mine(DuelTrace trace, List<Interaction> interactions) {
      if (!interactions.isEmpty() && !trace.frames().isEmpty()) {
         PatternMiner m = new PatternMiner(trace, interactions);
         m.whiffs();
         m.answered();
         m.countOf(
            Technique.BEATEN_TO_THE_HIT,
            "beaten",
            Insight.Polarity.FIX,
            "You were charged and in reach but they clicked first %d times",
            "Commit as soon as they enter your reach, or hold just outside it and make them walk into your swing."
         );
         m.recharge();
         m.countOf(
            Technique.NO_RESPONSE,
            "no-response",
            Insight.Polarity.FIX,
            "%d times you took their sprint hit and didn't react (no jump reset, no backing off, no hit back)",
            "Answer a sprint hit: jump-reset the first one or two, back off with S, or hit back if you're recharged."
         );
         m.countOf(
            Technique.BAIT,
            "baited",
            Insight.Polarity.FIX,
            m.opp,
            "You walked into their bait %d times: they backed off, you came in, they hit first",
            "When they back off without being hit, don't chase straight in; hold just outside reach or strafe."
         );
         m.lostStart();
         m.decisive();
         m.airAndCrits();
         m.strengths();
         m.habits();
         if (m.axeKit()) {
            m.axe();
         }

         return List.copyOf(m.out);
      } else {
         return List.of();
      }
   }

   private void whiffs() {
      Map<String, List<Observation>> byCause = new LinkedHashMap<>();

      for (Interaction in : this.ins) {
         for (Observation o : in.observations()) {
            if (o.technique() == Technique.WHIFF && o.actor() == this.me) {
               byCause.computeIfAbsent(o.detail().split(":")[0], k -> new ArrayList<>()).add(o);
            }
         }
      }

      Map<String, String> advice = Map.of(
         "baited",
         "Against someone stepping back, swing a beat later: when they stop or come forward.",
         "out of reach",
         "Hold your charge until they're inside about 3 blocks, then swing.",
         "aim off",
         "Track their body before you click; at close range a small turn moves the crosshair a lot."
      );

      for (Entry<String, List<Observation>> e : byCause.entrySet()) {
         if (e.getValue().size() >= 2 && advice.containsKey(e.getKey())) {
            int punished = 0;
            List<Integer> exs = new ArrayList<>();
            List<Integer> ticks = new ArrayList<>();

            for (Observation w : e.getValue()) {
               ticks.add(w.tick());
               Interaction in = this.exchangeAt(w.tick());
               if (in != null) {
                  exs.add(in.index());
                  if (this.punishedAfter(w.tick())) {
                     punished++;
                  }
               }
            }

            String head = String.format(
               "%d of your swings missed (%s)%s", e.getValue().size(), e.getKey(), punished > 0 ? String.format(", and %d were punished", punished) : ""
            );
            this.add(
               "whiff:" + e.getKey(),
               Insight.Polarity.FIX,
               head,
               advice.get(e.getKey()),
               e.getValue().size(),
               this.hpLost(exs),
               exs,
               ticks,
               Map.of("punished", (double)punished)
            );
         }
      }
   }

   private void answered() {
      Map<CombatEvent.HitKind, List<Integer>> byKind = new HashMap<>();
      Map<CombatEvent.HitKind, Integer> total = new HashMap<>();
      List<CombatEvent> hits = this.trace.events().stream().filter(ex -> ex.type() == CombatEvent.Type.HIT).toList();

      for (CombatEvent e : hits) {
         if (e.attacker() == this.me && e.kind() != CombatEvent.HitKind.MOB && e.kind() != CombatEvent.HitKind.UNKNOWN) {
            total.merge(e.kind(), 1, Integer::sum);

            for (CombatEvent h : hits) {
               if (h.attacker() == this.opp && h.tick() > e.tick() && h.tick() - e.tick() <= 10) {
                  byKind.computeIfAbsent(e.kind(), k -> new ArrayList<>()).add(e.tick());
                  break;
               }
            }
         }
      }

      for (Entry<CombatEvent.HitKind, List<Integer>> ex : byKind.entrySet()) {
         int n = ex.getValue().size();
         int of = total.getOrDefault(ex.getKey(), n);
         if (n >= 2) {
            String kind = switch ((CombatEvent.HitKind)ex.getKey()) {
               case CRIT -> "crits";
               case SPRINT_HIT -> "sprint hits";
               case STRONG -> "full hits without sprint";
               case WEAK -> "weak hits";
               default -> "hits";
            };

            String advice = switch ((CombatEvent.HitKind)ex.getKey()) {
               case CRIT -> "A crit leaves them in reach: follow it straight away or step back out of their answer.";
               case STRONG -> "Re-sprint before the hit (W-tap) so it knocks them away instead of leaving them in reach.";
               default -> "After landing, reset your spacing before they can answer.";
            };
            List<Integer> exs = ex.getValue().stream().map(this::exchangeAt).filter(x -> x != null).map(Interaction::index).distinct().toList();
            this.add(
               "answered:" + ex.getKey().name().toLowerCase(),
               Insight.Polarity.FIX,
               String.format("%d of your %d %s were answered by their hit within half a second", n, of, kind),
               advice,
               n,
               this.hpLost(exs),
               exs,
               ex.getValue(),
               Map.of("share", (double)n / (double)of)
            );
         }
      }
   }

   private void recharge() {
      List<Integer> ticks = new ArrayList<>();
      List<Integer> exs = new ArrayList<>();

      for (Interaction in : this.ins) {
         for (Observation o : in.observations()) {
            if (o.actor() == this.me && (o.technique() == Technique.NOT_RECHARGED || o.technique() == Technique.WEAK_HIT)) {
               ticks.add(o.tick());
               exs.add(in.index());
            }
         }
      }

      if (ticks.size() >= 2) {
         this.add(
            "recharge",
            Insight.Polarity.FIX,
            String.format("%d times you were caught or swung before your attack recharged", ticks.size()),
            "After a swing, step out of reach until you're recharged (about 0.6 s), then re-engage.",
            ticks.size(),
            this.hpLost(exs),
            exs.stream().distinct().toList(),
            ticks,
            Map.of()
         );
      }
   }

   private void countOf(Technique t, String kind, Insight.Polarity polarity, String head, String advice) {
      this.countOf(t, kind, polarity, this.me, head, advice);
   }

   private void countOf(Technique t, String kind, Insight.Polarity polarity, int actor, String head, String advice) {
      List<Integer> ticks = new ArrayList<>();
      List<Integer> exs = new ArrayList<>();

      for (Interaction in : this.ins) {
         for (Observation o : in.observations()) {
            if (o.technique() == t && o.actor() == actor) {
               ticks.add(o.tick());
               exs.add(in.index());
            }
         }
      }

      int min = kind.equals("baited") ? 1 : 2;
      if (ticks.size() >= min) {
         this.add(
            kind,
            polarity,
            String.format(head, ticks.size()).replace(" 1 times", " once"),
            advice,
            ticks.size(),
            this.hpLost(exs),
            exs.stream().distinct().toList(),
            ticks,
            Map.of()
         );
      }
   }

   private void lostStart() {
      Map<String, List<Integer>> starts = new LinkedHashMap<>();
      int lost = 0;

      for (ExchangeReview.Outcome o : this.outcomes) {
         if (o.lost()) {
            lost++;
            int t = this.ins.get(o.interaction()).anchorTick();
            String key = "you " + this.timeline.dominant(this.me, t - 20, t).label() + " while they " + this.timeline.dominant(this.opp, t - 20, t).label();
            starts.computeIfAbsent(key, k -> new ArrayList<>()).add(o.interaction());
         }
      }

      int lostCount = lost;
      starts.entrySet()
         .stream()
         .max((a, b) -> a.getValue().size() - b.getValue().size())
         .ifPresent(
            best -> {
               if (((List)best.getValue()).size() >= 2) {
                  List<Integer> ticks = best.getValue().stream().map(i -> this.ins.get(i).anchorTick()).toList();
                  this.add(
                     "lost-start",
                     Insight.Polarity.FIX,
                     String.format("%d of your %d lost exchanges started with %s", best.getValue().size(), lostCount, best.getKey()),
                     "",
                     best.getValue().size(),
                     this.hpLost(best.getValue()),
                     best.getValue(),
                     ticks,
                     Map.of("share", (double)best.getValue().size() / (double)Math.max(1, lostCount))
                  );
               }
            }
         );
   }

   private void decisive() {
      List<ExchangeReview.Outcome> bySwing = new ArrayList<>(this.outcomes);
      bySwing.sort((a, b) -> Double.compare(Math.abs(b.net()), Math.abs(a.net())));
      Set<Integer> chosen = new LinkedHashSet<>();

      for (int i = 0; i < bySwing.size(); i++) {
         ExchangeReview.Outcome o = bySwing.get(i);
         if (Math.abs(o.net()) >= 3.0 || i < 2 && Math.abs(o.net()) >= 1.0) {
            chosen.add(o.interaction());
         }
      }

      double previousLead = 0.0;
      Set<Integer> leadChanges = new HashSet<>();

      for (Interaction in : this.ins) {
         double lead = (double)(this.trace.state(in.endTick(), this.me).health() - this.trace.state(in.endTick(), this.opp).health());
         if (Math.signum(lead) != 0.0 && Math.signum(previousLead) != 0.0 && Math.signum(lead) != Math.signum(previousLead)) {
            leadChanges.add(in.index());
            chosen.add(in.index());
         }

         if (lead != 0.0) {
            previousLead = lead;
         }
      }

      for (int ix : chosen) {
         ExchangeReview.Outcome o = this.outcomes.get(ix);
         Interaction in = this.ins.get(ix);
         String turn = leadChanges.contains(ix) ? (o.net() > 0.0 ? ", taking the lead" : ", losing the lead") : "";
         String head = String.format(
            "Exchange %d at %.1f s swung the fight: dealt %.1f, took %.1f (net %+.1f)%s",
            in.index() + 1,
            (double)in.anchorTick() / 20.0,
            o.dealt(),
            o.taken(),
            o.net(),
            turn
         );
         this.add(
            "decisive",
            Insight.Polarity.TURNING_POINT,
            head,
            "",
            1,
            Math.abs(o.net()),
            List.of(in.index()),
            List.of(in.anchorTick()),
            Map.of("net", o.net(), "lead_change", leadChanges.contains(ix) ? 1.0 : 0.0)
         );
      }
   }

   private void airAndCrits() {
      List<Integer> air = new ArrayList<>();
      List<Integer> crits = new ArrayList<>();

      for (CombatEvent e : this.trace.events()) {
         if (e.type() == CombatEvent.Type.HIT && e.attacker() == this.opp && e.kind() != CombatEvent.HitKind.ARROW) {
            ParticipantFrame mine = this.trace.state(Math.max(0, e.tick() - 1), this.me);
            if (!mine.onGround() && mine.hurtTime() == 0) {
               air.add(e.tick());
            }

            if (e.kind() == CombatEvent.HitKind.CRIT && mine.onGround()) {
               crits.add(e.tick());
            }
         }
      }

      if (air.size() >= 2) {
         List<Integer> exs = this.exchangesOf(air);
         this.add(
            "air",
            Insight.Polarity.FIX,
            String.format("%d of their hits caught you in the air from your own jump", air.size()),
            "Jump only when the crit is sure; against someone holding ground, stay down and sprint-hit as they come.",
            air.size(),
            this.hpLost(exs),
            exs,
            air,
            Map.of()
         );
      }

      if (crits.size() >= 2) {
         List<Integer> exs = this.exchangesOf(crits);
         this.add(
            "crit-against",
            Insight.Polarity.FIX,
            String.format("They crit you %d times while you were on the ground", crits.size()),
            "When they jump at you, don't swing early: sprint-hit them as they land, or back off so the crit falls short.",
            crits.size(),
            this.hpLost(exs),
            exs,
            crits,
            Map.of()
         );
      }
   }

   private void habits() {
      List<CombatEvent> mineHits = this.trace
         .events()
         .stream()
         .filter(e -> e.type() == CombatEvent.Type.HIT && e.attacker() == this.me && e.kind() != CombatEvent.HitKind.ARROW)
         .toList();
      long charged = mineHits.stream().filter(e -> this.trace.state(Math.max(0, e.tick() - 1), this.me).attackStrength() >= 0.9F).count();
      boolean chargeKnown = mineHits.stream().anyMatch(e -> this.trace.state(Math.max(0, e.tick() - 1), this.me).attackStrength() >= 0.0F);
      if (chargeKnown && mineHits.size() >= 5 && (double)charged >= 0.9 * (double)mineHits.size()) {
         this.add(
            "strength:full_charge",
            Insight.Polarity.STRENGTH,
            String.format("%d of your %d hits landed at full charge", charged, mineHits.size()),
            "Keep timing swings to the recharge.",
            (int)charged,
            0.0,
            List.of(),
            mineHits.stream().map(CombatEvent::tick).limit(5L).toList(),
            Map.of("share", (double)charged / (double)mineHits.size())
         );
      }

      this.habit(
         Technique.SPRINT_RESET,
         this.me,
         3,
         "strength:w_tap_habit",
         "You re-sprinted before %d follow-up hits (W-tap)",
         "Keep resetting sprint between hits; it's what makes each hit knock them away."
      );
      this.habit(
         Technique.WHIFF_PUNISHED,
         this.opp,
         2,
         "strength:punish",
         "You punished %d of their missed swings",
         "Keep waiting for their miss; the recharge after it is your window."
      );
      this.habit(
         Technique.BAIT,
         this.me,
         1,
         "strength:bait",
         "You baited them %d times: backed off, then hit as they came in",
         "Keep using it, and vary the timing so it isn't read."
      );
   }

   private void habit(Technique t, int actor, int min, String kind, String head, String keep) {
      List<Integer> ticks = new ArrayList<>();

      for (Interaction in : this.ins) {
         for (Observation o : in.observations()) {
            if (o.technique() == t && o.actor() == actor) {
               ticks.add(o.tick());
            }
         }
      }

      if (ticks.size() >= min) {
         List<Integer> exs = this.exchangesOf(ticks);
         double gained = exs.stream().mapToDouble(i -> Math.max(0.0, this.outcomes.get(i).net())).sum();
         this.add(
            kind, Insight.Polarity.STRENGTH, String.format(head, ticks.size()).replace(" 1 times", " once"), keep, ticks.size(), gained, exs, ticks, Map.of()
         );
      }
   }

   private List<Integer> exchangesOf(List<Integer> ticks) {
      return ticks.stream().map(this::exchangeAt).filter(x -> x != null).map(Interaction::index).distinct().toList();
   }

   private void strengths() {
      Technique[] good = new Technique[]{
         Technique.COMBO,
         Technique.HIT_SELECT,
         Technique.BAIT,
         Technique.CRIT_CHAIN,
         Technique.RESET_CRIT,
         Technique.CRIT_COUNTER,
         Technique.CRIT_DEFLECTION,
         Technique.SPRINT_RESET,
         Technique.JUMP_RESET
      };

      for (Technique t : good) {
         List<Integer> ticks = new ArrayList<>();
         List<Integer> exs = new ArrayList<>();
         double gained = 0.0;

         for (Interaction in : this.ins) {
            ExchangeReview.Outcome o = this.outcomes.get(in.index());
            if (!(o.net() < 1.0)) {
               for (Observation ob : in.observations()) {
                  if (ob.technique() == t && ob.actor() == this.me) {
                     ticks.add(ob.tick());
                     if (!exs.contains(in.index())) {
                        exs.add(in.index());
                        gained += o.net();
                     }
                  }
               }
            }
         }

         if (exs.size() >= 2) {
            this.add(
               "strength:" + t.name().toLowerCase(),
               Insight.Polarity.STRENGTH,
               String.format("%s won you %d exchanges (net %+.1f)", t.label(), exs.size(), gained),
               "Keep doing it.",
               ticks.size(),
               gained,
               exs,
               ticks,
               Map.of()
            );
         }
      }
   }

   private boolean axeKit() {
      return isAxeKit(this.trace);
   }

   public static boolean isAxeKit(DuelTrace trace) {
      for (int t = 0; t <= trace.lastTick(); t += 20) {
         for (int p = 0; p < trace.participants().size(); p++) {
            ParticipantFrame f = trace.state(t, p);
            if ("minecraft:shield".equals(f.offHand()) || "minecraft:shield".equals(f.mainHand())) {
               return true;
            }
         }
      }

      return false;
   }

   private List<Observation> all(Technique t, int actor) {
      List<Observation> out = new ArrayList<>();

      for (Interaction in : this.ins) {
         for (Observation o : in.observations()) {
            if (o.technique() == t && o.actor() == actor) {
               out.add(o);
            }
         }
      }

      return out;
   }

   private void axe() {
      List<Observation> broken = this.all(Technique.SHIELD_DISABLED, this.opp);
      if (!broken.isEmpty()) {
         int punished = this.all(Technique.DISABLE_PUNISHED, this.opp).size();
         int heldInto = this.all(Technique.BLOCKED_INTO_AXE, this.me).size();
         List<Integer> ticks = broken.stream().map(Observation::tick).toList();
         String head = String.format(
            "Their axe broke your shield %d times%s%s",
            broken.size(),
            punished > 0 ? String.format(", and %d times they hit you while it was down", punished) : "",
            heldInto > 0 ? String.format(" (%d times you held block through their switch to the axe)", heldInto) : ""
         );
         this.add(
            "broken",
            Insight.Polarity.FIX,
            head.replace(" 1 times", " once"),
            "Watch their hand: when they switch to the axe, lower the shield or step back instead of holding block. A break leaves you without it for 5 s.",
            broken.size(),
            this.hpLost(this.exchangesOf(ticks)),
            this.exchangesOf(ticks),
            ticks,
            Map.of("punished", (double)punished)
         );
      }

      List<Observation> unpunished = this.all(Technique.DISABLE_UNPUNISHED, this.me);
      if (!unpunished.isEmpty()) {
         List<Integer> ticks = unpunished.stream().map(Observation::tick).toList();
         this.add(
            "unpunished-break",
            Insight.Polarity.FIX,
            String.format("You broke their shield %d times and didn't hit them in the 5 s it was down", unpunished.size()).replace(" 1 times", " once"),
            "After a break, swap back to the sword (full charge in 13 ticks) and go in: those 5 s are free damage.",
            unpunished.size(),
            0.5 * (double)unpunished.size(),
            this.exchangesOf(ticks),
            ticks,
            Map.of()
         );
      }

      List<Observation> late = new ArrayList<>(this.all(Technique.LATE_BLOCK, this.me));
      late.addAll(this.all(Technique.SHIELD_DOWN, this.me));
      if (late.size() >= 2) {
         List<Integer> ticks = late.stream().map(Observation::tick).sorted().toList();
         this.add(
            "late-block",
            Insight.Polarity.FIX,
            String.format("%d hits landed while your shield was down or still rising", late.size()),
            "Raise it before they're in reach: a shield only blocks 5 ticks after you raise it, and only from the front.",
            late.size(),
            this.hpLost(this.exchangesOf(ticks)),
            this.exchangesOf(ticks),
            ticks,
            Map.of()
         );
      }

      List<Observation> missed = this.all(Technique.ARROW_MISSED, this.me);
      int shots = missed.size() + this.all(Technique.ARROW_LANDED, this.me).size();
      if (missed.size() >= 2) {
         List<Integer> ticks = missed.stream().map(Observation::tick).toList();
         this.add(
            "arrows-missed",
            Insight.Polarity.FIX,
            String.format("%d of your %d shots missed", missed.size(), shots),
            "Full-draw the bow (20 ticks) and shoot when they commit to a line, or preload the crossbow before engaging.",
            missed.size(),
            0.0,
            this.exchangesOf(ticks),
            ticks,
            Map.of("share", (double)missed.size() / (double)Math.max(1, shots))
         );
      }

      this.habit(
         Technique.DISABLE_PUNISHED,
         this.me,
         1,
         "strength:disable_punished",
         "You hit them %d times while their shield was broken",
         "Keep following a break straight up with the sword."
      );
      this.habit(
         Technique.SHIELD_BLOCK,
         this.me,
         3,
         "strength:shield_block",
         "You blocked %d of their hits with the shield",
         "Keep raising it early, before they're in reach."
      );
      this.habit(
         Technique.CROSSBOW_PRELOADED,
         this.me,
         1,
         "strength:crossbow_preloaded",
         "You fired a preloaded crossbow %d times",
         "Keep it loaded before you engage: one press fires at once."
      );
      this.habit(Technique.ARROW_LANDED, this.me, 2, "strength:arrow_landed", "%d of your arrows hit", "Keep poking from range.");
      this.habit(
         Technique.BACKSTAB,
         this.me,
         1,
         "strength:backstab",
         "You hit them past their raised shield %d times (backstab)",
         "Keep circling to their side when they turtle."
      );
      this.habit(Technique.AXE_CRIT, this.me, 2, "strength:axe_crit", "You landed %d axe crits", "Keep critting with the axe: 13.5 damage raw.");
   }

   private void add(
      String kind,
      Insight.Polarity polarity,
      String headline,
      String tryInstead,
      int count,
      double hp,
      List<Integer> exs,
      List<Integer> ticks,
      Map<String, Double> extra
   ) {
      Map<String, Double> f = new LinkedHashMap<>(extra);
      f.put("count", (double)count);
      f.put("hp", hp);
      f.put("exchange_share", (double)exs.size() / (double)Math.max(1, this.ins.size()));
      f.put("exchanges", (double)this.ins.size());
      this.out.add(new Insight(kind, polarity, headline, tryInstead, count, hp, List.copyOf(exs), List.copyOf(ticks), Map.copyOf(f)));
   }

   private Interaction exchangeAt(int tick) {
      for (Interaction in : this.ins) {
         if (in.startTick() <= tick && tick <= in.endTick()) {
            return in;
         }
      }

      return null;
   }

   private boolean punishedAfter(int tick) {
      for (CombatEvent e : this.trace.events()) {
         if (e.type() == CombatEvent.Type.HIT && e.attacker() == this.opp && e.tick() > tick && e.tick() <= tick + 15) {
            return true;
         }
      }

      return false;
   }

   private double hpLost(List<Integer> exs) {
      double lost = 0.0;

      for (int i : exs.stream().distinct().toList()) {
         lost += Math.max(0.0, -this.outcomes.get(i).net());
      }

      return lost;
   }
}
