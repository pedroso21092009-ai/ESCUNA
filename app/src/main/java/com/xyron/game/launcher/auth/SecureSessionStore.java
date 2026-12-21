package com.xyron.game.launcher.auth;

import java.io.IOException;
import java.security.GeneralSecurityException;

/**
 * Salva e lê a sessão sempre criptografada. Nunca grava token em texto puro.
 * Se o dado salvo estiver ilegível (backup restaurado sem a chave, chave perdida, adulteração),
 * a sessão é descartada e o jogador precisa entrar de novo; isso é tratado como "sem sessão".
 */
public final class SecureSessionStore {

    public enum LoadStatus { OK, EMPTY, CORRUPT }

    public static final class LoadResult {
        public final LoadStatus status;
        public final AuthSession session;

        private LoadResult(LoadStatus status, AuthSession session) {
            this.status = status;
            this.session = session;
        }

        public boolean isOk() {
            return status == LoadStatus.OK;
        }
    }

    private final SessionCrypto crypto;
    private final SessionStorage storage;

    public SecureSessionStore(SessionCrypto crypto, SessionStorage storage) {
        this.crypto = crypto;
        this.storage = storage;
    }

    /** @return true só se a sessão foi criptografada E gravada. */
    public synchronized boolean save(AuthSession session) {
        byte[] plain = null;
        try {
            plain = session.toBytes();
            byte[] blob;
            try {
                blob = crypto.encrypt(plain);
            } catch (GeneralSecurityException | RuntimeException first) {
                // Chave do Keystore quebrada: recria uma e tenta uma única vez.
                crypto.reset();
                blob = crypto.encrypt(plain);
            }
            return storage.write(blob);
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            return false;
        } finally {
            if (plain != null) {
                java.util.Arrays.fill(plain, (byte) 0);
            }
        }
    }

    public synchronized LoadResult load() {
        byte[] blob;
        try {
            blob = storage.read();
        } catch (IOException e) {
            discardUnreadable();
            return new LoadResult(LoadStatus.CORRUPT, null);
        }
        if (blob == null) {
            return new LoadResult(LoadStatus.EMPTY, null);
        }
        byte[] plain = null;
        try {
            plain = crypto.decrypt(blob);
            return new LoadResult(LoadStatus.OK, AuthSession.fromBytes(plain));
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            discardUnreadable();
            return new LoadResult(LoadStatus.CORRUPT, null);
        } finally {
            if (plain != null) {
                java.util.Arrays.fill(plain, (byte) 0);
            }
        }
    }

    /** Remove a sessão salva. A chave do Keystore é mantida. */
    public synchronized boolean clear() {
        return storage.clear();
    }

    private void discardUnreadable() {
        storage.clear();
        crypto.reset();
    }
}
