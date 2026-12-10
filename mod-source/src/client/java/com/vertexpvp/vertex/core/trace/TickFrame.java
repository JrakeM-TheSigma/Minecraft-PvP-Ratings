package com.vertexpvp.vertex.core.trace;

import java.util.List;

public record TickFrame(int tick, List<ParticipantFrame> participants) {
   public ParticipantFrame of(int participantIndex) {
      return this.participants.get(participantIndex);
   }
}
