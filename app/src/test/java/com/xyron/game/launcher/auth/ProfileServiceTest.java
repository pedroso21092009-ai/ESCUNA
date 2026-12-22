package com.xyron.game.launcher.auth;

import static org.junit.Assert.assertEquals;

import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class ProfileServiceTest {

    /** Sem sessão salva, nada é enviado ao servidor. */
    @Test
    public void semSessaoNaoChamaOBackend() {
        final List<String> calls = new ArrayList<>();
        SecureSessionStore store = new SecureSessionStore(new SessionCrypto() {
            @Override
            public byte[] encrypt(byte[] plain) {
                return plain;
            }

            @Override
            public byte[] decrypt(byte[] data) {
                return data;
            }

            @Override
            public void reset() {
            }
        }, new SessionStorage() {
            @Override
            public byte[] read() {
                return null;
            }

            @Override
            public boolean write(byte[] data) {
                return true;
            }

            @Override
            public boolean clear() {
                return true;
            }
        });
        ProfileService service = new ProfileService(
                new SessionManager(store, null, () -> 0L),
                (path, token, callback) -> calls.add(path));
        final List<ProfileService.Status> results = new ArrayList<>();
        service.fetch(ProfileService.ACCOUNT_PATH, result -> results.add(result.status));
        assertEquals(ProfileService.Status.SESSION_EXPIRED, results.get(0));
        assertEquals(0, calls.size());
    }
}
