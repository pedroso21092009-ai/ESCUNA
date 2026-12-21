package com.xyron.game.launcher.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import org.junit.Test;

public class AccountNicknamesTest {

    private final Map<String, String> data = new HashMap<>();
    private final AccountNicknames nicknames = new AccountNicknames(new AccountNicknames.Storage() {
        @Override
        public String get(String key) {
            return data.get(key);
        }

        @Override
        public void put(String key, String value) {
            data.put(key, value);
        }
    });

    private static String jwt(String payload) {
        String middle = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        return "header." + middle + ".assinatura";
    }

    @Test
    public void cadaContaRecuperaSeuNick() {
        nicknames.save("conta-a", "Daniel_A");
        assertEquals("", nicknames.load("conta-b"));
        nicknames.save("conta-b", "Maria_B");
        assertEquals("Daniel_A", nicknames.load("conta-a"));
        assertEquals("Maria_B", nicknames.load("conta-b"));
    }

    @Test
    public void semIdOuNickVazioNaoSalva() {
        nicknames.save(null, "Alguem");
        nicknames.save("conta-a", "  ");
        assertEquals(0, data.size());
        assertEquals("", nicknames.load(null));
    }

    @Test
    public void idVemDoSubDoToken() {
        assertEquals("abc-123", AccountNicknames.userIdFrom(jwt("{\"sid\":\"s1\",\"sub\":\"abc-123\",\"exp\":1}")));
        assertEquals("abc-123", AccountNicknames.userIdFrom(jwt("{ \"sub\" : \"abc-123\" }")));
        assertNull(AccountNicknames.userIdFrom(jwt("{\"exp\":1}")));
        assertNull(AccountNicknames.userIdFrom("token-opaco"));
        assertNull(AccountNicknames.userIdFrom("a.###.c"));
        assertNull(AccountNicknames.userIdFrom(null));
    }
}
