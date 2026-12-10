package com.vertexpvp.vertex.record;

import com.vertexpvp.vertex.core.ReplayDocument;
import com.vertexpvp.vertex.core.detect.Interaction;
import com.vertexpvp.vertex.core.detect.InteractionDetector;
import com.vertexpvp.vertex.core.explain.Explainer;
import com.vertexpvp.vertex.core.explain.Explanation;
import com.vertexpvp.vertex.core.trace.CombatEvent;
import com.vertexpvp.vertex.core.trace.DuelTrace;
import com.vertexpvp.vertex.core.trace.ParticipantFrame;
import com.vertexpvp.vertex.core.trace.ParticipantInfo;
import com.vertexpvp.vertex.core.trace.RecordingContext;
import com.vertexpvp.vertex.core.trace.TickFrame;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class DuelRecorder {
   private static final Logger LOG = LoggerFactory.getLogger("Vertex");
   private final DuelRecorder.Settings settings = new DuelRecorder.Settings();
   private final ReplayStore store;
   private final Explainer explainer;
   private final InteractionDetector detector = new InteractionDetector();
   private final ExecutorService analysis = Executors.newSingleThreadExecutor(r -> {
      Thread t = new Thread(r, "vertex-analysis");
      t.setDaemon(true);
      return t;
   });
   private final List<Consumer<ReplayDocument>> listeners = new CopyOnWriteArrayList<>();
   private final FrameSampler sampler = new FrameSampler();
   private final ArrayDeque<DuelRecorder.Snapshot> preRoll = new ArrayDeque<>();
   private final List<DuelRecorder.DamageSignal> damageSignals = new ArrayList<>();
   private final List<DuelRecorder.SoundSignal> soundSignals = new ArrayList<>();
   private final List<DuelRecorder.CritSignal> critSignals = new ArrayList<>();
   private final List<DuelRecorder.MotionSignal> motionSignals = new ArrayList<>();
   private final List<DuelRecorder.PendingClick> pendingClicks = new ArrayList<>();
   private boolean enabled;
   private long tick;
   private DuelRecorder.ActiveDuel active;

   public DuelRecorder(ReplayStore store, Explainer explainer) {
      this.store = store;
      this.explainer = explainer;
   }

   public DuelRecorder.Settings settings() {
      return this.settings;
   }

   public ReplayStore store() {
      return this.store;
   }

   public void addListener(Consumer<ReplayDocument> listener) {
      this.listeners.add(listener);
   }

   public boolean isEnabled() {
      return this.enabled;
   }

   public void setEnabled(boolean enabled) {
      this.enabled = enabled;
      if (!enabled && this.active != null) {
         this.finish(DuelTrace.EndReason.STOPPED);
      }
   }

   public boolean isRecordingFight() {
      return this.active != null;
   }

   public void onLocalAttack(LocalPlayer player, Entity target) {
      if (this.enabled && target instanceof Player living && living.isAlive()) {
         this.pendingClicks
            .add(new DuelRecorder.PendingClick(this.tick, target.getId(), ClientCritRules.predict(player, target), (double)player.distanceTo(target)));
         if (this.active == null && this.enabled) {
            this.start(player, living);
         }

         return;
      }
   }

   void onDamagePacket(int victimId, int causeId, int directId) {
      if (!this.enabled) return;
      ClientLevel level = Minecraft.getInstance().level;
      boolean projectile = directId >= 0 && directId != causeId && level != null && level.getEntity(directId) instanceof AbstractArrow;
      this.damageSignals.add(new DuelRecorder.DamageSignal(this.tick, victimId, causeId, projectile));
   }

   void onAnimatePacket(int entityId, int action) {
      if (!this.enabled) return;
      if (action == net.minecraft.network.protocol.game.ClientboundAnimatePacket.CRITICAL_HIT) {
         this.critSignals.add(new DuelRecorder.CritSignal(this.tick, entityId));
      }
   }

   void onSoundPacket(Identifier soundId, double x, double y, double z) {
      if (!this.enabled) return;
      DuelRecorder.AttackSound kind = attackSound(soundId);
      if (kind != null) {
         this.soundSignals.add(new DuelRecorder.SoundSignal(this.tick, kind, x, y, z));
      }
   }

   void onMotionPacket(int entityId, double x, double y, double z) {
      if (!this.enabled) return;
      this.motionSignals.add(new DuelRecorder.MotionSignal(this.tick, entityId, x, y, z));
   }

   private static ParticipantInfo participant(int index, Entity entity, boolean recorder) {
      String name = entity.getName().getString();
      String type = EntityType.getKey(entity.getType()).toString();
      return new ParticipantInfo(index, name, entity instanceof Player, type, recorder);
   }

   private static DuelRecorder.AttackSound attackSound(Identifier id) {
      if (id.equals(SoundEvents.PLAYER_ATTACK_CRIT.location())) {
         return DuelRecorder.AttackSound.CRIT;
      } else if (id.equals(SoundEvents.PLAYER_ATTACK_KNOCKBACK.location())) {
         return DuelRecorder.AttackSound.KNOCKBACK;
      } else if (id.equals(SoundEvents.PLAYER_ATTACK_STRONG.location())) {
         return DuelRecorder.AttackSound.STRONG;
      } else if (id.equals(SoundEvents.PLAYER_ATTACK_WEAK.location())) {
         return DuelRecorder.AttackSound.WEAK;
      } else if (id.equals(SoundEvents.PLAYER_ATTACK_SWEEP.location())) {
         return DuelRecorder.AttackSound.SWEEP;
      } else if (id.equals(SoundEvents.PLAYER_ATTACK_NODAMAGE.location())) {
         return DuelRecorder.AttackSound.NODAMAGE;
      } else if (id.equals(((SoundEvent)SoundEvents.SHIELD_BLOCK.value()).location())) {
         return DuelRecorder.AttackSound.SHIELD_BLOCK;
      } else if (id.equals(((SoundEvent)SoundEvents.SHIELD_BREAK.value()).location())) {
         return DuelRecorder.AttackSound.SHIELD_BREAK;
      } else {
         return !id.equals(SoundEvents.ARROW_SHOOT.location()) && !id.equals(SoundEvents.CROSSBOW_SHOOT.location()) ? null : DuelRecorder.AttackSound.SHOOT;
      }
   }

   public void onDisconnect() {
      if (this.active != null) {
         this.finish(DuelTrace.EndReason.DISCONNECT);
      }

      this.clearSignals();
      this.preRoll.clear();
      this.sampler.reset();
   }

   public void onEndClientTick(Minecraft mc) {
      if (!this.enabled) return;
      LocalPlayer player = mc.player;
      ClientLevel level = mc.level;
      if (player != null && level != null) {
         Map<Integer, ParticipantFrame> snap = new HashMap<>();
         snap.put(player.getId(), this.sampler.sample(player, true));

         for (Player e : level.players()) {
            if (e != player) {
               LivingEntity living = (LivingEntity)e;
               if (living.isAlive() && (double)e.distanceTo(player) <= this.settings.nearbyRadius) {
                  snap.put(e.getId(), this.sampler.sample(living, false));
               }
            }
         }

         if (this.active != null && !snap.containsKey(this.active.ids[1]) && level.getEntity(this.active.ids[1]) instanceof LivingEntity opponent) {
            snap.put(opponent.getId(), this.sampler.sample(opponent, false));
         }

         this.sampler.retainOnly(snap.keySet());
         this.preRoll.addLast(new DuelRecorder.Snapshot(this.tick, snap));

         while (this.preRoll.size() > this.settings.preRollTicks + 1) {
            this.preRoll.removeFirst();
         }

         this.resolveSignals(player, level);
         if (this.active != null) {
            this.appendFrameAndCheckEnd(player, level, snap);
         }

         this.pendingClicks.removeIf(c -> this.tick - c.tick() > (long)this.settings.clickMatchWindowTicks);
         this.tick++;
      } else {
         if (this.active != null) {
            this.finish(DuelTrace.EndReason.DISCONNECT);
         }

         this.clearSignals();
         this.preRoll.clear();
         this.sampler.reset();
         this.tick++;
      }
   }

   private void appendFrameAndCheckEnd(LocalPlayer player, ClientLevel level, Map<Integer, ParticipantFrame> snap) {
      DuelRecorder.ActiveDuel duel = this.active;
      ParticipantFrame me = snap.get(duel.ids[0]);
      ParticipantFrame them = snap.get(duel.ids[1]);
      Entity opponent = level.getEntity(duel.ids[1]);
      if (me != null && them != null && opponent != null && !opponent.isRemoved()) {
         if (!level.dimension().identifier().toString().equals(duel.dimension)) {
            this.finish(DuelTrace.EndReason.DISCONNECT);
         } else {
            duel.frames.add(new TickFrame(duel.frames.size(), List.of(me, them)));
            if (duel.endAtTick < 0L) {
               if (player.isDeadOrDying()) {
                  this.recordDeath(duel, 0);
               } else if (opponent instanceof LivingEntity living && living.isDeadOrDying()) {
                  this.recordDeath(duel, 1);
               }
            }

            if (duel.endAtTick >= 0L && this.tick >= duel.endAtTick) {
               this.finish(DuelTrace.EndReason.DEATH);
            } else if (this.tick - duel.lastActivityTick >= (long)this.settings.idleTimeoutTicks) {
               this.finish(DuelTrace.EndReason.IDLE);
            } else if (duel.frames.size() >= this.settings.maxTicks) {
               this.finish(DuelTrace.EndReason.MAX_LENGTH);
            }
         }
      } else {
         this.finish(duel.endAtTick >= 0L ? DuelTrace.EndReason.DEATH : DuelTrace.EndReason.OPPONENT_LOST);
      }
   }

   private void recordDeath(DuelRecorder.ActiveDuel duel, int victim) {
      duel.events
         .add(
            new CombatEvent(
               duel.index(this.tick),
               CombatEvent.Type.DEATH,
               1 - victim,
               victim,
               CombatEvent.HitKind.UNKNOWN,
               null,
               true,
               Double.NaN,
               Double.NaN,
               Double.NaN,
               Double.NaN
            )
         );
      duel.winner = 1 - victim;
      duel.endAtTick = this.tick + (long)this.settings.deathTailTicks;
   }

   private void resolveSignals(LocalPlayer player, ClientLevel level) {
      int me = player.getId();
      Iterator<DuelRecorder.DamageSignal> damages = this.damageSignals.iterator();

      while (damages.hasNext()) {
         DuelRecorder.DamageSignal d = damages.next();
         if (d.tick() < this.tick) {
            damages.remove();
            boolean involvesMe = d.victim() == me || d.cause() == me;
            int otherId = d.victim() == me ? d.cause() : d.victim();
            if (involvesMe && otherId >= 0 && otherId != me) {
               if (this.active == null && this.enabled && level.getEntity(otherId) instanceof Player other) {
                  this.start(player, other);
               }

               if (this.active != null && this.active.participantOf(otherId) == 1) {
                  this.recordHit(this.active, d, level);
               }
            }
         }
      }

      this.resolveShieldsAndShots();
      this.resolveNoDamage();
      this.resolveKnockback();
      long keepFrom = this.tick - 3L;
      this.soundSignals.removeIf(s -> s.tick() < keepFrom);
      this.critSignals.removeIf(c -> c.tick() < keepFrom);
      this.motionSignals.removeIf(m -> m.tick() < keepFrom);
   }

   private void recordHit(DuelRecorder.ActiveDuel duel, DuelRecorder.DamageSignal d, ClientLevel level) {
      int attacker = duel.participantOf(d.cause());
      int victim = duel.participantOf(d.victim());
      Entity attackerEntity = level.getEntity(d.cause());
      CombatEvent.HitKind kind;
      boolean confirmed;
      if (d.projectile()) {
         kind = CombatEvent.HitKind.ARROW;
         confirmed = true;
      } else if (attackerEntity instanceof Player) {
         kind = this.classify(duel, attacker, d);
         confirmed = kind != CombatEvent.HitKind.UNKNOWN;
      } else {
         kind = CombatEvent.HitKind.MOB;
         confirmed = true;
      }

      int eventTick = duel.index(d.tick());
      CombatEvent.HitKind predicted = null;
      double range = this.distanceAt(duel, d.tick());
      if (attacker == 0 && !d.projectile()) {
         DuelRecorder.PendingClick click = this.takeClick(duel.ids[1]);
         if (click != null) {
            eventTick = duel.index(click.tick());
            predicted = click.predicted();
            range = click.range();
         }
      }

      duel.events
         .add(new CombatEvent(eventTick, CombatEvent.Type.HIT, attacker, victim, kind, predicted, confirmed, range, Double.NaN, Double.NaN, Double.NaN));
      duel.lastActivityTick = this.tick;
   }

   private CombatEvent.HitKind classify(DuelRecorder.ActiveDuel duel, int attacker, DuelRecorder.DamageSignal d) {
      boolean crit = false;
      boolean knockback = false;
      boolean weak = false;
      boolean strong = false;

      for (DuelRecorder.CritSignal c : this.critSignals) {
         if (c.victim() == d.victim() && c.tick() >= d.tick() && c.tick() <= d.tick() + 1L) {
            crit = true;
         }
      }

      for (DuelRecorder.SoundSignal s : this.soundSignals) {
         if (s.tick() >= d.tick() && s.tick() <= d.tick() + 1L && this.nearestParticipant(duel, s) == attacker) {
            switch (s.kind()) {
               case CRIT:
                  crit = true;
                  break;
               case KNOCKBACK:
                  knockback = true;
                  break;
               case STRONG:
               case SWEEP:
                  strong = true;
                  break;
               case WEAK:
                  weak = true;
            }
         }
      }

      if (crit) {
         return CombatEvent.HitKind.CRIT;
      } else if (knockback) {
         return CombatEvent.HitKind.SPRINT_HIT;
      } else if (weak) {
         return CombatEvent.HitKind.WEAK;
      } else {
         return strong ? CombatEvent.HitKind.STRONG : CombatEvent.HitKind.UNKNOWN;
      }
   }

   private void resolveShieldsAndShots() {
      if (this.active != null) {
         Iterator<DuelRecorder.SoundSignal> it = this.soundSignals.iterator();
         List<DuelRecorder.SoundSignal> claimed = new ArrayList<>();

         while (true) {
            CombatEvent var10000;
            label69:
            while (true) {
               if (!it.hasNext()) {
                  this.soundSignals.removeAll(claimed);
                  return;
               }

               DuelRecorder.SoundSignal s = it.next();
               boolean shieldOrShot = s.kind() == DuelRecorder.AttackSound.SHIELD_BLOCK
                  || s.kind() == DuelRecorder.AttackSound.SHIELD_BREAK
                  || s.kind() == DuelRecorder.AttackSound.SHOOT;
               if (shieldOrShot && s.tick() < this.tick - 1L && !claimed.contains(s)) {
                  it.remove();
                  int p = this.nearestParticipant(this.active, s);
                  if (p >= 0) {
                     int other = 1 - p;
                     int eventTick = this.active.index(s.tick());
                     double range = this.distanceAt(this.active, s.tick());
                     DuelRecorder.SoundSignal melee;
                     switch (s.kind()) {
                        case SHIELD_BREAK:
                           var10000 = new CombatEvent(
                              eventTick,
                              CombatEvent.Type.SHIELD_DISABLED,
                              other,
                              p,
                              CombatEvent.HitKind.UNKNOWN,
                              null,
                              true,
                              range,
                              Double.NaN,
                              Double.NaN,
                              Double.NaN
                           );
                           break label69;
                        case SHOOT:
                           var10000 = new CombatEvent(
                              eventTick,
                              CombatEvent.Type.ARROW_FIRED,
                              p,
                              other,
                              CombatEvent.HitKind.ARROW,
                              null,
                              true,
                              range,
                              Double.NaN,
                              Double.NaN,
                              Double.NaN
                           );
                           break label69;
                        default:
                           melee = null;
                     }

                     for (DuelRecorder.SoundSignal n : this.soundSignals) {
                        if (n.kind() == DuelRecorder.AttackSound.NODAMAGE
                           && Math.abs(n.tick() - s.tick()) <= 1L
                           && this.nearestParticipant(this.active, n) == other) {
                           melee = n;
                           break;
                        }
                     }

                     if (melee != null) {
                        claimed.add(melee);
                        if (other == 0) {
                           DuelRecorder.PendingClick click = this.takeClick(this.active.ids[1]);
                           if (click != null) {
                              eventTick = this.active.index(click.tick());
                           }
                        }
                     }

                     var10000 = new CombatEvent(
                        eventTick,
                        CombatEvent.Type.BLOCKED,
                        other,
                        p,
                        melee != null ? CombatEvent.HitKind.UNKNOWN : CombatEvent.HitKind.ARROW,
                        null,
                        true,
                        range,
                        Double.NaN,
                        Double.NaN,
                        Double.NaN
                     );
                     break;
                  }
               }
            }

            CombatEvent event = var10000;
            this.active.events.add(event);
            this.active.lastActivityTick = this.tick;
         }
      }
   }

   private void resolveNoDamage() {
      if (this.active != null) {
         Iterator<DuelRecorder.SoundSignal> it = this.soundSignals.iterator();

         while (it.hasNext()) {
            DuelRecorder.SoundSignal s = it.next();
            if (s.kind() == DuelRecorder.AttackSound.NODAMAGE && s.tick() < this.tick - 1L) {
               it.remove();
               int attacker = this.nearestParticipant(this.active, s);
               if (attacker >= 0) {
                  int eventTick = this.active.index(s.tick());
                  if (attacker == 0) {
                     DuelRecorder.PendingClick click = this.takeClick(this.active.ids[1]);
                     if (click != null) {
                        eventTick = this.active.index(click.tick());
                     }
                  }

                  this.active
                     .events
                     .add(
                        new CombatEvent(
                           eventTick,
                           CombatEvent.Type.NO_DAMAGE,
                           attacker,
                           1 - attacker,
                           CombatEvent.HitKind.UNKNOWN,
                           null,
                           true,
                           this.distanceAt(this.active, s.tick()),
                           Double.NaN,
                           Double.NaN,
                           Double.NaN
                        )
                     );
                  this.active.lastActivityTick = this.tick;
               }
            }
         }
      }
   }

   private void resolveKnockback() {
      if (this.active != null) {
         Iterator<DuelRecorder.MotionSignal> it = this.motionSignals.iterator();

         while (it.hasNext()) {
            DuelRecorder.MotionSignal m = it.next();
            if (m.tick() < this.tick) {
               int victim = this.active.participantOf(m.entity());
               if (victim < 0) {
                  it.remove();
               } else {
                  int latest = this.active.index(m.tick());
                  int i = this.active.events.size() - 1;

                  while (true) {
                     if (i >= 0) {
                        CombatEvent e = this.active.events.get(i);
                        if (e.type() != CombatEvent.Type.HIT || e.victim() != victim || e.hasKnockback() || latest - e.tick() > 10) {
                           i--;
                           continue;
                        }

                        this.active
                           .events
                           .set(
                              i,
                              new CombatEvent(
                                 e.tick(), e.type(), e.attacker(), e.victim(), e.kind(), e.predictedKind(), e.serverConfirmed(), e.range(), m.x(), m.y(), m.z()
                              )
                           );
                     }

                     it.remove();
                     break;
                  }
               }
            }
         }
      }
   }

   private DuelRecorder.PendingClick takeClick(int targetId) {
      for (int i = 0; i < this.pendingClicks.size(); i++) {
         if (this.pendingClicks.get(i).targetId() == targetId) {
            return this.pendingClicks.remove(i);
         }
      }

      return null;
   }

   private int nearestParticipant(DuelRecorder.ActiveDuel duel, DuelRecorder.SoundSignal s) {
      DuelRecorder.Snapshot snap = this.snapshotAt(s.tick());
      if (snap == null) {
         return -1;
      } else {
         int best = -1;
         double bestDist = this.settings.soundAttributionRadius;

         for (int p = 0; p < 2; p++) {
            ParticipantFrame f = snap.frames().get(duel.ids[p]);
            if (f != null) {
               double dx = f.x() - s.x();
               double dy = f.y() - s.y();
               double dz = f.z() - s.z();
               double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
               if (dist < bestDist) {
                  bestDist = dist;
                  best = p;
               }
            }
         }

         return best;
      }
   }

   private double distanceAt(DuelRecorder.ActiveDuel duel, long atTick) {
      DuelRecorder.Snapshot snap = this.snapshotAt(atTick);
      if (snap == null) {
         return Double.NaN;
      } else {
         ParticipantFrame a = snap.frames().get(duel.ids[0]);
         ParticipantFrame b = snap.frames().get(duel.ids[1]);
         return a != null && b != null ? a.distanceTo(b) : Double.NaN;
      }
   }

   private DuelRecorder.Snapshot snapshotAt(long atTick) {
      DuelRecorder.Snapshot fallback = null;
      Iterator<DuelRecorder.Snapshot> it = this.preRoll.descendingIterator();

      while (it.hasNext()) {
         DuelRecorder.Snapshot s = it.next();
         if (s.tick() <= atTick) {
            return s;
         }

         fallback = s;
      }

      return fallback;
   }

   private void start(LocalPlayer player, LivingEntity opponent) {
      List<DuelRecorder.Snapshot> history = new ArrayList<>();
      Iterator<DuelRecorder.Snapshot> it = this.preRoll.descendingIterator();

      while (it.hasNext()) {
         DuelRecorder.Snapshot s = it.next();
         if (s.tick() < this.tick) {
            long expected = history.isEmpty() ? this.tick - 1L : history.get(history.size() - 1).tick() - 1L;
            if (s.tick() != expected || !s.frames().containsKey(player.getId()) || !s.frames().containsKey(opponent.getId())) {
               break;
            }

            history.add(s);
         }
      }

      history.sort(Comparator.comparingLong(DuelRecorder.Snapshot::tick));
      long firstTick = history.isEmpty() ? this.tick : history.get(0).tick();
      List<ParticipantInfo> participants = List.of(participant(0, player, true), participant(1, opponent, false));
      String id = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date()) + "-" + UUID.randomUUID().toString().substring(0, 6);
      this.active = new DuelRecorder.ActiveDuel(
         id,
         System.currentTimeMillis(),
         player.level().dimension().identifier().toString(),
         participants,
         new int[]{player.getId(), opponent.getId()},
         firstTick,
         this.tick
      );
      ClientLevel level = Minecraft.getInstance().level;
      this.active.context = recordingContext();

      for (DuelRecorder.Snapshot s : history) {
         ParticipantFrame me = s.frames().get(player.getId());
         ParticipantFrame them = s.frames().get(opponent.getId());
         this.active.frames.add(new TickFrame(this.active.frames.size(), List.of(me, them)));
      }

      LOG.info("Vertex: recording fight {} vs {}", participants.get(0).name(), participants.get(1).name());
   }

   private void finish(DuelTrace.EndReason reason) {
      DuelRecorder.ActiveDuel duel = this.active;
      this.active = null;
      this.pendingClicks.clear();
      if (duel != null) {
         boolean anyHit = duel.events.stream().anyMatch(e -> e.type() == CombatEvent.Type.HIT);
         if (anyHit && !duel.frames.isEmpty()) {
            List<TickFrame> frames = duel.frames;
            if (reason == DuelTrace.EndReason.IDLE) {
               int lastEvent = duel.events.stream().mapToInt(CombatEvent::tick).max().orElse(frames.size() - 1);
               int keep = Math.min(frames.size(), lastEvent + 1 + this.settings.trailingTicksAfterLastHit);
               frames = new ArrayList<>(frames.subList(0, keep));
            }

            int lastIndex = frames.size() - 1;
            List<CombatEvent> events = new ArrayList<>();

            for (CombatEvent e : duel.events) {
               if (e.tick() <= lastIndex) {
                  events.add(e);
               }
            }

            events.sort(Comparator.comparingInt(CombatEvent::tick));
            DuelTrace trace = new DuelTrace(
               4,
               duel.id,
               "client",
               duel.startedAt,
               duel.dimension,
               duel.participants,
               List.copyOf(frames),
               List.copyOf(events),
               reason,
               duel.winner,
               null,
               duel.context
            );
            this.analysis.submit(() -> this.analyseAndSave(trace));
         } else {
            LOG.info("Vertex: discarded a fight with no landed hits");
         }
      }
   }

   private static RecordingContext recordingContext() {
      Minecraft mc = Minecraft.getInstance();
      String modVersion = FabricLoader.getInstance().getModContainer("ai-chess-ratings").map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse(null);
      ServerData server = mc.getCurrentServer();
      ClientPacketListener connection = mc.getConnection();
      boolean singleplayer = mc.hasSingleplayerServer();
      return new RecordingContext(
         SharedConstants.getCurrentVersion().name(),
         modVersion,
         !singleplayer && server != null ? server.ip : null,
         connection == null ? null : connection.serverBrand(),
         singleplayer
      );
   }

   private void analyseAndSave(DuelTrace trace) {
      try {
         List<Interaction> interactions = this.detector.detect(trace);
         List<Explanation> explanations = this.explainer.explain(trace, interactions);
         ReplayDocument doc = new ReplayDocument(trace, interactions, explanations, this.explainer.id());
         this.store.save(doc);
         LOG.info("Vertex: saved replay {} ({} interactions)", trace.id(), interactions.size());
         Minecraft.getInstance().execute(() -> this.listeners.forEach(l -> l.accept(doc)));
      } catch (Exception var5) {
         LOG.error("Vertex: failed to analyse/save replay {}", trace.id(), var5);
      }
   }

   private void clearSignals() {
      this.damageSignals.clear();
      this.soundSignals.clear();
      this.critSignals.clear();
      this.motionSignals.clear();
      this.pendingClicks.clear();
   }

   private static final class ActiveDuel {
      final String id;
      final long startedAt;
      final String dimension;
      final List<ParticipantInfo> participants;
      final int[] ids;
      final long firstTick;
      final List<TickFrame> frames = new ArrayList<>();
      final List<CombatEvent> events = new ArrayList<>();
      long lastActivityTick;
      long endAtTick = -1L;
      int winner = -1;
      RecordingContext context;

      ActiveDuel(String id, long startedAt, String dimension, List<ParticipantInfo> participants, int[] ids, long firstTick, long now) {
         this.id = id;
         this.startedAt = startedAt;
         this.dimension = dimension;
         this.participants = participants;
         this.ids = ids;
         this.firstTick = firstTick;
         this.lastActivityTick = now;
      }

      int index(long tick) {
         return (int)Math.max(0L, tick - this.firstTick);
      }

      int participantOf(int entityId) {
         return entityId == this.ids[0] ? 0 : (entityId == this.ids[1] ? 1 : -1);
      }
   }

   private static enum AttackSound {
      CRIT,
      KNOCKBACK,
      STRONG,
      WEAK,
      SWEEP,
      NODAMAGE,
      SHIELD_BLOCK,
      SHIELD_BREAK,
      SHOOT;
   }

   private static record CritSignal(long tick, int victim) {
   }

   private static record DamageSignal(long tick, int victim, int cause, boolean projectile) {
   }

   private static record MotionSignal(long tick, int entity, double x, double y, double z) {
   }

   private static record PendingClick(long tick, int targetId, CombatEvent.HitKind predicted, double range) {
   }

   public static final class Settings {
      public int idleTimeoutTicks = 100;
      public int deathTailTicks = 20;
      public int preRollTicks = 60;
      public int maxTicks = 12000;
      public int trailingTicksAfterLastHit = 40;
      public double nearbyRadius = 12.0;
      public int clickMatchWindowTicks = 20;
      public double soundAttributionRadius = 3.0;
   }

   private static record Snapshot(long tick, Map<Integer, ParticipantFrame> frames) {
   }

   private static record SoundSignal(long tick, DuelRecorder.AttackSound kind, double x, double y, double z) {
   }
}

