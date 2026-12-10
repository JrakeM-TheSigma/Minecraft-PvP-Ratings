package com.vertexpvp.vertex.core.explain;

import com.vertexpvp.vertex.core.detect.Interaction;
import com.vertexpvp.vertex.core.detect.Observation;
import com.vertexpvp.vertex.core.detect.Technique;
import com.vertexpvp.vertex.core.review.ExchangeReview;
import com.vertexpvp.vertex.core.timeline.FightTimeline;
import com.vertexpvp.vertex.core.trace.CombatEvent;
import com.vertexpvp.vertex.core.trace.DuelTrace;
import com.vertexpvp.vertex.core.trace.ParticipantFrame;
import com.vertexpvp.vertex.core.trace.ParticipantInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class RuleBasedExplainer implements Explainer {
   public static final String ID = "rules-v8";
   static final int LEAD_UP_TICKS = 40;

   @Override
   public String id() {
      return "rules-v8";
   }

   @Override
   public List<Explanation> explain(DuelTrace trace, List<Interaction> interactions) {
      List<Explanation> out = new ArrayList<>();
      FightTimeline timeline = trace.frames().isEmpty() ? null : FightTimeline.of(trace);

      for (Interaction interaction : interactions) {
         for (ParticipantInfo participant : trace.participants()) {
            if (participant.player()) {
               int p = participant.index();
               int o = trace.opponentOf(p);
               String opp = trace.participants().get(o).name();
               this.explainFor(trace, interaction, p, o, opp).map(e -> withLeadUp(e, timeline, interaction, p, o)).ifPresent(out::add);
            }
         }
      }

      return out;
   }

   private Optional<Explanation> explainFor(DuelTrace trace, Interaction in, int p, int o, String opp) {
      List<String> notes = notes(in, p, o);
      ExchangeReview.Outcome outcome = ExchangeReview.of(trace, List.of(in), p).get(0);
      boolean won = outcome.net() >= 1.0;
      Optional<Explanation> mistake = this.mistakeFor(trace, in, p, o, opp, notes);
      if (won) {
         List<String> withMistake = new ArrayList<>(notes);
         mistake.ifPresent(m -> withMistake.add(0, "Even so: " + m.headline().toLowerCase()));
         return this.goodFor(trace, in, p, o, opp, withMistake, outcome);
      } else {
         return mistake.isPresent() ? mistake : this.goodFor(trace, in, p, o, opp, notes, outcome);
      }
   }

   private Optional<Explanation> mistakeFor(DuelTrace trace, Interaction in, int p, int o, String opp, List<String> notes) {
      Observation failedJump = in.first(Technique.FAILED_JUMP_IN, p);
      if (failedJump != null) {
         return make(
            trace,
            in,
            p,
            Explanation.Verdict.MISTAKE,
            "You jumped in and got hit before landing anything",
            "You left the ground going for a hit, and " + opp + " hit you while you were still in the air.",
            "Once you're airborne your arc is visible and they have full ground control, so they can time a hit onto you before yours connects. A failed jump-in hands them the first hit for free.",
            "Only jump when the hit is confirmed. Hold S until you're at crittable range and then counter-jump (crit bait), or stay grounded and sprint-hit them while they are the one rising.",
            "Staying grounded keeps every option open. The player who commits to a jump without a guaranteed hit is the one who gets punished.",
            notes,
            failedJump.inferred()
         );
      } else {
         Observation rising = in.first(Technique.HIT_WHILE_RISING, p);
         if (rising != null) {
            return make(
               trace,
               in,
               p,
               Explanation.Verdict.MISTAKE,
               "You got hit while rising in a jump",
               opp + " hit you on the way up, before you could swing a crit.",
               "On the way up you can't land a crit yet and you have no ground to react from, so the hit lands clean and you eat the full knockback.",
               "Don't jump into their range unless the crit is guaranteed. If you're already airborne and they hold S, switch to a falling sprint hit instead of forcing the crit.",
               "A falling sprint hit uses their backward momentum against them, while a forced crit into a retreating player usually whiffs or lands weak.",
               notes,
               rising.inferred()
            );
         } else {
            Observation baited = in.first(Technique.BAIT, o);
            if (baited != null) {
               return make(
                  trace,
                  in,
                  p,
                  Explanation.Verdict.MISTAKE,
                  "You walked into their bait",
                  opp + " " + baited.detail().replace("they came in", "you came in").replace("they arrived", "you arrived") + ".",
                  "Backing off with a full charge is an invitation: whoever walks into reach first gets hit first, and chasing means you arrive at the edge of their reach with no say over the timing.",
                  "When they back off without being hit, don't follow straight in. Hold just outside their reach (about 3.5 blocks), strafe, or make them come to you; re-engage when they stop or commit.",
                  "A bait only works if you chase it; holding your ground turns their retreat into lost tempo for them.",
                  notes,
                  baited.inferred()
               );
            } else {
               Observation whiffPunished = in.first(Technique.WHIFF_PUNISHED, p);
               if (whiffPunished != null) {
                  Observation whiff = in.first(Technique.WHIFF, p);
                  String cause = whiff != null ? whiff.detail() : "";
                  String why;
                  String instead;
                  String headline;
                  if (cause.startsWith("baited")) {
                     headline = "They backed out of your swing and punished it";
                     why = "They were in reach a moment before your swing and stepped out of it just as you swung, so you spent your attack on air and they had the recovery window.";
                     instead = "Against someone who keeps stepping back, swing a beat later, when they stop or come forward, not the moment they enter reach.";
                  } else if (cause.startsWith("out of reach")) {
                     headline = "You swung from out of reach and they punished it";
                     why = "The swing started from beyond reach, so it couldn't land, and it reset your attack for nothing.";
                     instead = "Hold your charge until they're inside about 3 blocks, then swing.";
                  } else if (cause.startsWith("aim off")) {
                     headline = "Your aim was off and they punished the miss";
                     why = "They were in reach, but your crosshair wasn't on their body when you swung.";
                     instead = "Track their body before you click. At close range a small turn moves the crosshair a lot.";
                  } else {
                     headline = "Your swing missed and they punished it";
                     why = "A whiff is a commitment with no payoff, and the recovery after it is their window.";
                     instead = "Swing when the hit can land: inside about 3 blocks, crosshair on them.";
                  }

                  return make(
                     trace,
                     in,
                     p,
                     Explanation.Verdict.MISTAKE,
                     headline,
                     "You swung and hit nothing" + (cause.isEmpty() ? "" : " (" + cause + ")") + ", and " + opp + " hit you " + whiffPunished.detail() + ".",
                     why,
                     instead,
                     "Holding your swing until it can land keeps the recovery window on their side instead of yours.",
                     notes,
                     whiff != null && whiff.inferred()
                  );
               } else {
                  Observation noResponse = in.first(Technique.NO_RESPONSE, p);
                  if (noResponse != null) {
                     return make(
                        trace,
                        in,
                        p,
                        Explanation.Verdict.MISTAKE,
                        "You took a sprint hit without reacting",
                        opp + " sprint-hit you and you didn't jump-reset, back off, or hit back.",
                        "A sprint hit throws you into their 3-block spacing. Doing nothing lets them repeat the same hit.",
                        "Hold S first (lowest commitment, highest reliability). Jump reset only on the first 1-2 sprint hits, and if you can't hit back within 1-2 exchanges, go for distance instead of damage.",
                        "Holding S or a well-timed jump reset cuts the knockback that their combo depends on.",
                        notes,
                        false
                     );
                  } else {
                     Observation theirCombo = in.first(Technique.COMBO, o);
                     if (theirCombo != null) {
                        return make(
                           trace,
                           in,
                           p,
                           Explanation.Verdict.MISTAKE,
                           "They comboed you (" + theirCombo.detail() + ")",
                           opp + " landed " + theirCombo.detail() + " without you hitting back.",
                           "Each sprint hit stuns you and resets their spacing. Swinging back while stunned usually loses the trade and keeps you in range.",
                           "Hold S for distance, jump reset only the first 1-2 sprint hits, and stop swinging if nothing lands. Reset to neutral and check for bait before re-engaging.",
                           "Getting out of their 3-block spacing ends the combo; trading while stunned extends it.",
                           notes,
                           false
                        );
                     } else {
                        Observation weak = in.first(Technique.WEAK_HIT, p);
                        if (weak != null) {
                           return make(
                              trace,
                              in,
                              p,
                              Explanation.Verdict.MISTAKE,
                              "You swung before your attack recharged",
                              "At least one of your hits landed before your attack cooldown was full.",
                              "Hits at 90% charge or less do reduced damage and can't be a crit or a sprint hit, so they give away the follow-up.",
                              "Time your swings to the attack reset instead of clicking faster.",
                              "A fully charged hit is what makes crits and sprint knockback possible at all.",
                              notes,
                              false
                           );
                        } else {
                           Observation noReset = in.first(Technique.NO_SPRINT_RESET, p);
                           if (noReset != null) {
                              return make(
                                 trace,
                                 in,
                                 p,
                                 Explanation.Verdict.MISTAKE,
                                 "Your follow-up hit wasn't a sprint hit",
                                 "You landed a follow-up, but you hadn't re-sprinted, so it was a normal hit.",
                                 "The game ends your sprint after a sprint hit. Without re-sprinting, the next hit has no extra knockback and they walk straight back into range.",
                                 "Release and re-press W (W-tap), or S-tap, between hits so each one lands as a sprint hit at about 3 blocks.",
                                 "Hit timing and 3-block spacing are the baseline of a combo; each sprint hit re-creates the spacing for the next.",
                                 notes,
                                 false
                              );
                           } else {
                              Observation notRecharged = in.first(Technique.NOT_RECHARGED, p);
                              if (notRecharged != null) {
                                 return make(
                                    trace,
                                    in,
                                    p,
                                    Explanation.Verdict.MISTAKE,
                                    "Their hit came while you were still recharging",
                                    "You'd swung moments before, and "
                                       + opp
                                       + " opened the exchange while your attack was only "
                                       + notRecharged.detail()
                                       + " charged.",
                                    "Every swing resets your attack, hit or miss. For about half a second after it you can't win a trade, and that is exactly when a good player steps in.",
                                    "Don't swing just to swing: after a swing, step back out of their reach until you're recharged, then re-engage.",
                                    "Whoever is recharged when the gap closes lands first; swinging early hands that window over.",
                                    notes,
                                    false
                                 );
                              } else {
                                 Observation beaten = in.first(Technique.BEATEN_TO_THE_HIT, p);
                                 if (beaten != null) {
                                    return make(
                                       trace,
                                       in,
                                       p,
                                       Explanation.Verdict.MISTAKE,
                                       "They beat you to the hit",
                                       "You were " + beaten.detail() + ", but " + opp + " clicked first.",
                                       "With both attacks ready, the exchange goes to whoever clicks first once in reach. Losing that race repeatedly usually means waiting too long to commit, or walking in instead of letting them come.",
                                       "Commit as soon as they enter your reach (aim where they will be, not where they are), or hold just outside reach and make them walk into your swing.",
                                       "Tempo decides even trades: the first hit also knocks them back out of their own swing.",
                                       notes,
                                       false
                                    );
                                 } else {
                                    Observation swept = in.first(Technique.SWEEP_COUNTERED, p);
                                    return swept != null
                                       ? make(
                                          trace,
                                          in,
                                          p,
                                          Explanation.Verdict.MISTAKE,
                                          "Your hit had no knockback and they hit straight back",
                                          "You landed a full-charge hit on the ground without sprinting, and " + opp + " answered within 12 ticks.",
                                          "A grounded, unsprinted hit is a sweep: normal damage but almost no knockback, so they stay in reach and can trade back immediately.",
                                          "Make your opening hit a sprint hit (re-sprint first) or a crit, so the hit also creates space.",
                                          "Knockback is what turns one hit into the start of a combo instead of an even trade.",
                                          notes,
                                          false
                                       )
                                       : Optional.empty();
                                 }
                              }
                           }
                        }
                     }
                  }
               }
            }
         }
      }
   }

   private Optional<Explanation> goodFor(DuelTrace trace, Interaction in, int p, int o, String opp, List<String> notes, ExchangeReview.Outcome outcome) {
      boolean won = outcome.net() >= 1.0;
      Observation crit = in.first(Technique.CRIT_LANDED, p);
      if (crit != null && in.has(Technique.FIRST_HIT, p)) {
         return make(
            trace,
            in,
            p,
            Explanation.Verdict.GOOD,
            "You landed the first crit",
            "You opened the fight with a crit on " + opp + ".",
            "Whoever lands the first crit gets the follow-up chain: they're stunned and you have the initiative.",
            "Hold W briefly right after it. Don't jump reset straight away; react to what they do next (deflect a crit, no-KB crit a close sprint hit, falling sprint hit at range).",
            "Holding W keeps you grounded and cuts your knockback, while jumping immediately is readable and lets them time a p-crit onto your landing.",
            notes,
            false
         );
      } else {
         Observation myCombo = in.first(Technique.COMBO, p);
         if (myCombo != null) {
            long resets = in.count(Technique.SPRINT_RESET, p);
            return make(
               trace,
               in,
               p,
               Explanation.Verdict.GOOD,
               "You comboed them (" + myCombo.detail() + ")",
               "You landed " + myCombo.detail() + " on " + opp + (resets > 0L ? ", re-sprinting between hits " + resets + " time(s)." : "."),
               "Keeping them in a stun at your spacing means they can't trade back.",
               "If they start jump-resetting, delay your next hit slightly or switch to s-tap combos. If they hold S, convert to crit spam or a falling sprint hit.",
               "Adjusting to their escape attempt is what keeps a combo going instead of resetting to neutral.",
               notes,
               false
            );
         } else {
            Observation reset = in.first(Technique.JUMP_RESET, p);
            Observation backed = in.first(Technique.BACKED_OFF_AFTER_HIT, p);
            if (reset != null || backed != null) {
               String did = reset != null ? "jump-reset" : "backed off with S";
               return make(
                  trace,
                  in,
                  p,
                  Explanation.Verdict.GOOD,
                  "You reacted to the hit correctly",
                  "After getting hit, you " + did + ".",
                  reset != null
                     ? "A jump reset at the moment of the hit cancels much of the horizontal knockback."
                     : "Holding S is the lowest-commitment way out of their spacing.",
                  reset != null
                     ? "Use it on the first 1-2 sprint hits only, never against crits, and bail if it isn't working."
                     : "Once you have space, you're back at neutral: check for bait before charging back in.",
                  "Staying out of a stun is how you turn a disadvantage back into neutral.",
                  notes,
                  false
               );
            } else if (crit != null) {
               return make(
                  trace,
                  in,
                  p,
                  Explanation.Verdict.GOOD,
                  "You landed a crit",
                  "You crit " + opp + ".",
                  "A crit does 1.5x damage with little knockback, so they stay close enough to follow up on.",
                  "If they jump right after, sprint-hit them while they rise. If they delay, reposition or set up an s-hold deflection for their p-crit.",
                  "Reading their response to the crit decides whether you keep the advantage.",
                  notes,
                  false
               );
            } else if (in.has(Technique.FALLING_SPRINT_HIT, p)) {
               return make(
                  trace,
                  in,
                  p,
                  Explanation.Verdict.GOOD,
                  "You landed a falling sprint hit",
                  "You sprint-hit " + opp + " while coming down from a jump.",
                  "Falling, you take less knockback back, and the hit still sends them away with full sprint knockback.",
                  "Good against strafers and players holding S. Keep using it when the range is right.",
                  "It wins on range, physics and safety against a strafing opponent.",
                  notes,
                  false
               );
            } else if (in.has(Technique.SPRINT_HIT_LANDED, p) && in.has(Technique.THREE_BLOCK_HIT, p)) {
               return make(
                  trace,
                  in,
                  p,
                  Explanation.Verdict.GOOD,
                  "Clean 3-block sprint hit",
                  "You sprint-hit " + opp + " from the edge of hit range.",
                  "Landing at about 3 blocks means their swing can't reach you back.",
                  "Jump reset with an uppercut motion at the 3-block mark to keep the pressure going.",
                  "The 3-block hit is the goal of the sprint-hit race.",
                  notes,
                  false
               );
            } else {
               Observation theirCrit = in.first(Technique.CRIT_LANDED, o);
               if (theirCrit != null && !won) {
                  return make(
                     trace,
                     in,
                     p,
                     Explanation.Verdict.NEUTRAL,
                     "They crit you",
                     opp + " landed a crit on you.",
                     "A crit means they were airborne and falling with a full charge, usually because you let them close the gap while you were grounded and predictable.",
                     "At mid-to-long range, use an s-hold deflection: hold S, absorb some knockback, then sprint-hit them as they land. At short range, double crit then deflect.",
                     "Deflecting or double-critting breaks their follow-up chain instead of letting them press.",
                     notes,
                     false
                  );
               } else {
                  int mine = in.hitsBy()[p];
                  int theirs = in.hitsBy()[o];
                  if (mine == 0 && theirs == 0) {
                     return Optional.empty();
                  } else {
                     String score = String.format("dealt %.1f, took %.1f", outcome.dealt(), outcome.taken());
                     if (won) {
                        return make(
                           trace,
                           in,
                           p,
                           Explanation.Verdict.GOOD,
                           "You won this exchange (" + score + ")",
                           "You landed " + mine + " hits to their " + theirs + " and came out ahead on health.",
                           "You were the one setting the spacing here.",
                           "Keep fixing your line after the first hit so the knockback goes somewhere you can follow up.",
                           "Knockback that goes sideways is hard to follow up on.",
                           notes,
                           false
                        );
                     } else {
                        return outcome.lost()
                           ? make(
                              trace,
                              in,
                              p,
                              Explanation.Verdict.MISTAKE,
                              "You lost this exchange (" + score + ")",
                              opp + " landed " + theirs + " hits to your " + mine + " and came out ahead on health.",
                              "They controlled the spacing in this exchange.",
                              "Check which state you're in before acting: if you're stunned, the goal is distance, not damage.",
                              "Forcing hits from disadvantage usually extends their combo.",
                              notes,
                              false
                           )
                           : make(
                              trace,
                              in,
                              p,
                              Explanation.Verdict.NEUTRAL,
                              "Even trade (" + score + ")",
                              "You and " + opp + " traded hits evenly.",
                              "Neither side established spacing control.",
                              "Look for the window: whoever lands the next clean sprint hit at 3 blocks takes the advantage.",
                              "Even trades reset to neutral; the next commitment decides it.",
                              notes,
                              false
                           );
                     }
                  }
               }
            }
         }
      }
   }

   private static Explanation withLeadUp(Explanation e, FightTimeline timeline, Interaction in, int p, int o) {
      if (timeline == null) {
         return e;
      } else {
         int t = in.anchorTick();
         String line = "Lead-up: you " + timeline.leadUp(p, t, 40) + "; them " + timeline.leadUp(o, t, 40);
         List<String> notes = new ArrayList<>(e.notes());
         notes.add(0, line);
         return new Explanation(
            e.interaction(),
            e.perspective(),
            e.verdict(),
            e.headline(),
            e.what(),
            e.why(),
            e.instead(),
            e.insteadWhy(),
            e.source(),
            List.copyOf(notes),
            e.inferred()
         );
      }
   }

   private static Optional<Explanation> make(
      DuelTrace trace,
      Interaction in,
      int p,
      Explanation.Verdict verdict,
      String headline,
      String what,
      String why,
      String instead,
      String insteadWhy,
      List<String> notes,
      boolean inferred
   ) {
      return Optional.of(
         new Explanation(in.index(), p, verdict, headline, what, why, instead, insteadWhy, evidence(trace, in, p), List.copyOf(notes), inferred)
      );
   }

   static String evidence(DuelTrace trace, Interaction in, int p) {
      int o = trace.opponentOf(p);
      StringBuilder b = new StringBuilder("measured in this exchange: ");
      b.append(String.format("hits %d-%d", in.hitsBy()[p], in.hitsBy()[o]));
      CombatEvent first = null;

      for (int idx : in.eventIndices()) {
         CombatEvent e = trace.events().get(idx);
         if (e.type() == CombatEvent.Type.HIT) {
            first = e;
            break;
         }
      }

      if (first == null) {
         return b.toString();
      } else {
         String kind = switch (first.kind()) {
            case CRIT -> "a crit";
            case SPRINT_HIT -> "a sprint hit";
            case STRONG -> "a full hit";
            case WEAK -> "a weak hit";
            case ARROW -> "an arrow";
            default -> "a hit";
         };
         b.append("; opened by ").append(first.attacker() == p ? "you" : "them").append(" with ").append(kind);
         if (first.range() > 0.0) {
            b.append(String.format(" from %.1f blocks", first.range()));
         }

         b.append(String.format(" at %.1f s", (double)first.tick() / 20.0));
         int t = first.tick();
         ParticipantFrame me = trace.state(Math.max(0, t - 1), p);
         if (me.attackStrength() >= 0.0F) {
            b.append(String.format("; your charge then %.0f%%", me.attackStrength() * 100.0F));
         }

         b.append(me.onGround() ? ", on the ground" : ", in the air");

         for (int u = t - 1; u >= Math.max(0, t - 40); u--) {
            if (trace.state(u, p).swingStart()) {
               b.append("; your last swing ").append(t - u).append(" ticks before");
               break;
            }
         }

         return b.toString();
      }
   }

   private static List<String> notes(Interaction in, int p, int o) {
      List<String> notes = new ArrayList<>();

      for (Observation obs : in.observations()) {
         String line = noteFor(obs, p, o);
         if (line != null && !notes.contains(line)) {
            notes.add(line);
         }
      }

      return notes;
   }

   private static String noteFor(Observation obs, int p, int o) {
      String detail = obs.detail().isEmpty() ? "" : " (" + obs.detail() + ")";
      if (obs.actor() == p) {
         return switch (obs.technique()) {
            case CRIT_LANDED -> "You landed a crit";
            case SPRINT_HIT_LANDED -> "You landed a sprint hit";
            case FALLING_SPRINT_HIT -> "You landed a falling sprint hit";
            case WEAK_HIT -> "You threw a weak (uncharged) hit";
            case NO_SPRINT_RESET -> "Follow-up hit without re-sprinting" + detail;
            case SPRINT_RESET -> "Re-sprinted between hits";
            case THREE_BLOCK_HIT -> "Hit from the 3-block edge" + detail;
            case CLOSE_RANGE_HIT -> "Hit from very close" + detail;
            case S_TAP -> "S-tapped before a hit";
            case HIT_WHILE_RISING -> "Got hit while rising in a jump";
            case FAILED_JUMP_IN -> "Got hit after jumping in";
            case CROUCHING_WHEN_HIT -> "Was crouching when hit";
            case JUMP_RESET -> "Jump-reset a hit";
            case BACKED_OFF_AFTER_HIT -> "Backed off after a hit";
            case NO_RESPONSE -> "Didn't react to a sprint hit";
            case COMBO -> "Combo" + detail;
            case FIRST_HIT -> "Landed the first hit of the fight";
            case WHIFF -> "Missed a swing" + detail;
            case WHIFF_PUNISHED -> "Got punished for a missed swing";
            case SERVER_DISAGREED -> "Server disagreed with your client" + detail;
            case BEATEN_TO_THE_HIT -> "Beaten to the hit" + detail;
            case NOT_RECHARGED -> "Hit while still recharging" + detail;
            case SWEEP_COUNTERED -> "Your no-knockback hit was answered straight away";
            case RUN_IN -> "Ran straight in to open" + detail;
            case SNEAK_TAP -> "Sneak-tapped between hits";
            case STRAFE -> "Strafed" + detail;
            case CIRCLE_STRAFE -> "Circle-strafed" + detail;
            case HIT_SELECT -> "Hit-selected" + detail;
            case UPPERCUT -> "Landed an uppercut";
            case RESET_CRIT -> "Landed a reset crit (P-crit)" + detail;
            case CRIT_COUNTER -> "Countered their crit with a crit" + detail;
            case DOUBLE_CRIT -> "Landed a double crit";
            case CRIT_CHAIN -> "Crit chain" + detail;
            case CRIT_DEFLECTION -> "Deflected their jump with a sprint hit" + detail;
            case BAIT -> "Baited them" + detail;
            case SHIELD_BLOCK -> "Blocked their hit with your shield" + detail;
            case ARROW_BLOCKED -> "Blocked their arrow with your shield";
            case LATE_BLOCK -> "Raised your shield too late" + detail;
            case SHIELD_DOWN -> "Got hit with your shield down while they were close";
            case SHIELD_DISABLED -> "Disabled their shield with the axe";
            case DISABLE_PUNISHED -> "Punished their disabled shield" + detail;
            case DISABLE_UNPUNISHED -> "Disabled their shield but didn't punish it" + detail;
            case AXE_SWAP_ON_SHIELD -> "Switched to the axe on their raised shield" + detail;
            case BLOCKED_INTO_AXE -> "Kept blocking into their axe" + detail;
            case AXE_CRIT -> "Landed an axe crit";
            case ARROW_LANDED -> "Landed an arrow" + detail;
            case ARROW_MISSED -> "Missed an arrow" + detail;
            case CROSSBOW_PRELOADED -> "Opened with a preloaded crossbow";
            case BACKSTAB -> "Hit them around their raised shield" + detail;
            case TRADE -> null;
         };
      } else if (obs.actor() == o) {
         return switch (obs.technique()) {
            case CRIT_LANDED -> "They landed a crit on you";
            case SPRINT_HIT_LANDED -> "They sprint-hit you";
            case FALLING_SPRINT_HIT -> "They falling-sprint-hit you";
            default -> null;
            case HIT_WHILE_RISING -> "You caught them rising in a jump";
            case FAILED_JUMP_IN -> "You punished their jump-in";
            case COMBO -> "They comboed you" + detail;
            case FIRST_HIT -> "They landed the first hit of the fight";
            case WHIFF_PUNISHED -> "You punished their missed swing";
            case BEATEN_TO_THE_HIT -> "You beat them to the hit";
            case NOT_RECHARGED -> "You caught them while they were recharging";
            case SWEEP_COUNTERED -> "You answered their no-knockback hit straight away";
            case HIT_SELECT -> "They hit-selected your hit" + detail;
            case CRIT_COUNTER -> "They countered your crit with a crit";
            case CRIT_CHAIN -> "They chained crits on you" + detail;
            case CRIT_DEFLECTION -> "They deflected your jump with a sprint hit";
            case BAIT -> "They baited you" + detail;
            case SHIELD_BLOCK -> "They blocked your hit with their shield";
            case LATE_BLOCK -> "They raised their shield too late";
            case SHIELD_DOWN -> "You caught them with their shield down";
            case SHIELD_DISABLED -> "They disabled your shield with the axe";
            case DISABLE_PUNISHED -> "They punished your disabled shield" + detail;
            case DISABLE_UNPUNISHED -> "They disabled your shield but you weren't punished";
            case BLOCKED_INTO_AXE -> "They kept blocking into your axe";
            case AXE_CRIT -> "They landed an axe crit on you";
            case ARROW_LANDED -> "Their arrow hit you" + detail;
            case BACKSTAB -> "They got around your raised shield" + detail;
         };
      } else {
         return null;
      }
   }
}
