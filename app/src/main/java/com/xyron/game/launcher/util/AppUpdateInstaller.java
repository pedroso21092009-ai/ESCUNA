package com.xyron.game.launcher.util;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import androidx.annotation.RequiresApi;
import androidx.core.content.FileProvider;
import androidx.core.content.pm.PackageInfoCompat;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Confere o APK baixado (SHA-256, pacote, versao e assinatura) e abre o instalador do Android.
 * Quem confirma a instalacao e o usuario, na tela do sistema.
 */
public final class AppUpdateInstaller {

    public static final String EXPECTED_PACKAGE = "com.xyron.game";

    private static final String TAG = "AppUpdateInstaller";
    private static final String APK_MIME = "application/vnd.android.package-archive";

    public enum Status {
        /** O instalador do Android foi aberto. */
        INSTALLER_OPENED,
        /** Falta permitir "instalar apps desconhecidos"; a tela de ajuste foi aberta. */
        NEEDS_INSTALL_PERMISSION,
        /** Todas as conferencias passaram (so retornado por verify). */
        VERIFIED,
        ERROR_FILE,
        ERROR_SHA256,
        ERROR_INVALID_APK,
        ERROR_PACKAGE,
        ERROR_NOT_NEWER,
        ERROR_SIGNATURE,
        ERROR_OPEN_INSTALLER,
        ERROR_UNKNOWN
    }

    public static final class Result {
        public final Status status;
        /** Mensagem pronta para mostrar ao usuario. */
        public final String message;

        Result(Status status, String message) {
            this.status = status;
            this.message = message;
        }

        public boolean isInstallerOpened() {
            return status == Status.INSTALLER_OPENED;
        }

        public boolean needsInstallPermission() {
            return status == Status.NEEDS_INSTALL_PERMISSION;
        }

        public boolean isError() {
            return status.name().startsWith("ERROR_");
        }
    }

    public interface Callback {
        /** Chamado na thread principal. */
        void onResult(Result result);
    }

    private AppUpdateInstaller() {
    }

