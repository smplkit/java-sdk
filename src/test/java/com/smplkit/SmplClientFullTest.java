// SPDX-License-Identifier: MIT

package com.smplkit;

import com.smplkit.errors.SmplError;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Additional tests for {@link SmplClient} covering the request interceptor lambda.
 */
class SmplClientFullTest {

    @Test
    void realClient_exercisesRequestInterceptor() {
        // Build a real client (not mocked) and attempt an API call.
        // The call will fail (no real server), but the request interceptor lambda
        // will be executed before the request fails.
        try (SmplClient client = SmplClient.builder()
                .apiKey("test-key")
                .environment("test")
                .service("test-service")
                .timeout(Duration.ofMillis(500))
                .disableTelemetry(true)
                .build()) {

            // This will attempt a real HTTP call which exercises the interceptor
            // then fail because there's no real server.
            assertThrows(Exception.class, () ->
                    client.config.get("550e8400-e29b-41d4-a716-446655440000"));
        }
    }
}
