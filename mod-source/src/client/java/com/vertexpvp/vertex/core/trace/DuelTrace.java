package com.vertexpvp.vertex.core.trace;

import java.util.List;

public record DuelTrace(
   int formatVersion,
   String id,
   String source,
   long startedAtEpochMs,
   String dimension,
   List<ParticipantInfo> participants,
   List<TickFrame> frames,
   List<CombatEvent> events,
   DuelTrace.EndReason endReason,
   int winner,
   Arena arena,
   RecordingContext context
) {
   public static final int FORMAT_VERSION = 4;

   public DuelTrace(
      int formatVersion,
      String id,
      String source,
      long startedAtEpochMs,
      String dimension,
      List<ParticipantInfo> participants,
      List<TickFrame> frames,
      List<CombatEvent> events,
      DuelTrace.EndReason endReason,
      int winner,
      Arena arena
   ) {
      this(formatVersion, id, source, startedAtEpochMs, dimension, participants, frames, events, endReason, winner, arena, null);
   }

   public boolean hasArena() {
      return this.arena != null && !this.arena.columns().isEmpty();
   }

   public int lastTick() {
      return this.frames.size() - 1;
   }

   public TickFrame frame(int tick) {
      if (this.frames.isEmpty()) {
         throw new IllegalStateException("trace has no frames");
      } else {
         return this.frames.get(Math.max(0, Math.min(tick, this.frames.size() - 1)));
      }
   }

   public ParticipantFrame state(int tick, int participant) {
      return this.frame(tick).of(participant);
   }

   public int opponentOf(int participant) {
      return participant == 0 ? 1 : 0;
   }

   public int recorderIndex() {
      for (ParticipantInfo info : this.participants) {
         if (info.recorder()) {
            return info.index();
         }
      }

      return -1;
   }

   public static enum EndReason {
      IDLE,
      DEATH,
      DISCONNECT,
      OPPONENT_LOST,
      MAX_LENGTH,
      STOPPED;
   }
}
