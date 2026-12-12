// SPDX-License-Identifier: MIT

package com.smplkit.config;

import com.smplkit.internal.generated.config.api.ConfigsApi;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@code client.subscribe(id)} returns a live, read-only, identity-stable
 * {@link LiveConfigProxy} backed by the resolved-config cache.
 */
class LiveConfigProxyTest {

    private ConfigClient newClient() {
        ConfigsApi api = org.mockito.Mockito.mock(ConfigsApi.class);
        ConfigClient client = new ConfigClient(api, java.net.http.HttpClient.newHttpClient(), "test-key");
        client.setEnvironment("staging");
        // Mark connected so subscribe() reads the seeded cache without doing I/O.
        try {
            Field f = ConfigClient.class.getDeclaredField("connected");
            f.setAccessible(true);
            f.set(client, true);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return client;
    }

    private void seedCache(ConfigClient client, String id, Map<String, Object> values) {
        try {
            Field f = ConfigClient.class.getDeclaredField("configCache");
            f.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<String, Map<String, Object>> cache = (Map<String, Map<String, Object>>) f.get(client);
            cache.put(id, values);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    void subscribe_returnsLiveProxy_dictLikeReads() {
        ConfigClient client = newClient();
        seedCache(client, "user-svc", Map.of(
                "database.host", "prod-db",
                "max_retries", 5));

        LiveConfigProxy proxy = client.subscribe("user-svc");
        assertEquals("prod-db", proxy.get("database.host"));
        assertEquals(5, proxy.get("max_retries"));
        assertNull(proxy.get("missing_key"));
        assertEquals("default", proxy.getOrDefault("missing_key", "default"));
        assertTrue(proxy.containsKey("database.host"));
        assertEquals(2, proxy.size());
        assertFalse(proxy.isEmpty());
    }

    @Test
    void subscribe_unknownConfig_throwsNotFound() {
        ConfigClient client = newClient();
        assertThrows(com.smplkit.errors.NotFoundError.class,
                () -> client.subscribe("nope"));
    }

    @Test
    void subscribe_isIdentityStable() {
        ConfigClient client = newClient();
        seedCache(client, "user-svc", Map.of("k", "v"));

        LiveConfigProxy a = client.subscribe("user-svc");
        LiveConfigProxy b = client.subscribe("user-svc");
        assertSame(a, b, "Proxy must be identity-stable across calls");
    }

    @Test
    void proxy_picksUpCacheUpdates_withoutReFetching() {
        ConfigClient client = newClient();
        Map<String, Object> initial = new HashMap<>();
        initial.put("max_retries", 3);
        seedCache(client, "user-svc", initial);

        LiveConfigProxy proxy = client.subscribe("user-svc");
        assertEquals(3, proxy.get("max_retries"));

        seedCache(client, "user-svc", Map.of("max_retries", 7));
        assertEquals(7, proxy.get("max_retries"));
    }

    @Test
    void proxy_isReadOnly_mutationsRaise() {
        ConfigClient client = newClient();
        seedCache(client, "user-svc", Map.of("k", "v"));
        LiveConfigProxy proxy = client.subscribe("user-svc");

        UnsupportedOperationException put = assertThrows(
                UnsupportedOperationException.class, () -> proxy.put("x", "y"));
        assertTrue(put.getMessage().contains("read-only"));

        assertThrows(UnsupportedOperationException.class, () -> proxy.remove("k"));
        assertThrows(UnsupportedOperationException.class, () -> proxy.clear());
        assertThrows(UnsupportedOperationException.class, () -> proxy.putAll(Map.of("a", "b")));
    }

    @Test
    void proxy_onChange_delegatesToClient_globalForm() {
        ConfigClient client = newClient();
        seedCache(client, "user-svc", Map.of("k", "v"));

        LiveConfigProxy proxy = client.subscribe("user-svc");
        AtomicInteger fired = new AtomicInteger(0);
        proxy.onChange(evt -> fired.incrementAndGet());

        assertEquals(1, listenerCount(client));
    }

    @Test
    void proxy_keySetEntrySetValues_areSnapshots() {
        ConfigClient client = newClient();
        Map<String, Object> initial = new HashMap<>();
        initial.put("k1", "v1");
        initial.put("k2", "v2");
        seedCache(client, "user-svc", initial);
        LiveConfigProxy proxy = client.subscribe("user-svc");

        var keys = proxy.keySet();
        assertEquals(2, keys.size());
        assertTrue(keys.contains("k1"));
        var entries = proxy.entrySet();
        assertEquals(2, entries.size());
        var values = proxy.values();
        assertEquals(2, values.size());
    }

    private static int listenerCount(ConfigClient client) {
        try {
            Field f = ConfigClient.class.getDeclaredField("listeners");
            f.setAccessible(true);
            @SuppressWarnings("unchecked")
            java.util.List<Object> listeners = (java.util.List<Object>) f.get(client);
            return listeners.size();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
