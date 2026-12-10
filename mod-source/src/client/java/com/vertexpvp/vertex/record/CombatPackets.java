package com.vertexpvp.vertex.record;

import net.minecraft.resources.Identifier;

public final class CombatPackets {
   private static volatile DuelRecorder recorder;

   private CombatPackets() {
   }

   public static void bind(DuelRecorder r) {
      recorder = r;
   }

   public static void damage(int victimId, int causeId, int directId) {
      DuelRecorder r = recorder;
      if (r != null) {
         r.onDamagePacket(victimId, causeId, directId);
      }
   }

   public static void animate(int entityId, int action) {
      DuelRecorder r = recorder;
      if (r != null) {
         r.onAnimatePacket(entityId, action);
      }
   }

   public static void sound(Identifier soundId, double x, double y, double z) {
      DuelRecorder r = recorder;
      if (r != null) {
         r.onSoundPacket(soundId, x, y, z);
      }
   }

   public static void motion(int entityId, double x, double y, double z) {
      DuelRecorder r = recorder;
      if (r != null) {
         r.onMotionPacket(entityId, x, y, z);
      }
   }
}
