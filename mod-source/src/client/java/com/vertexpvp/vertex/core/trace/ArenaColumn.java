package com.vertexpvp.vertex.core.trace;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public record ArenaColumn(int chunkX, int chunkZ, int minY, int height, List<String> palette, int[] runs) {
   public static final String AIR = "minecraft:air";

   public static ArenaColumn encode(int chunkX, int chunkZ, int minY, int height, String[] states) {
      if (states.length != 256 * height) {
         throw new IllegalArgumentException("expected " + 256 * height + " states, got " + states.length);
      } else {
         List<String> palette = new ArrayList<>();
         Map<String, Integer> index = new HashMap<>();
         List<Integer> runs = new ArrayList<>();
         int current = -1;
         int count = 0;

         for (String s : states) {
            int id = index.computeIfAbsent(s == null ? "minecraft:air" : s, k -> {
               palette.add(k);
               return palette.size() - 1;
            });
            if (id == current) {
               count++;
            } else {
               if (count > 0) {
                  runs.add(current);
                  runs.add(count);
               }

               current = id;
               count = 1;
            }
         }

         if (count > 0) {
            runs.add(current);
            runs.add(count);
         }

         return new ArenaColumn(chunkX, chunkZ, minY, height, List.copyOf(palette), runs.stream().mapToInt(Integer::intValue).toArray());
      }
   }

   public String[] decode() {
      String[] states = new String[256 * this.height];
      int pos = 0;

      for (int i = 0; i + 1 < this.runs.length; i += 2) {
         String s = this.palette.get(this.runs[i]);

         for (int n = 0; n < this.runs[i + 1] && pos < states.length; n++) {
            states[pos++] = s;
         }
      }

      while (pos < states.length) {
         states[pos++] = "minecraft:air";
      }

      return states;
   }

   public static int indexOf(int localX, int y, int localZ, int minY) {
      return ((y - minY) * 16 + localZ) * 16 + localX;
   }

   public String blockAt(int x, int y, int z) {
      return Math.floorDiv(x, 16) == this.chunkX && Math.floorDiv(z, 16) == this.chunkZ && y >= this.minY && y < this.minY + this.height
         ? this.decode()[indexOf(Math.floorMod(x, 16), y, Math.floorMod(z, 16), this.minY)]
         : null;
   }

   public boolean allAir() {
      return this.palette.size() == 1 && this.palette.get(0).equals("minecraft:air");
   }
}
