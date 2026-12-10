package name.modid.client.combat;

import com.vertexpvp.vertex.core.ReplayDocument;
import com.vertexpvp.vertex.core.coach.Coach;
import com.vertexpvp.vertex.core.coach.Insight;
import com.vertexpvp.vertex.core.coach.PatternMiner;
import com.vertexpvp.vertex.core.explain.RuleBasedExplainer;
import com.vertexpvp.vertex.core.trace.CombatEvent;
import com.vertexpvp.vertex.core.trace.ParticipantFrame;
import com.vertexpvp.vertex.record.CombatPackets;
import com.vertexpvp.vertex.record.DuelRecorder;
import com.vertexpvp.vertex.record.ReplayStore;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public final class VertexRecording {
    private VertexRecording() {}

    public static void initialize() {
        var store = new ReplayStore(FabricLoader.getInstance().getGameDir().resolve("vertex-replays"));
        var recorder = new DuelRecorder(store, new RuleBasedExplainer());
        CombatPackets.bind(recorder);
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> recorder.setEnabled(true));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            recorder.onDisconnect();
            recorder.setEnabled(false);
        });
        ClientTickEvents.END_CLIENT_TICK.register(recorder::onEndClientTick);
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            var local = Minecraft.getInstance().player;
            if (level.isClientSide() && local != null && local == player) recorder.onLocalAttack(local, entity);
            return InteractionResult.PASS;
        });
        recorder.addListener(replay -> {
            var client = Minecraft.getInstance();
            var connection = client.getConnection();
            if (connection == null) return;
            CompletableFuture.supplyAsync(() -> review(replay)).thenAccept(lines -> client.execute(() -> {
                if (client.getConnection() != connection || client.player == null) return;
                client.player.displayClientMessage(Component.literal("Vertex fight saved. /vertex review"), false);
                lines.forEach(line -> client.player.displayClientMessage(Component.literal("Vertex: " + line), false));
            }));
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(literal("vertex")
                .then(literal("record")
                        .executes(context -> {
                            String state = recorder.isRecordingFight() ? "fight in progress" : recorder.isEnabled() ? "ready" : "off";
                            context.getSource().sendFeedback(Component.literal("Vertex recording: " + state));
                            return 1;
                        })
                        .then(literal("on").executes(context -> {
                            recorder.setEnabled(true);
                            context.getSource().sendFeedback(Component.literal("Vertex recording ready. Fight another player to start."));
                            return 1;
                        }))
                        .then(literal("off").executes(context -> {
                            recorder.setEnabled(false);
                            context.getSource().sendFeedback(Component.literal("Vertex recording off."));
                            return 1;
                        })))
                .then(literal("review").executes(context -> {
                    var source = context.getSource();
                    var client = Minecraft.getInstance();
                    var connection = client.getConnection();
                    CompletableFuture.supplyAsync(() -> store.latest()
                            .flatMap(entry -> store.load(entry.id()))
                            .map(VertexRecording::review)
                            .orElseGet(() -> List.of("No recorded fights yet.")))
                            .thenAccept(lines -> client.execute(() -> {
                                if (client.getConnection() != connection) return;
                                if (lines.isEmpty()) source.sendFeedback(Component.literal("No supported sword corrections in this fight."));
                                else lines.forEach(line -> source.sendFeedback(Component.literal("Vertex: " + line)));
                            }));
                    return 1;
                }))));
    }

    static List<String> review(ReplayDocument replay) {
        var trace = replay.trace();
        if (trace.participants().size() != 2 || trace.participants().stream().anyMatch(player -> !player.player())) return List.of();
        // Respawn items in the recording's tail are outside the completed duel.
        int deathTick = trace.events().stream()
                .filter(event -> event.type() == CombatEvent.Type.DEATH)
                .mapToInt(CombatEvent::tick).min().orElse(Integer.MAX_VALUE);
        int lastCombatEvent = trace.events().stream().mapToInt(CombatEvent::tick).max().orElse(Integer.MAX_VALUE);
        boolean[] usedSword = new boolean[2];
        for (var tick : trace.frames()) {
            if (tick.tick() > deathTick) break;
            for (int index = 0; index < 2; index++) {
                ParticipantFrame frame = tick.of(index);
                if (!empty(frame.offHand())) return List.of();
                String mainHand = frame.mainHand();
                if (empty(mainHand)) continue;
                // Some servers hand out menu paper before the opponent entity disappears.
                if (tick.tick() > lastCombatEvent && "minecraft:paper".equals(mainHand)) continue;
                if (mainHand == null || !mainHand.endsWith("_sword")) return List.of();
                usedSword[index] = true;
            }
        }
        if (!usedSword[0] || !usedSword[1]) return List.of();
        Coach coach = Coach.get();
        if (!coach.trained()) return List.of();
        var families = new HashSet<String>();
        return PatternMiner.mine(trace, replay.interactions()).stream()
                .filter(insight -> insight.polarity() == Insight.Polarity.FIX)
                .sorted(Comparator.<Insight>comparingDouble(coach::score).reversed())
                .filter(insight -> families.add(insight.kind().split(":", 2)[0]))
                .limit(3).map(Insight::headline).toList();
    }

    private static boolean empty(String item) {
        return item != null && (item.isEmpty() || item.equals("minecraft:air"));
    }
}
