package com.sayswear.app;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AppConfigTest {
    @Test void defaultsSelectTheGuiAndActualLocalModelRatherThanDemoMode() {
        AppConfig config = AppConfig.parse(new String[0], Map.of());
        assertFalse(config.cli());
        assertFalse(config.demo());
        assertFalse(config.help());
        assertFalse(config.quietCli());
        assertEquals(URI.create("http://127.0.0.1:8765/decide"), config.endpoint());
        assertEquals("Qwen/Qwen3.5-4B", config.model());
        assertEquals(Duration.ofSeconds(2), config.decisionTimeout());
        assertTrue(config.decisionDescription().contains("Local SemIf"));
    }

    @Test void explicitFrontendFlagsUseTheLastSelectionAndDemoIsClearlyDisclosed() {
        AppConfig cli = AppConfig.parse(new String[]{"--gui", "--cli", "--quiet-cli", "--demo", "--help"}, Map.of());
        assertTrue(cli.cli());
        assertTrue(cli.quietCli());
        assertTrue(cli.demo());
        assertTrue(cli.help());
        assertTrue(cli.decisionDescription().contains("DEMO ONLY"));
        assertTrue(cli.decisionDescription().contains("AI is disabled"));
        assertFalse(AppConfig.parse(new String[]{"--cli", "--gui"}, Map.of()).cli());
        assertTrue(AppConfig.parse(new String[]{"-h"}, Map.of()).help());
    }

    @Test void explicitValuesOverrideEnvironmentWithoutChangingUnspecifiedSettings() {
        Map<String, String> environment = Map.of("SEMIF_ENDPOINT", "http://localhost:8766/decide",
                "DECISION_TIMEOUT_MS", "3000", "SHERPA_MODEL_DIR", "models/from-environment");
        AppConfig inherited = AppConfig.parse(new String[0], environment);
        assertEquals(URI.create(environment.get("SEMIF_ENDPOINT")), inherited.endpoint());
        assertEquals(Duration.ofMillis(3000), inherited.decisionTimeout());
        assertEquals(Path.of("models/from-environment"), inherited.asrModelDirectory());

        AppConfig overridden = AppConfig.parse(new String[]{"--endpoint", "http://[::1]:8767/decide",
                "--decision-timeout-ms", "1750", "--asr-model-dir", "models/explicit"}, environment);
        assertEquals(URI.create("http://[::1]:8767/decide"), overridden.endpoint());
        assertEquals(Duration.ofMillis(1750), overridden.decisionTimeout());
        assertEquals(Path.of("models/explicit"), overridden.asrModelDirectory());
        assertEquals(Duration.ofMillis(900), AppConfig.parse(new String[]{"--decision-timeout-ms", "900"},
                Map.of("DECISION_TIMEOUT_MS", "invalid-overridden-value")).decisionTimeout());
    }

    @Test void timeoutBoundsAreInclusiveAndInvalidValuesDoNotFallBackSilently() {
        for (String boundary : new String[]{"100", "30000"}) {
            assertEquals(Duration.ofMillis(Long.parseLong(boundary)),
                    AppConfig.parse(new String[]{"--decision-timeout-ms", boundary}, Map.of()).decisionTimeout());
        }
        for (String invalid : new String[]{"0", "99", "30001", "-1", "1.5", "abc", "", "9223372036854775808"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> AppConfig.parse(new String[]{"--decision-timeout-ms", invalid}, Map.of()), invalid);
        }
        assertThrows(IllegalArgumentException.class,
                () -> AppConfig.parse(new String[0], Map.of("DECISION_TIMEOUT_MS", "not-an-integer")));
    }

    @Test void decisionEndpointRequiresHttpHostAndNoEmbeddedCredentials() {
        for (String valid : new String[]{"http://127.0.0.1:8765/decide", "http://localhost:8765/decide", "http://[::1]:8765/decide"}) {
            assertEquals(URI.create(valid), AppConfig.parse(new String[]{"--endpoint", valid}, Map.of()).endpoint());
        }
        for (String invalid : new String[]{"file:///tmp/model", "https://localhost/decide", "/decide",
                "http:///decide", "http://user:secret@localhost/decide", "http://bad host/decide"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> AppConfig.parse(new String[]{"--endpoint", invalid}, Map.of()), invalid);
        }
    }

    @Test void unsupportedOptionsAndMissingValuesAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> AppConfig.parse(new String[]{"--unknown"}, Map.of()));
        for (String option : new String[]{"--endpoint", "--decision-timeout-ms", "--asr-model-dir"}) {
            IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                    () -> AppConfig.parse(new String[]{option}, Map.of()));
            assertTrue(failure.getMessage().contains(option));
        }
    }
}
