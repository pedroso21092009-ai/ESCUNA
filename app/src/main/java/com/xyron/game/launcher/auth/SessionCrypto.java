package com.xyron.game.launcher.auth;

import java.security.GeneralSecurityException;

/** Cifra e decifra os bytes da sessão. A implementação real usa o Android Keystore. */
public interface SessionCrypto {

    byte[] encrypt(byte[] plain) throws GeneralSecurityException;

    /** Falha com GeneralSecurityException se o dado estiver adulterado, corrompido ou sem chave. */
    byte[] decrypt(byte[] blob) throws GeneralSecurityException;

    /** Apaga o material de chave, para uma chave nova ser criada no próximo uso. */
    void reset();
}
