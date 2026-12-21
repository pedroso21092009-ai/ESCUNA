package com.xyron.game.launcher.auth;

import android.content.Context;
import android.os.Build;
import android.security.KeyPairGeneratorSpec;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import androidx.annotation.RequiresApi;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.util.Calendar;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.security.auth.x500.X500Principal;

/**
 * Criptografia da sessão protegida pelo Android Keystore.
 *
 * API 23+ : chave AES-256 gerada DENTRO do Keystore (nunca sai dele); AES/GCM.
 * API 21-22: o Keystore só guarda chaves RSA. Um par RSA fica no Keystore e cada gravação usa
 *            uma chave AES-256 nova (AES/GCM) que é "embrulhada" com a chave pública RSA e
 *            guardada junto do dado. Para ler, a chave privada (no Keystore) desembrulha.
 *
 * Formato do bloco: [formato:1] ... ver pack/unpack abaixo. O formato é autenticado (GCM) e
 * qualquer alteração faz a leitura falhar, o que o SecureSessionStore trata como sessão inválida.
 */
public final class KeystoreSessionCrypto implements SessionCrypto {

    private static final String PROVIDER = "AndroidKeyStore";
    private static final String AES_ALIAS = "escuna_session_aes_v1";
    private static final String RSA_ALIAS = "escuna_session_rsa_v1";

    private static final byte FORMAT_KEYSTORE_AES = 1;
    private static final byte FORMAT_RSA_WRAPPED = 2;

    private static final String AES_TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String RSA_TRANSFORMATION = "RSA/ECB/PKCS1Padding";
    private static final int GCM_TAG_BITS = 128;
    private static final int GCM_IV_BYTES = 12;
    private static final int AES_KEY_BYTES = 32;
    private static final byte[] AAD = "escuna.session.v1".getBytes(StandardCharsets.US_ASCII);

    private final Context appContext;
    private final SecureRandom random = new SecureRandom();

    public KeystoreSessionCrypto(Context context) {
        this.appContext = context.getApplicationContext();
    }

    // ------------------------------------------------------------------ API pública

