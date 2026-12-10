package com.vertexpvp.vertex.core.trace;

public record ParticipantInfo(int index, String name, boolean player, String entityType, boolean recorder, String uuid, String skin, String skinSignature) {
   public ParticipantInfo(int index, String name, boolean player, String entityType, boolean recorder) {
      this(index, name, player, entityType, recorder, null, null, null);
   }

   public ParticipantInfo withoutIdentity() {
      return new ParticipantInfo(this.index, this.name, this.player, this.entityType, this.recorder, null, null, null);
   }
}
