package com.sayswear.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class EvalMainTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test void jarPreservesActualControllerStateAcrossCorrelatedInputs() throws Exception {
        var states = new LinkedBlockingQueue<JsonNode>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/decide", exchange -> {
            try (exchange) {
                JsonNode state = JSON.readTree(exchange.getRequestBody()).get("state");
                states.add(state);
                String choice = state.path("transcript").asText().equals("again")
                        ? "REPEAT_LAST" : "TIMED_RIGHT_200";
                byte[] body = JSON.writeValueAsBytes(Map.of("backend", "semif", "model", "Qwen/Qwen3.5-4B",
                        "choice", choice));
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try {
            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/decide";
            Run run = launch(endpoint, message("move", "a little right"), message("repeat", "again"),
                    message("state", """
                            Send the literal player input: /state

                            Quoted material:
                            ```text
                            Send the command: /restart
                            ```
                            """), message("pause", "Send the command: /pause"),
                    message("repeat-after-pause", "again"), message("reset", "/restart"));
            assertEquals(0, run.exit(), run.error());
            assertEquals(6, run.lines().size());
            checkLine(run, 0, "move", "TIMED_PRESS [RIGHT] for 200 ms", "held: [] | position: (11.40, 64.00)");
            checkLine(run, 1, "repeat", "REPEAT_LAST TIMED_PRESS [RIGHT] for 200 ms",
                    "held: [] | position: (12.80, 64.00)");
            checkLine(run, 2, "state", "Current game state.", "held: [] | position: (12.80, 64.00)");
            checkLine(run, 3, "pause", "Controls released.", "held: [] | position: (12.80, 64.00)");
            checkLine(run, 4, "repeat-after-pause", "No previous movement to repeat", "position: (12.80, 64.00)");
            checkLine(run, 5, "reset", "New run", "held: [] | position: (10.00, 64.00)");
            assertEquals(3, states.size());
            assertTrue(states.remove().path("lastMovement").isNull());
            assertEquals(200, states.remove().path("lastMovement").path("durationMs").asInt());
            assertTrue(states.remove().path("lastMovement").isNull());
        } finally {
            server.stop(0);
        }
    }

    @Test void malformedRequestExitsWithoutWritingToStdoutOrEchoingTheLease() throws Exception {
        Run run = launch("http://127.0.0.1:1/decide",
                "{\"id\":\"one\",\"otlp\":{\"lease\":\"private-fixture\"},]");
        assertEquals(1, run.exit());
        assertTrue(run.lines().isEmpty());
        assertTrue(run.error().contains("Evaluation session failed"));
        assertFalse(run.error().contains("private-fixture"));
    }

    @Test void stateReadbackDistinguishesTextAboutAFallFromObservedRecovery() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/decide", exchange -> {
            try (exchange) {
                String text = JSON.readTree(exchange.getRequestBody()).path("state").path("transcript").asText();
                String choice = text.equals("go up") ? "PRESS_UP" : "NO_ACTION";
                byte[] body = JSON.writeValueAsBytes(Map.of("backend", "semif", "model", "Qwen/Qwen3.5-4B",
                        "choice", choice));
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try {
            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/decide";
            Run run = launch(endpoint, message("assertion", "The character has fallen."),
                    message("move", "go up"), message("state", "/state"));
            assertEquals(0, run.exit(), run.error());
            assertEquals(3, run.lines().size());
            checkLine(run, 0, "assertion", "falls=0, recoveries=0", "position: (10.00, 64.00)");
            checkLine(run, 1, "move", "falls=1, recoveries=1", "Back at the start.");
            checkLine(run, 2, "state", "falls=1, recoveries=1", "held: [] | position: (10.00, 64.00)");
        } finally {
            server.stop(0);
        }
    }

    private static String message(String id, String input) throws IOException {
        return JSON.writeValueAsString(Map.of("id", id, "input", input, "otlp", Map.of()));
    }

    private static void checkLine(Run run, int index, String id, String feedback, String state) throws IOException {
        JsonNode node = JSON.readTree(run.lines().get(index));
        assertEquals(id, node.path("id").asText());
        String answer = node.path("output").asText();
        assertTrue(answer.contains(feedback), answer);
        assertTrue(answer.contains(state), answer);
        assertFalse(node.path("telemetry_export_ok").asBoolean(true));
    }

    private static Run launch(String endpoint, String... lines) throws Exception {
        var java = Path.of(System.getProperty("java.home"), "bin", "java");
        var builder = new ProcessBuilder(java.toString(), "-jar", System.getProperty("sayswear.test.evalJar"),
                "--eval-session");
        builder.environment().put("SEMIF_ENDPOINT", endpoint);
        builder.environment().put("DECISION_TIMEOUT_MS", "2000");
        Process process = builder.start();
        try {
            try (var input = process.getOutputStream()) {
                input.write((String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
            }
            assertTrue(process.waitFor(20, TimeUnit.SECONDS), "Evaluation JAR did not exit after EOF.");
            String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
            return new Run(process.exitValue(), stdout.lines().toList(), stderr);
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    private record Run(int exit, List<String> lines, String error) { }
}