    /**
     * Confere o APK em segundo plano e, se estiver tudo certo, abre o instalador.
     * Se faltar a permissao de apps desconhecidos, abre a tela de ajuste e devolve
     * NEEDS_INSTALL_PERMISSION: chame de novo quando o usuario voltar.
     * Nao chama o callback se a Activity ja estiver fechando.
     */
    public static void installAsync(final Activity activity, final File apk,
                                    final String expectedSha256, final Callback callback) {
        final Context appContext = activity.getApplicationContext();
        final Handler mainHandler = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Result verified = verify(appContext, apk, expectedSha256);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (activity.isFinishing() || activity.isDestroyed()) {
                            return;
                        }
                        Result result = verified.status == Status.VERIFIED
                                ? openInstaller(activity, apk)
                                : verified;
                        if (callback != null) {
                            callback.onResult(result);
                        }
                    }
                });
            }
        }, "escuna-update-verify").start();
    }

    /** Faz todas as conferencias. Calcula SHA-256, entao nao chamar na thread principal. */
    public static Result verify(Context context, File apk, String expectedSha256) {
        try {
            return verifyInternal(context, apk, expectedSha256);
        } catch (Exception e) {
            Log.e(TAG, "Erro inesperado ao verificar o APK", e);
            return new Result(Status.ERROR_UNKNOWN, "Nao foi possivel verificar a atualizacao.");
        }
    }

    @SuppressWarnings("deprecation")
    private static Result verifyInternal(Context context, File apk, String expectedSha256)
            throws Exception {
        // 1) Arquivo
        if (apk == null || !apk.isFile() || apk.length() == 0) {
            return new Result(Status.ERROR_FILE, "O arquivo da atualizacao nao foi encontrado.");
        }

        // 2) SHA-256
        String expected = expectedSha256 == null ? "" : expectedSha256.trim().toLowerCase(Locale.ROOT);
        if (!expected.matches("[0-9a-f]{64}")) {
            return new Result(Status.ERROR_SHA256, "O codigo de verificacao (sha256) da atualizacao e invalido.");
        }
        String actual = sha256(apk);
        if (!actual.equals(expected)) {
            return new Result(Status.ERROR_SHA256,
                    "O arquivo baixado esta corrompido ou foi alterado. Baixe novamente.");
        }

        // 3) Le o APK baixado
        PackageManager pm = context.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                ? PackageManager.GET_SIGNING_CERTIFICATES
                : PackageManager.GET_SIGNATURES;
        PackageInfo archive = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        if (archive == null) {
            return new Result(Status.ERROR_INVALID_APK, "O arquivo baixado nao e um APK valido.");
        }

        // 4) Pacote
        if (!EXPECTED_PACKAGE.equals(archive.packageName)) {
            return new Result(Status.ERROR_PACKAGE, "O arquivo baixado nao e do ESCUNA.");
        }

        // 5) Versao
        PackageInfo installed;
        try {
            installed = pm.getPackageInfo(context.getPackageName(), flags);
        } catch (PackageManager.NameNotFoundException e) {
            return new Result(Status.ERROR_UNKNOWN, "Nao foi possivel ler a versao instalada do app.");
        }
        long newCode = PackageInfoCompat.getLongVersionCode(archive);
        long currentCode = PackageInfoCompat.getLongVersionCode(installed);
        if (newCode <= currentCode) {
            return new Result(Status.ERROR_NOT_NEWER,
                    "A versao do arquivo (" + newCode + ") nao e maior que a instalada (" + currentCode + ").");
        }

        // 6) Assinatura
        Set<String> installedSigners = currentSigners(installed);
        Set<String> newSigners = currentSigners(archive);
        if (installedSigners.isEmpty() || newSigners.isEmpty()) {
            return new Result(Status.ERROR_SIGNATURE, "Nao foi possivel ler a assinatura do APK.");
        }
        boolean compatible = newSigners.equals(installedSigners)
                || signerHistory(archive, newSigners).containsAll(installedSigners);
        if (!compatible) {
            return new Result(Status.ERROR_SIGNATURE,
                    "A assinatura da atualizacao e diferente da do app instalado, entao ela nao pode "
                            + "ser instalada por cima. Nao instale.");
        }

        return new Result(Status.VERIFIED, "Atualizacao verificada.");
    }

    /** Abre o instalador (ou a tela de permissao). Chamar na thread principal. */
    private static Result openInstaller(Activity activity, File apk) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            return openInstallPermissionSettings(activity);
        }

        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            Uri uri;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".provider", apk);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } else {
                uri = Uri.fromFile(apk);
            }
            intent.setDataAndType(uri, APK_MIME);
            activity.startActivity(intent);
            return new Result(Status.INSTALLER_OPENED, "Confirme a instalacao na tela do Android.");
        } catch (ActivityNotFoundException e) {
            Log.e(TAG, "Nenhum instalador encontrado", e);
            return new Result(Status.ERROR_OPEN_INSTALLER, "Este aparelho nao tem instalador de pacotes.");
        } catch (Exception e) {
            Log.e(TAG, "Falha ao abrir o instalador", e);
            return new Result(Status.ERROR_OPEN_INSTALLER, "Nao foi possivel abrir o instalador do Android.");
        }
    }

    private static Result openInstallPermissionSettings(Activity activity) {
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(intent);
            return new Result(Status.NEEDS_INSTALL_PERMISSION,
                    "Permita \"instalar apps desconhecidos\" para o ESCUNA, volte e toque em atualizar de novo.");
        } catch (Exception e) {
            Log.e(TAG, "Falha ao abrir a tela de permissao", e);
            return new Result(Status.ERROR_OPEN_INSTALLER,
                    "Ative \"instalar apps desconhecidos\" para o ESCUNA nas configuracoes do aparelho.");
        }
    }

    // ---------- Assinaturas ----------

    @SuppressWarnings("deprecation")
    private static Set<String> currentSigners(PackageInfo info) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return currentSignersApi28(info);
        }
        return toHashes(info.signatures);
    }

    private static Set<String> signerHistory(PackageInfo info, Set<String> current) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Set<String> history = historyApi28(info);
            return history.isEmpty() ? current : history;
        }
        return current;
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private static Set<String> currentSignersApi28(PackageInfo info) {
        SigningInfo signingInfo = info.signingInfo;
        return signingInfo == null ? new HashSet<String>() : toHashes(signingInfo.getApkContentsSigners());
    }

    /** Linhagem de certificados (troca de chave). Vazia se nao houver. */
    @RequiresApi(Build.VERSION_CODES.P)
    private static Set<String> historyApi28(PackageInfo info) {
        SigningInfo signingInfo = info.signingInfo;
        if (signingInfo == null || signingInfo.hasMultipleSigners()) {
            return new HashSet<String>();
        }
        return toHashes(signingInfo.getSigningCertificateHistory());
    }

    private static Set<String> toHashes(Signature[] signatures) {
        Set<String> hashes = new HashSet<>();
        if (signatures == null) {
            return hashes;
        }
        for (Signature signature : signatures) {
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                hashes.add(toHex(digest.digest(signature.toByteArray())));
            } catch (NoSuchAlgorithmException e) {
                // SHA-256 sempre existe no Android.
            }
        }
        return hashes;
    }

    // ---------- SHA-256 do arquivo ----------

    private static String sha256(File file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 indisponivel", e);
        }
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        return toHex(digest.digest());
    }

    private static String toHex(byte[] bytes) {
        char[] hex = "0123456789abcdef".toCharArray();
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            out.append(hex[(b >> 4) & 0xF]).append(hex[b & 0xF]);
        }
        return out.toString();
    }
}
