package com.xyron.game.launcher.util;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/**
 * Baixa o APK de atualizacao do ESCUNA em segundo plano.
 * Salva como escuna_update.apk na pasta do app. Nao verifica nem instala o APK.
 */
public final class AppUpdateDownloader {

    public static final String FILE_NAME = "escuna_update.apk";

    private static final String TAG = "AppUpdateDownloader";
    private static final String PART_SUFFIX = ".part";
    private static final int TIMEOUT_MS = 15000;
    private static final long PROGRESS_INTERVAL_MS = 150;

    public enum ErrorType {
        /** URL vazia ou que nao e https. */
        INVALID_URL,
        /** Sem internet, timeout ou servidor com erro. */
        CONNECTION,
        /** A conexao caiu no meio ou o arquivo veio incompleto. */
        INTERRUPTED,
        /** Sem espaco livre no aparelho. */
        NO_SPACE,
        /** Nao foi possivel criar ou gravar o arquivo. */
        STORAGE,
        /** Download cancelado por cancel(). */
        CANCELLED
    }

    /** Todos os metodos sao chamados na thread principal. */
    public interface Listener {
        /** totalBytes = -1 quando o servidor nao informa o tamanho. */
        void onProgress(long downloadedBytes, long totalBytes);

        void onSuccess(File apkFile);

        void onError(ErrorType type, String message);
    }

    private static final class DownloadException extends Exception {
        private static final long serialVersionUID = 1L;
        final ErrorType type;

        DownloadException(ErrorType type, String message) {
            super(message);
            this.type = type;
        }
    }

    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile boolean cancelled;
    private volatile boolean running;

    public AppUpdateDownloader(Context context) {
        this.appContext = context.getApplicationContext();
    }

    /** Local final do APK baixado (o arquivo so existe depois de um download completo). */
    public static File getUpdateFile(Context context) {
        return new File(getUpdateDir(context.getApplicationContext()), FILE_NAME);
    }

    private static File getUpdateDir(Context context) {
        File base = context.getExternalFilesDir(null);
        if (base == null) {
            base = context.getFilesDir();
        }
        return new File(base, "app_update");
    }

    public boolean isRunning() {
        return running;
    }

    public void cancel() {
        cancelled = true;
    }