    @Override
    public synchronized byte[] encrypt(byte[] plain) throws GeneralSecurityException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return encryptWithKeystoreAes(plain);
        }
        return encryptWithRsaWrappedKey(plain);
    }

    @Override
    public synchronized byte[] decrypt(byte[] blob) throws GeneralSecurityException {
        if (blob == null || blob.length < 2) {
            throw new GeneralSecurityException("bloco inválido");
        }
        try {
            switch (blob[0]) {
                case FORMAT_KEYSTORE_AES:
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
                        throw new GeneralSecurityException("formato indisponível neste Android");
                    }
                    return decryptWithKeystoreAes(blob);
                case FORMAT_RSA_WRAPPED:
                    return decryptWithRsaWrappedKey(blob);
                default:
                    throw new GeneralSecurityException("formato desconhecido");
            }
        } catch (IndexOutOfBoundsException | NegativeArraySizeException e) {
            throw new GeneralSecurityException("bloco truncado");
        }
    }

    @Override
    public synchronized void reset() {
        try {
            KeyStore keyStore = loadKeyStore();
            if (keyStore.containsAlias(AES_ALIAS)) {
                keyStore.deleteEntry(AES_ALIAS);
            }
            if (keyStore.containsAlias(RSA_ALIAS)) {
                keyStore.deleteEntry(RSA_ALIAS);
            }
        } catch (Exception ignored) {
            // Sem Keystore utilizável não há o que apagar.
        }
    }

    // ------------------------------------------------------------------ API 23+

    @RequiresApi(Build.VERSION_CODES.M)
    private byte[] encryptWithKeystoreAes(byte[] plain) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(AES_TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKeystoreAesKey()); // o Keystore escolhe o IV
        cipher.updateAAD(AAD);
        byte[] iv = cipher.getIV();
        byte[] encrypted = cipher.doFinal(plain);
        if (iv == null || iv.length != GCM_IV_BYTES) {
            throw new GeneralSecurityException("IV inesperado");
        }
        byte[] out = new byte[1 + 1 + iv.length + encrypted.length];
        out[0] = FORMAT_KEYSTORE_AES;
        out[1] = (byte) iv.length;
        System.arraycopy(iv, 0, out, 2, iv.length);
        System.arraycopy(encrypted, 0, out, 2 + iv.length, encrypted.length);
        return out;
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private byte[] decryptWithKeystoreAes(byte[] blob) throws GeneralSecurityException {
        int ivLength = blob[1] & 0xFF;
        if (ivLength != GCM_IV_BYTES || blob.length <= 2 + ivLength) {
            throw new GeneralSecurityException("bloco inválido");
        }
        Key key;
        try {
            key = loadKeyStore().getKey(AES_ALIAS, null);
        } catch (java.io.IOException e) {
            throw new GeneralSecurityException("Keystore indisponível", e);
        }
        if (!(key instanceof SecretKey)) {
            throw new GeneralSecurityException("chave ausente");
        }
        Cipher cipher = Cipher.getInstance(AES_TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, (SecretKey) key,
                new GCMParameterSpec(GCM_TAG_BITS, blob, 2, ivLength));
        cipher.updateAAD(AAD);
        return cipher.doFinal(blob, 2 + ivLength, blob.length - 2 - ivLength);
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private SecretKey getOrCreateKeystoreAesKey() throws GeneralSecurityException {
        try {
            KeyStore keyStore = loadKeyStore();
            Key existing = keyStore.getKey(AES_ALIAS, null);
            if (existing instanceof SecretKey) {
                return (SecretKey) existing;
            }
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
            generator.init(new KeyGenParameterSpec.Builder(
                    AES_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build());
            return generator.generateKey();
        } catch (java.io.IOException e) {
            throw new GeneralSecurityException("Keystore indisponível", e);
        }
    }

    // ------------------------------------------------------------------ API 21-22

    private byte[] encryptWithRsaWrappedKey(byte[] plain) throws GeneralSecurityException {
        PublicKey publicKey = getOrCreateRsaKeyPair().getPublic();

        byte[] aesKeyBytes = new byte[AES_KEY_BYTES];
        random.nextBytes(aesKeyBytes);
        byte[] iv = new byte[GCM_IV_BYTES];
        random.nextBytes(iv);

        try {
            Cipher rsa = Cipher.getInstance(RSA_TRANSFORMATION);
            rsa.init(Cipher.ENCRYPT_MODE, publicKey);
            byte[] wrappedKey = rsa.doFinal(aesKeyBytes);

            Cipher aes = Cipher.getInstance(AES_TRANSFORMATION);
            aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aesKeyBytes, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, iv));
            aes.updateAAD(AAD);
            byte[] encrypted = aes.doFinal(plain);

            byte[] out = new byte[1 + 2 + wrappedKey.length + 1 + iv.length + encrypted.length];
            int pos = 0;
            out[pos++] = FORMAT_RSA_WRAPPED;
            out[pos++] = (byte) (wrappedKey.length >> 8);
            out[pos++] = (byte) wrappedKey.length;
            System.arraycopy(wrappedKey, 0, out, pos, wrappedKey.length);
            pos += wrappedKey.length;
            out[pos++] = (byte) iv.length;
            System.arraycopy(iv, 0, out, pos, iv.length);
            pos += iv.length;
            System.arraycopy(encrypted, 0, out, pos, encrypted.length);
            return out;
        } finally {
            java.util.Arrays.fill(aesKeyBytes, (byte) 0);
        }
    }

    private byte[] decryptWithRsaWrappedKey(byte[] blob) throws GeneralSecurityException {
        int pos = 1;
        int wrappedLength = ((blob[pos] & 0xFF) << 8) | (blob[pos + 1] & 0xFF);
        pos += 2;
        if (wrappedLength <= 0 || blob.length < pos + wrappedLength + 1) {
            throw new GeneralSecurityException("bloco inválido");
        }
        byte[] wrappedKey = new byte[wrappedLength];
        System.arraycopy(blob, pos, wrappedKey, 0, wrappedLength);
        pos += wrappedLength;
        int ivLength = blob[pos++] & 0xFF;
        if (ivLength != GCM_IV_BYTES || blob.length <= pos + ivLength) {
            throw new GeneralSecurityException("bloco inválido");
        }

        Key privateKey;
        try {
            privateKey = loadKeyStore().getKey(RSA_ALIAS, null);
        } catch (java.io.IOException e) {
            throw new GeneralSecurityException("Keystore indisponível", e);
        }
        if (!(privateKey instanceof PrivateKey)) {
            throw new GeneralSecurityException("chave ausente");
        }

        Cipher rsa = Cipher.getInstance(RSA_TRANSFORMATION);
        rsa.init(Cipher.DECRYPT_MODE, privateKey);
        byte[] aesKeyBytes = rsa.doFinal(wrappedKey);
        try {
            Cipher aes = Cipher.getInstance(AES_TRANSFORMATION);
            aes.init(Cipher.DECRYPT_MODE, new SecretKeySpec(aesKeyBytes, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, blob, pos, ivLength));
            aes.updateAAD(AAD);
            return aes.doFinal(blob, pos + ivLength, blob.length - pos - ivLength);
        } finally {
            java.util.Arrays.fill(aesKeyBytes, (byte) 0);
        }
    }

    @SuppressWarnings("deprecation") // KeyPairGeneratorSpec é o único caminho no API 21-22.
    private KeyPair getOrCreateRsaKeyPair() throws GeneralSecurityException {
        try {
            KeyStore keyStore = loadKeyStore();
            Key privateKey = keyStore.getKey(RSA_ALIAS, null);
            java.security.cert.Certificate certificate = keyStore.getCertificate(RSA_ALIAS);
            if (privateKey instanceof PrivateKey && certificate != null) {
                return new KeyPair(certificate.getPublicKey(), (PrivateKey) privateKey);
            }

            Calendar start = Calendar.getInstance();
            Calendar end = Calendar.getInstance();
            end.add(Calendar.YEAR, 30);
            KeyPairGeneratorSpec spec = new KeyPairGeneratorSpec.Builder(appContext)
                    .setAlias(RSA_ALIAS)
                    .setSubject(new X500Principal("CN=ESCUNA Session"))
                    .setSerialNumber(BigInteger.ONE)
                    .setStartDate(start.getTime())
                    .setEndDate(end.getTime())
                    .build();
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA", PROVIDER);
            generator.initialize(spec);
            return generator.generateKeyPair();
        } catch (java.io.IOException e) {
            throw new GeneralSecurityException("Keystore indisponível", e);
        }
    }

    // ------------------------------------------------------------------ comum

    private KeyStore loadKeyStore() throws GeneralSecurityException, java.io.IOException {
        KeyStore keyStore = KeyStore.getInstance(PROVIDER);
        keyStore.load(null);
        return keyStore;
    }
}
