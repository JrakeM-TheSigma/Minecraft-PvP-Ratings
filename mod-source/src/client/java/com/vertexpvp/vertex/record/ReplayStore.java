package com.vertexpvp.vertex.record;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.vertexpvp.vertex.core.ReplayCodec;
import com.vertexpvp.vertex.core.ReplayDocument;
import com.vertexpvp.vertex.core.detect.Interaction;
import com.vertexpvp.vertex.core.detect.InteractionDetector;
import com.vertexpvp.vertex.core.explain.RuleBasedExplainer;
import com.vertexpvp.vertex.core.explain.SummaryBuilder;
import com.vertexpvp.vertex.core.trace.DuelTrace;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class ReplayStore {
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
   private static final String INDEX = "index.json";
   private final Path dir;

   public ReplayStore(Path dir) {
      this.dir = dir;
   }


   public Path directory() {
      return this.dir;
   }

   public synchronized void save(ReplayDocument doc) throws IOException {
      Files.createDirectories(this.dir);
      Files.write(this.dir.resolve(doc.trace().id() + ".json.gz"), ReplayCodec.encode(doc));
      DuelTrace trace = doc.trace();
      int me = Math.max(0, trace.recorderIndex());
      SummaryBuilder.Summary s = SummaryBuilder.forParticipant(doc, me);
      List<ReplayStore.Entry> entries = new ArrayList<>(this.readIndex());
      entries.removeIf(e -> e.id().equals(trace.id()));
      entries.add(
         new ReplayStore.Entry(
            trace.id(),
            trace.startedAtEpochMs(),
            trace.participants().get(trace.opponentOf(me)).name(),
            s.hitsLanded(),
            s.hitsTaken(),
            s.result(),
            trace.hasArena()
         )
      );
      Files.writeString(this.dir.resolve("index.json"), GSON.toJson(entries), StandardCharsets.UTF_8);
   }

   public synchronized Optional<ReplayDocument> load(String id) {
      if (!id.matches("[A-Za-z0-9_-]+")) {
         return Optional.empty();
      } else {
         Path file = this.dir.resolve(id + ".json.gz");
         if (!Files.exists(file)) {
            return Optional.empty();
         } else {
            try {
               return Optional.of(current(ReplayCodec.decode(Files.readAllBytes(file))));
            } catch (RuntimeException | IOException var4) {
               return Optional.empty();
            }
         }
      }
   }

   private static ReplayDocument current(ReplayDocument doc) {
      if ("rules-v8".equals(doc.explainerId())) {
         return doc;
      } else {
         List<Interaction> interactions = new InteractionDetector().detect(doc.trace());
         return new ReplayDocument(doc.trace(), interactions, new RuleBasedExplainer().explain(doc.trace(), interactions), "rules-v8");
      }
   }

   public synchronized List<ReplayStore.Entry> list() {
      List<ReplayStore.Entry> entries = new ArrayList<>(this.readIndex());
      entries.sort(Comparator.comparingLong(ReplayStore.Entry::startedAtEpochMs).reversed());
      return entries;
   }

   public Optional<ReplayStore.Entry> latest() {
      List<ReplayStore.Entry> entries = this.list();
      return entries.isEmpty() ? Optional.empty() : Optional.of(entries.get(0));
   }

   private List<ReplayStore.Entry> readIndex() {
      Path file = this.dir.resolve("index.json");
      if (!Files.exists(file)) {
         return List.of();
      } else {
         try {
            List<ReplayStore.Entry> entries = (List<ReplayStore.Entry>)GSON.fromJson(
               Files.readString(file, StandardCharsets.UTF_8), (new TypeToken<List<ReplayStore.Entry>>() {
                  {
                     Objects.requireNonNull(ReplayStore.this);
                  }
               }).getType()
            );
            return entries == null ? List.of() : entries;
         } catch (RuntimeException | IOException var3) {
            return List.of();
         }
      }
   }

   public static record Entry(String id, long startedAtEpochMs, String opponent, int hitsLanded, int hitsTaken, String result, boolean hasArena) {
   }
}