    /** Inicia o download em segundo plano. Ignora a chamada se ja houver um em andamento. */
    public void start(final String apkUrl, final Listener listener) {
        if (running) {
            return;
        }
        running = true;
        cancelled = false;

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File apk = download(apkUrl, listener);
                    postSuccess(listener, apk);
                } catch (DownloadException e) {
                    Log.w(TAG, "Download falhou: " + e.type + " - " + e.getMessage());
                    postError(listener, e.type, e.getMessage());
                } catch (Exception e) {
                    Log.e(TAG, "Erro inesperado no download", e);
                    postError(listener, ErrorType.CONNECTION, "Erro inesperado ao baixar a atualizacao.");
                } finally {
                    running = false;
                }
            }
        }, "escuna-update-download").start();
    }

    private File download(String apkUrl, Listener listener) throws DownloadException {
        String url = apkUrl == null ? "" : apkUrl.trim();
        if (!url.toLowerCase(Locale.ROOT).startsWith("https://")) {
            throw new DownloadException(ErrorType.INVALID_URL, "Endereco da atualizacao invalido.");
        }

        File dir = getUpdateDir(appContext);
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new DownloadException(ErrorType.STORAGE, "Nao foi possivel criar a pasta da atualizacao.");
        }
        File target = new File(dir, FILE_NAME);
        File part = new File(dir, FILE_NAME + PART_SUFFIX);
        // Remove restos de downloads anteriores.
        if (target.exists()) {
            target.delete();
        }
        if (part.exists()) {
            part.delete();
        }

        HttpURLConnection connection = null;
        boolean success = false;
        try {
            long total;
            try {
                connection = (HttpURLConnection) new URL(url).openConnection();
                connection.setConnectTimeout(TIMEOUT_MS);
                connection.setReadTimeout(TIMEOUT_MS);
                connection.setRequestMethod("GET");
                connection.setUseCaches(false);
                connection.setRequestProperty("Accept-Encoding", "identity");
                int code = connection.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new DownloadException(ErrorType.CONNECTION, "Servidor respondeu HTTP " + code + ".");
                }
                total = parseLength(connection.getHeaderField("Content-Length"));
            } catch (IOException e) {
                throw new DownloadException(ErrorType.CONNECTION, "Sem conexao com o servidor de atualizacao.");
            }

            if (total > 0 && getAvailableBytes(dir) < total) {
                throw new DownloadException(ErrorType.NO_SPACE, "Espaco insuficiente no aparelho.");
            }

            long downloaded = 0;
            long lastReport = 0;
            try (InputStream in = connection.getInputStream();
                 FileOutputStream out = new FileOutputStream(part)) {
                byte[] buffer = new byte[16 * 1024];
                while (true) {
                    if (cancelled) {
                        throw new DownloadException(ErrorType.CANCELLED, "Download cancelado.");
                    }
                    int read;
                    try {
                        read = in.read(buffer);
                    } catch (IOException e) {
                        throw new DownloadException(ErrorType.INTERRUPTED, "O download foi interrompido.");
                    }
                    if (read == -1) {
                        break;
                    }
                    try {
                        out.write(buffer, 0, read);
                    } catch (IOException e) {
                        if (isNoSpace(e)) {
                            throw new DownloadException(ErrorType.NO_SPACE, "Espaco insuficiente no aparelho.");
                        }
                        throw new DownloadException(ErrorType.STORAGE, "Nao foi possivel gravar o arquivo.");
                    }
                    downloaded += read;

                    long now = System.currentTimeMillis();
                    if (now - lastReport >= PROGRESS_INTERVAL_MS) {
                        lastReport = now;
                        postProgress(listener, downloaded, total);
                    }
                }
                out.flush();
            } catch (IOException e) {
                // Falha ao abrir o stream ou ao fechar/gravar o arquivo.
                if (isNoSpace(e)) {
                    throw new DownloadException(ErrorType.NO_SPACE, "Espaco insuficiente no aparelho.");
                }
                throw new DownloadException(ErrorType.INTERRUPTED, "O download foi interrompido.");
            }

            if (downloaded == 0 || (total > 0 && downloaded != total)) {
                throw new DownloadException(ErrorType.INTERRUPTED, "O arquivo baixado esta incompleto.");
            }
            if (!part.renameTo(target)) {
                throw new DownloadException(ErrorType.STORAGE, "Nao foi possivel finalizar o arquivo.");
            }
            postProgress(listener, downloaded, total > 0 ? total : downloaded);
            success = true;
            return target;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
            if (!success && part.exists()) {
                part.delete();
            }
        }
    }

    private static long parseLength(String header) {
        if (header == null) {
            return -1;
        }
        try {
            long value = Long.parseLong(header.trim());
            return value > 0 ? value : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static long getAvailableBytes(File dir) {
        try {
            return new StatFs(dir.getPath()).getAvailableBytes();
        } catch (Exception e) {
            return Long.MAX_VALUE; // Nao deu para medir: tenta baixar mesmo assim.
        }
    }

    private static boolean isNoSpace(IOException e) {
        String message = e.getMessage();
        return message != null
                && (message.contains("ENOSPC") || message.toLowerCase(Locale.ROOT).contains("no space left"));
    }

    private void postProgress(final Listener listener, final long downloaded, final long total) {
        if (listener == null) {
            return;
        }
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onProgress(downloaded, total);
            }
        });
    }

    private void postSuccess(final Listener listener, final File apk) {
        if (listener == null) {
            return;
        }
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onSuccess(apk);
            }
        });
    }

    private void postError(final Listener listener, final ErrorType type, final String message) {
        if (listener == null) {
            return;
        }
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onError(type, message);
            }
        });
    }
}
