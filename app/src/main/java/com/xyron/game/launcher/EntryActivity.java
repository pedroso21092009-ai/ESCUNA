package com.xyron.game.launcher;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;

import androidx.appcompat.app.AlertDialog;

import com.xyron.game.launcher.auth.AuthServices;
import com.xyron.game.launcher.auth.NicknameService;
import com.xyron.game.launcher.util.ConfigValidator;
import com.xyron.game.launcher.util.NicknameStore;
import com.xyron.game.launcher.util.ServerConfigManager;

import org.ini4j.Wini;

import java.io.File;
import java.io.IOException;

public class EntryActivity extends SampActivity {

    public static final String EXTRA_INITIAL_TAB = "initial_tab";
    public static final String EXTRA_FORCE_UPDATE_DATA = "force_update_data";

    private static final String EXTRA_SERVER_IP = "server_ip";
    private static final String EXTRA_SERVER_PORT = "server_port";
    private static final String EXTRA_NICKNAME = "nickname";
    private static final String TAG = "EntryActivity";

    private boolean checkingNickname = false;
    private boolean dialogShowing = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ConfigValidator.validateConfigFiles(this);
        applyIncomingConnection(getIntent());

        if (AuthGate.redirectIfSignedOut(this)) {
            return;
        }

        checkPermanentNickname();
    }

    private void checkPermanentNickname() {
        if (checkingNickname) return;

        checkingNickname = true;

        AuthServices.nicknameService(getApplicationContext()).checkAccountNickname(result -> {
            if (isFinishing() || isDestroyed()) return;

            checkingNickname = false;

            switch (result.status) {
                case EXISTING:
                    continueToLauncher();
                    break;

                case NEEDS_NICKNAME:
                    openNicknameRegistration();
                    break;

                case SESSION_EXPIRED:
                    openAuthentication();
                    break;

                case NO_CONNECTION:
                    showRetryDialog(
                            "Não foi possível conectar ao servidor ESCUNA. Verifique sua internet e tente novamente."
                    );
                    break;

                case NOT_CONFIGURED:
                    showRetryDialog(
                            "O servidor ESCUNA ainda não está configurado. Tente novamente mais tarde."
                    );
                    break;

                case STORAGE_ERROR:
                    showRetryDialog(
                            "Não foi possível salvar a confirmação da sua conta neste aparelho."
                    );
                    break;

                case BUSY:
                    showRetryDialog(
                            "Já existe uma consulta em andamento. Tente novamente."
                    );
                    break;

                case CANCELLED:
                    showRetryDialog(
                            "A sessão mudou durante a consulta. Tente novamente."
                    );
                    break;

                case SERVER_ERROR:
                default:
                    showRetryDialog(
                            "O servidor não conseguiu confirmar seu nickname. O launcher permanecerá bloqueado até a confirmação."
                    );
                    break;
            }
        });
    }

    private void continueToLauncher() {
        boolean forceUpdate = getIntent() != null
                && getIntent().getBooleanExtra(EXTRA_FORCE_UPDATE_DATA, false);

        if (forceUpdate) {
            Intent updateIntent = new Intent(this, UpdateActivity.class);
            updateIntent.putExtra(
                    "mode",
                    UpdateActivity.UpdateMode.GameDataUpdate.name()
            );
            if (getIntent() != null && getIntent().getExtras() != null) {
                updateIntent.putExtras(getIntent().getExtras());
            }
            startActivity(updateIntent);
            finish();
            return;
        }

        Intent gameIntent = new Intent(this, MainActivity.class);
        if (getIntent() != null && getIntent().getExtras() != null) {
            gameIntent.putExtras(getIntent().getExtras());
        }
        gameIntent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        startActivity(gameIntent);
        overridePendingTransition(0, 0);
        finish();
    }

    private void openNicknameRegistration() {
        Intent intent = new Intent(this, AccountNicknameActivity.class);
        if (getIntent() != null && getIntent().getExtras() != null) {
            intent.putExtras(getIntent().getExtras());
        }
        startActivity(intent);
        finish();
    }

    private void openAuthentication() {
        Intent intent = new Intent(this, AuthActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void showRetryDialog(String message) {
        if (dialogShowing || isFinishing() || isDestroyed()) return;

        dialogShowing = true;

        new AlertDialog.Builder(this)
                .setTitle("Verificação da conta")
                .setMessage(message)
                .setCancelable(false)
                .setPositiveButton("Tentar novamente", (dialog, which) -> {
                    dialogShowing = false;
                    checkPermanentNickname();
                })
                .setNegativeButton("Sair", (dialog, which) -> {
                    dialogShowing = false;
                    finish();
                })
                .setOnDismissListener(dialog -> dialogShowing = false)
                .show();
    }

    private void applyIncomingConnection(Intent intent) {
        if (intent == null) {
            return;
        }

        String host = sanitize(intent.getStringExtra(EXTRA_SERVER_IP));
        int port = intent.getIntExtra(EXTRA_SERVER_PORT, 0);
        if (!TextUtils.isEmpty(host) && port > 0 && port <= 65535) {
            ServerConfigManager.ServerOption option = ServerConfigManager.addOrUpdateServer(
                    this,
                    "Launcher",
                    host,
                    port,
                    true
            );
            if (option != null && option.isValid()) {
                ServerConfigManager.saveSelectedServer(this, option);
            }
        }

        String nickname = sanitize(intent.getStringExtra(EXTRA_NICKNAME));
        if (!TextUtils.isEmpty(nickname)) {
            saveNickname(nickname);
            new NicknameStore(this).remember(nickname);
        }
    }

    private void saveNickname(String nickname) {
        File settingsFile = new File(getExternalFilesDir(null), "SAMP/settings.ini");
        File parent = settingsFile.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            Log.w(TAG, "Could not create settings directory.");
            return;
        }

        try {
            if (!settingsFile.exists() && !settingsFile.createNewFile()) {
                Log.w(TAG, "Could not create settings.ini.");
                return;
            }

            Wini wini = new Wini(settingsFile);
            wini.put("client", "name", nickname);
            wini.store();
        } catch (IOException e) {
            Log.e(TAG, "Could not save incoming nickname.", e);
        }
    }

    private String sanitize(String value) {
        return value == null ? "" : value.trim();
    }
}