package com.vertexpvp.vertex.core.trace;

import java.util.List;

public record ParticipantFrame(
   double x,
   double y,
   double z,
   float yaw,
   float pitch,
   float headYaw,
   float bodyYaw,
   double vx,
   double vy,
   double vz,
   boolean onGround,
   boolean sprinting,
   boolean sneaking,
   ControlInput input,
   float health,
   float attackStrength,
   double fallDistance,
   boolean swingStart,
   int hurtTime,
   String mainHand,
   boolean mainHandFoil,
   String offHand,
   List<String> armor,
   float absorption,
   boolean usingItem,
   Integer selectedSlot,
   Integer pingMs,
   List<EffectState> effects,
   Boolean blocking,
   String useItem,
   Integer useTicks,
   Float shieldCooldown,
   Boolean crossbowLoaded
) {
   public ParticipantFrame(
      double x,
      double y,
      double z,
      float yaw,
      float pitch,
      float headYaw,
      float bodyYaw,
      double vx,
      double vy,
      double vz,
      boolean onGround,
      boolean sprinting,
      boolean sneaking,
      ControlInput input,
      float health,
      float attackStrength,
      double fallDistance,
      boolean swingStart,
      int hurtTime,
      String mainHand,
      boolean mainHandFoil,
      String offHand,
      List<String> armor,
      float absorption,
      boolean usingItem,
      Integer selectedSlot,
      Integer pingMs,
      List<EffectState> effects
   ) {
      this(
         x,
         y,
         z,
         yaw,
         pitch,
         headYaw,
         bodyYaw,
         vx,
         vy,
         vz,
         onGround,
         sprinting,
         sneaking,
         input,
         health,
         attackStrength,
         fallDistance,
         swingStart,
         hurtTime,
         mainHand,
         mainHandFoil,
         offHand,
         armor,
         absorption,
         usingItem,
         selectedSlot,
         pingMs,
         effects,
         null,
         null,
         null,
         null,
         null
      );
   }

   public ParticipantFrame(
      double x,
      double y,
      double z,
      float yaw,
      float pitch,
      float headYaw,
      float bodyYaw,
      double vx,
      double vy,
      double vz,
      boolean onGround,
      boolean sprinting,
      boolean sneaking,
      ControlInput input,
      float health,
      float attackStrength,
      double fallDistance,
      boolean swingStart,
      int hurtTime,
      String mainHand,
      boolean mainHandFoil
   ) {
      this(
         x,
         y,
         z,
         yaw,
         pitch,
         headYaw,
         bodyYaw,
         vx,
         vy,
         vz,
         onGround,
         sprinting,
         sneaking,
         input,
         health,
         attackStrength,
         fallDistance,
         swingStart,
         hurtTime,
         mainHand,
         mainHandFoil,
         null,
         null,
         0.0F,
         false,
         null,
         null,
         null,
         null,
         null,
         null,
         null,
         null
      );
   }

   public ParticipantFrame(
      double x,
      double y,
      double z,
      float yaw,
      float pitch,
      float headYaw,
      float bodyYaw,
      double vx,
      double vy,
      double vz,
      boolean onGround,
      boolean sprinting,
      boolean sneaking,
      ControlInput input,
      float health,
      float attackStrength,
      double fallDistance,
      boolean swingStart,
      int hurtTime
   ) {
      this(
         x,
         y,
         z,
         yaw,
         pitch,
         headYaw,
         bodyYaw,
         vx,
         vy,
         vz,
         onGround,
         sprinting,
         sneaking,
         input,
         health,
         attackStrength,
         fallDistance,
         swingStart,
         hurtTime,
         null,
         false
      );
   }

   public boolean holdsShield() {
      return "minecraft:shield".equals(this.mainHand) || "minecraft:shield".equals(this.offHand);
   }

   public boolean holdsAxe() {
      return this.mainHand != null && this.mainHand.endsWith("_axe");
   }

   public boolean holdsSword() {
      return this.mainHand != null && this.mainHand.endsWith("_sword");
   }

   public boolean ascending() {
      return !this.onGround && this.vy > 0.0;
   }

   public boolean descending() {
      return !this.onGround && this.vy < 0.0;
   }

   public double horizontalSpeed() {
      return Math.sqrt(this.vx * this.vx + this.vz * this.vz);
   }

   public double horizontalDistanceTo(ParticipantFrame other) {
      double dx = other.x - this.x;
      double dz = other.z - this.z;
      return Math.sqrt(dx * dx + dz * dz);
   }

   public double distanceTo(ParticipantFrame other) {
      double dx = other.x - this.x;
      double dy = other.y - this.y;
      double dz = other.z - this.z;
      return Math.sqrt(dx * dx + dy * dy + dz * dz);
   }

   public double radialSpeedToward(ParticipantFrame other) {
      double dx = other.x - this.x;
      double dz = other.z - this.z;
      double len = Math.sqrt(dx * dx + dz * dz);
      return len < 1.0E-6 ? 0.0 : (this.vx * dx + this.vz * dz) / len;
   }
}
