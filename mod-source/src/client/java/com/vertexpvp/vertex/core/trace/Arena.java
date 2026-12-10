package com.vertexpvp.vertex.core.trace;

import java.util.List;

public record Arena(List<ArenaColumn> columns) {
   public String blockAt(int x, int y, int z) {
      for (ArenaColumn c : this.columns) {
         String s = c.blockAt(x, y, z);
         if (s != null) {
            return s;
         }
      }

      return null;
   }

   public long nonAirBlocks() {
      long n = 0L;

      for (ArenaColumn c : this.columns) {
         for (String s : c.decode()) {
            if (!s.equals("minecraft:air")) {
               n++;
            }
         }
      }

      return n;
   }
}
