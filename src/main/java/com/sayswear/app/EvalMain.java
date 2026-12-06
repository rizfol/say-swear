package com.sayswear.app;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sayswear.agent.DecisionModel;
import com.sayswear.agent.OpenJevAdapter;
import com.sayswear.agent.VoiceCommandAgent;
import com.sayswear.game.GameModel;
import com.sayswear.game.GameSnapshot;
import com.sayswear.view.GameView;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Course protocol: one UTF-8 JSON line per input and one controller per Case. */
public final class EvalMain {
    private static final ObjectMapper JSON = new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final int TICKS_PER_MOVEMENT = 25;
    private static final double TICK_SECONDS = 0.016;

    private EvalMain() { }

    public static void main(String[] args) {
        if (args.length != 1 || !"--eval-session".equals(args[0])) {
            System.err.println("Usage: java -jar my-agent.jar --eval-session");
            System.exit(2);
        }
        try {
            AppConfig config = AppConfig.parse(new String[0]);
            var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
            var output = new PrintWriter(System.out, true, StandardCharsets.UTF_8);
            run(input, output, new OpenJevAdapter(config.endpoint(), config.model(), config.decisionTimeout()),
                    config.decisionTimeout());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            System.err.println("Evaluation session interrupted.");
            System.exit(1);
        } catch (Exception exception) {
            // Parsing errors may contain request material, including the per-input OTLP lease.
            System.err.println("Evaluation session failed: " + exception.getClass().getSimpleName());
            System.exit(1);
        }
    }

    static void run(BufferedReader input, PrintWriter output, DecisionModel model, Duration deadline) throws Exception {
        var view = new EvalView();
        try (var controller = new ApplicationController(new GameModel(), view,
                new VoiceCommandAgent(model, deadline), false)) {
            controller.start();
            waitForLoop(controller.barrier());
            String line;
            while ((line = input.readLine()) != null) {
                JsonNode request = JSON.readTree(line);
                String id = requiredText(request, "id");
                String command = requiredText(request, "input").strip();
                view.beginInput();
                switch (command.toLowerCase(Locale.ROOT)) {
                    case "/state" -> view.showMessage("Current game state.");
                    case "/pause" -> controller.pauseControls();
                    case "/restart" -> controller.restart();
                    case "/help" -> view.showMessage("Give a movement instruction, or use /state, /pause, or /restart.");
                    default -> {
                        if (command.startsWith("/")) {
                            view.showMessage("Unknown session command. Use /help.");
                        } else {
                            controller.submitTextCommand(command);
                            view.awaitFeedback(deadline);
                            // A fixed window makes turns independent of model latency and judge delays.
                            for (int tick = 0; tick < TICKS_PER_MOVEMENT; tick++) {
                                waitForLoop(controller.advanceSimulation(TICK_SECONDS));
                            }
                        }
                    }
                }
                waitForLoop(controller.barrier());
                String answer = view.answer(controller.getSnapshot());
                output.println(JSON.writeValueAsString(Map.of("id", id, "output", answer,
                        "telemetry_export_ok", false)));
                if (output.checkError()) throw new IOException("Response pipe closed.");
            }
        }
    }

    private static String requiredText(JsonNode request, String field) {
        JsonNode value = request == null ? null : request.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw new IllegalArgumentException("Missing text field: " + field);
        }
        return value.textValue();
    }

    private static void waitForLoop(CompletableFuture<Void> done) throws Exception {
        done.get(5, TimeUnit.SECONDS);
    }

    private static final class EvalView implements GameView {
        private final List<String> messages = new ArrayList<>();
        private volatile CompletableFuture<Void> feedback;

        void beginInput() {
            messages.clear();
            feedback = new CompletableFuture<>();
        }

        @Override public void render(GameSnapshot snapshot) { }

        @Override public void showMessage(String message) {
            messages.add(message);
            feedback.complete(null);
        }

        void awaitFeedback(Duration deadline) throws Exception {
            feedback.get(deadline.toMillis() + 3000, TimeUnit.MILLISECONDS);
        }

        String answer(GameSnapshot snapshot) {
            return String.join("\n", messages) + String.format(Locale.ROOT,
                    "\nState: %s | held: %s | position: (%.2f, %.2f) | velocity: (%.2f, %.2f)",
                    snapshot.status(), snapshot.heldDirections().stream().sorted().toList(),
                    snapshot.position().x(), snapshot.position().y(), snapshot.velocity().x(), snapshot.velocity().y());
        }
    }
}
