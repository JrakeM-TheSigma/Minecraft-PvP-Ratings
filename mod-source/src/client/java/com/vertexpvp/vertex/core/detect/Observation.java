package com.vertexpvp.vertex.core.detect;

public record Observation(int tick, Technique technique, int actor, boolean inferred, String detail) {
}
