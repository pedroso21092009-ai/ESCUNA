package com.xyron.game.launcher;

import android.content.Intent;
import android.content.ActivityNotFoundException;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentPagerAdapter;

import com.xyron.game.R;
import com.xyron.game.BuildConfig;
import com.xyron.game.launcher.data.Config;
import com.xyron.game.launcher.fragments.CreditsFragment;
import com.xyron.game.launcher.fragments.DonateFragment;
import com.xyron.game.launcher.fragments.EditorFragment;
import com.xyron.game.launcher.fragments.HomeFragment;
import com.xyron.game.launcher.fragments.HostFragment;
import com.xyron.game.launcher.fragments.HostFilesFragment;
import com.xyron.game.launcher.fragments.ServersFragment;
import com.xyron.game.launcher.fragments.SettingsFragment;
import com.xyron.game.launcher.fragments.WorkbenchFragment;
import com.xyron.game.launcher.util.AppUpdateChecker;
import com.xyron.game.launcher.util.AppUpdateDownloader;
import com.xyron.game.launcher.util.AppUpdateInstaller;
import com.xyron.game.launcher.util.AppUpdateUiState;
import com.xyron.game.launcher.util.ButtonAnimator;
import com.xyron.game.launcher.util.ConfigValidator;
import com.xyron.game.launcher.util.GameDataVerifier;
import com.xyron.game.launcher.util.HostShellEngine;
import com.xyron.game.launcher.util.SampQueryApi;
import com.xyron.game.launcher.util.SAMPServerInfo;
import com.xyron.game.launcher.util.ServerConfigManager;
import com.xyron.game.launcher.util.ViewPagerWithoutSwipe;
import com.xyron.game.main.SAMP;

import org.ini4j.Wini;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends SampActivity {
    public static final int TAB_HOME = 0;
    public static final int TAB_SERVERS = 1;
    public static final int TAB_HOST = 2;
    public static final int TAB_HOST_FILES = 3;
    public static final int TAB_EDITOR = 4;
    public static final int TAB_WORKBENCH = 5;
    public static final int TAB_STORE = 6;
    public static final int TAB_SETTINGS = 7;
    public static final int TAB_CREDITS = 8;

    public int[] tabImages = {
            R.drawable.ic_home_off,
            R.drawable.ic_servers_off,
            R.drawable.ic_host_off,
            R.drawable.ic_files_off,
            R.drawable.ic_editor_off,
            R.drawable.ic_tools_off,
            R.drawable.ic_shop_off,
            R.drawable.ic_settings_off,
            R.drawable.ic_credits_off
    };

    public int[] tabSelectedImages = {
            R.drawable.ic_home_on,
            R.drawable.ic_servers_on,
            R.drawable.ic_host_on,
            R.drawable.ic_files_on,
            R.drawable.ic_editor_on,
            R.drawable.ic_tools_on,
            R.drawable.ic_shop_on,
            R.drawable.ic_settings_on,
            R.drawable.ic_credits_on
    };

    public static ArrayList<SAMPServerInfo> mServersFavouriteList = new ArrayList<>();

    boolean bAdsInitialized = false;
    int online;
    public int theme;
    private ViewPagerWithoutSwipe pager;
    private volatile boolean launchInProgress;
    private int[] activeTabs;

    public int getOnline() {
        return online;
    }

    public void setOnline(int online) {
        this.online = online;
    }

    public void startGta() {
        // Atualizacao obrigatoria pendente: o JOGAR inicia a atualizacao e nao abre o jogo.
        if (mandatoryUpdatePending) {
            startMandatoryUpdateFromPlayButton();
            return;
        }

        if (launchInProgress) {
            return;
        }

        launchInProgress = true;
        setLaunchControlsEnabled(false);

        new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            LaunchPreparation preparation = prepareGameLaunch();
            runOnUiThread(() -> handleLaunchPreparation(preparation));
        }, "xyron-launch-prep").start();
    }

    private LaunchPreparation prepareGameLaunch() {
        if (!GameDataVerifier.hasRequiredGameData(getApplicationContext())) {
            return LaunchPreparation.updateRequired();
        }

        List<ServerConfigManager.ServerOption> availableServers =
                ServerConfigManager.getAvailableServers(getApplicationContext());
        if (availableServers.isEmpty()) {
            return LaunchPreparation.blocked(
                    "Adicione um servidor em Configuracoes antes de abrir o jogo.",
                    TAB_SETTINGS
            );
        }

        ServerConfigManager.ensureSelectedServer(getApplicationContext());
        ServerConfigManager.ServerOption selectedServer =
                ServerConfigManager.getSelectedServer(getApplicationContext());
        if (selectedServer == null || !selectedServer.isValid()) {
            return LaunchPreparation.blocked(
                    "Selecione um servidor valido antes de jogar.",
                    TAB_SERVERS
            );
        }

        boolean localHostSelected = isLocalHostOption(selectedServer);
        if (shouldAllowImmediateLocalLaunch(selectedServer)) {
            return LaunchPreparation.ready();
        }

        boolean selectedOnline = false;
        String localHostFailureMessage = null;

        if (localHostSelected) {
            if (!HostShellEngine.isHostReady(getApplicationContext())
                    && !HostShellEngine.isHostRunning(getApplicationContext())
                    && !HostShellEngine.isHostStarting(getApplicationContext())) {
                HostShellEngine.CommandResult bootResult =
                        HostShellEngine.bootHost(getApplicationContext());
                if (bootResult == null || !bootResult.success) {
                    localHostFailureMessage = extractHostFailureMessage(bootResult);
                }
            }

            selectedOnline = HostShellEngine.isHostReady(getApplicationContext())
                    || HostShellEngine.isHostRunning(getApplicationContext())
                    || HostShellEngine.isHostStarting(getApplicationContext());
        }

        if (!selectedOnline) {
            selectedOnline = isServerReachable(selectedServer);
        }

        if (selectedOnline) {
            return LaunchPreparation.ready();
        }

        return LaunchPreparation.blocked(
                localHostSelected && localHostFailureMessage != null
                        ? localHostFailureMessage
                        : "O servidor selecionado nao respondeu agora. Edite ou escolha outro no launcher.",
                -1
        );
    }

    private void handleLaunchPreparation(LaunchPreparation preparation) {
        // A sessão pode ter caído enquanto o jogo era preparado.
        if (isFinishing() || AuthGate.redirectIfSignedOut(this)) {
            return;
        }

        if (preparation == null) {
            launchInProgress = false;
            setLaunchControlsEnabled(true);
            return;
        }

        // Etapa 2E: a consulta pode ter terminado depois do toque no JOGAR. Nao abre o jogo.
        if (mandatoryUpdatePending && (preparation.launchGame || preparation.requiresDataUpdate)) {
            launchInProgress = false;
            setLaunchControlsEnabled(true);
            Toast.makeText(this, R.string.esc_upd_toast_mandatory, Toast.LENGTH_LONG).show();
            return;
        }

        if (preparation.requiresDataUpdate) {
            Intent intent = new Intent(this, UpdateActivity.class);
            intent.putExtra("mode", UpdateActivity.UpdateMode.GameDataUpdate.name());
            startActivity(intent);
            finish();
            return;
        }

        if (preparation.launchGame) {
            launchGameActivity();
            return;
        }

        launchInProgress = false;
        setLaunchControlsEnabled(true);
        if (preparation.message != null && !preparation.message.trim().isEmpty()) {
            Toast.makeText(this, preparation.message, Toast.LENGTH_LONG).show();
        }
        if (preparation.tabToOpen >= 0) {
            openTab(preparation.tabToOpen);
        }
    }

    private void setLaunchControlsEnabled(boolean enabled) {
        View playButton = findViewById(R.id.play_button);
        if (playButton != null) {
            playButton.setEnabled(enabled);
            playButton.setAlpha(enabled ? 1.0f : 0.72f);
        }
    }

    private void launchGameActivity() {
        Intent intent = new Intent(this, SAMP.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        startActivity(intent);
        overridePendingTransition(0, 0);
        finish();
    }

    private void launchInstalledGameApk() {
        ServerConfigManager.ServerOption selectedServer = ServerConfigManager.getSelectedServer(this);
        if (selectedServer == null || !selectedServer.isValid()) {
            Toast.makeText(this, "Adicione e selecione um servidor antes de abrir o game.", Toast.LENGTH_LONG).show();
            openTab(TAB_SETTINGS);
            return;
        }

        Intent intent = new Intent();
        intent.setClassName(BuildConfig.XYRON_GAME_PACKAGE, "com.xyron.game.launcher.EntryActivity");
        intent.putExtra(SAMP.EXTRA_SERVER_IP, selectedServer.host);
        intent.putExtra(SAMP.EXTRA_SERVER_PORT, selectedServer.port);

        String nickname = readConfiguredNickname();
        if (!nickname.isEmpty()) {
            intent.putExtra(SAMP.EXTRA_NICKNAME, nickname);
        }

        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Instale o APK News RP para entrar no servidor.", Toast.LENGTH_LONG).show();
        }
    }

    private String readConfiguredNickname() {
        if (getExternalFilesDir(null) == null) {
            return "";
        }

        File settingsFile = new File(getExternalFilesDir(null), "SAMP/settings.ini");
        if (!settingsFile.exists()) {
            return "";
        }

        try {
            Wini wini = new Wini(settingsFile);
            String nickname = wini.get("client", "name");
            return nickname == null ? "" : nickname.trim();
        } catch (IOException ignored) {
            return "";
        }
    }

    private boolean isServerReachable(ServerConfigManager.ServerOption option) {
        if (option == null || !option.isValid()) {
            return false;
        }
        SampQueryApi queryApi = new SampQueryApi(option.host, option.port, 500);
        try {
            return queryApi.isOnline();
        } finally {
            queryApi.close();
        }
    }

    private boolean shouldAllowImmediateLocalLaunch(ServerConfigManager.ServerOption option) {
        if (option == null || !option.isValid()) {
            return false;
        }

        if (!isLocalHostOption(option)) {
            return false;
        }

        return HostShellEngine.isHostReady(getApplicationContext())
                || HostShellEngine.isHostRunning(getApplicationContext())
                || HostShellEngine.isHostStarting(getApplicationContext());
    }

    private boolean isLocalHostOption(ServerConfigManager.ServerOption option) {
        if (option == null || !option.isValid()) {
            return false;
        }
        boolean localLoopback = "127.0.0.1".equals(option.host) || "localhost".equalsIgnoreCase(option.host);
        return localLoopback && option.port == 7777;
    }

    private String extractHostFailureMessage(HostShellEngine.CommandResult result) {
        if (result == null || result.output == null || result.output.trim().isEmpty()) {
            return "O host local nao respondeu agora. Abra a aba Host para revisar a base e tentar de novo.";
        }

        String message = result.output.trim();
        int lineBreak = message.indexOf('\n');
        if (lineBreak > 0) {
            message = message.substring(0, lineBreak).trim();
        }
        return message;
    }

    private static final class LaunchPreparation {
        final boolean launchGame;
        final boolean requiresDataUpdate;
        final String message;
        final int tabToOpen;

        private LaunchPreparation(boolean launchGame,
                                  boolean requiresDataUpdate,
                                  String message,
                                  int tabToOpen) {
            this.launchGame = launchGame;
            this.requiresDataUpdate = requiresDataUpdate;
            this.message = message;
            this.tabToOpen = tabToOpen;
        }

        static LaunchPreparation ready() {
            return new LaunchPreparation(true, false, null, -1);
        }

        static LaunchPreparation updateRequired() {
            return new LaunchPreparation(false, true, null, -1);
        }

        static LaunchPreparation blocked(String message, int tabToOpen) {
            return new LaunchPreparation(false, false, message, tabToOpen);
        }
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (AuthGate.redirectIfSignedOut(this)) {
            return;
        }
        supportRequestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setContentView(R.layout.activity_main);

        Config.mainContext = this;
        mServersFavouriteList = new ArrayList<>();

        ConfigValidator.validateConfigFiles(this);
        ServerConfigManager.ensureSelectedServer(this);
        activeTabs = resolveActiveTabs();

        File file = new File(getExternalFilesDir(null) + "/download/update.apk");
        file.getParentFile().mkdirs();
        if (file.exists()) {
            file.delete();
        }

        boolean theme = mPref.getBoolean("theme", false);
        changeTheme(theme);

        FragmentManager fm = getSupportFragmentManager();
        ViewPagerAdapter sa = new ViewPagerAdapter(fm);
        pager = findViewById(R.id.fragment_place);
        pager.setAdapter(sa);

        // BotÃµes do menu
        ImageButton btnHome = findViewById(R.id.btn_home);
        ImageButton btnServers = findViewById(R.id.btn_servers);
        ImageButton btnHost = findViewById(R.id.btn_host);
        ImageButton btnFiles = findViewById(R.id.btn_files);
        ImageButton btnEditor = findViewById(R.id.btn_editor);
        ImageButton btnWorkbench = findViewById(R.id.btn_workbench);
        ImageButton btnDonate = findViewById(R.id.btn_donate);
        ImageButton btnSettings = findViewById(R.id.btn_settings);
        ImageButton btnCredits = findViewById(R.id.btn_credits);

        configureNavButton(btnHome);
        configureNavButton(btnServers);
        configureNavButton(btnHost);
        configureNavButton(btnFiles);
        configureNavButton(btnEditor);
        configureNavButton(btnWorkbench);
        configureNavButton(btnDonate);
        configureNavButton(btnSettings);
        configureNavButton(btnCredits);

        configureNavShortcut(findViewById(R.id.nav_item_home), TAB_HOME);
        configureNavShortcut(findViewById(R.id.nav_item_servers), TAB_SERVERS);
        configureNavShortcut(findViewById(R.id.nav_item_host), TAB_HOST);
        configureNavShortcut(findViewById(R.id.nav_item_files), TAB_HOST_FILES);
        configureNavShortcut(findViewById(R.id.nav_item_editor), TAB_EDITOR);
        configureNavShortcut(findViewById(R.id.nav_item_workbench), TAB_WORKBENCH);
        configureNavShortcut(findViewById(R.id.nav_item_donate), TAB_STORE);
        configureNavShortcut(findViewById(R.id.nav_item_settings), TAB_SETTINGS);
        configureNavShortcut(findViewById(R.id.nav_item_credits), TAB_CREDITS);
        applyRoleNavigation();

        btnHome.setOnClickListener(v -> {
            openTab(TAB_HOME);
        });

        btnServers.setOnClickListener(v -> {
            openTab(TAB_SERVERS);
        });

        btnHost.setOnClickListener(v -> {
            openTab(TAB_HOST);
        });

        btnFiles.setOnClickListener(v -> {
            openTab(TAB_HOST_FILES);
        });

        btnEditor.setOnClickListener(v -> {
            openTab(TAB_EDITOR);
        });

        btnWorkbench.setOnClickListener(v -> {
            openTab(TAB_WORKBENCH);
        });

        btnDonate.setOnClickListener(v -> {
            openTab(TAB_STORE);
        });

        btnSettings.setOnClickListener(v -> {
            openTab(TAB_SETTINGS);
        });

        btnCredits.setOnClickListener(v -> {
            openTab(TAB_CREDITS);
        });

        openTab(resolveInitialTab());

        // Verifica atualizacao do APK a cada abertura do app. O painel da Home mostra o resultado.
        // Se a Activity foi apenas recriada, nao pisca "verificando": so aparece se houver novidade.
        checkForAppUpdate(savedInstanceState != null);
    }

    // =====================================================================================
    // Atualizador do app: consulta -> painel na Home -> download -> validacao -> instalador.
    // A MainActivity controla tudo (estado, download, instalacao). A HomeFragment apenas
    // desenha o painel a partir do AppUpdateUiState que recebe aqui. Como o estado mora na
    // Activity, o progresso continua ao trocar de aba ou quando a Home e recriada.
    // =====================================================================================

    public interface AppUpdateUiListener {
        /** Sempre chamado na thread principal. */
        void onAppUpdateUiChanged(@NonNull AppUpdateUiState state);
    }

    private final List<AppUpdateUiListener> appUpdateUiListeners = new ArrayList<>();
    private AppUpdateUiState appUpdateUiState = AppUpdateUiState.hidden();
    private AppUpdateUiState.Phase updatePhase = AppUpdateUiState.Phase.HIDDEN;
    private String updateMessage = "";                 // mensagem de erro / instalador
    private long updateDownloadedBytes;
    private long updateTotalBytes = -1;

    private AppUpdateChecker.Result appUpdateResult;   // ultima versao nova encontrada (null = nenhuma)
    private AppUpdateDownloader appUpdateDownloader;
    private File downloadedUpdateApk;                  // APK ja baixado e ainda nao instalado
    private boolean mandatoryUpdatePending;            // true = JOGAR so atualiza, nunca abre o jogo
    private boolean updateBusy;                        // baixando ou verificando
    private boolean updateCancelRequested;
    private boolean awaitingInstallPermission;         // foi para a tela "apps desconhecidos"
    private boolean installingReusedFile;              // APK ja estava no disco (nao baixado agora)

    // ---------- Ligacao com a Home ----------

    /** A Home se registra ao criar a view e recebe o estado atual na hora. */
    public void addAppUpdateUiListener(@NonNull AppUpdateUiListener listener) {
        if (!appUpdateUiListeners.contains(listener)) {
            appUpdateUiListeners.add(listener);
        }
        listener.onAppUpdateUiChanged(appUpdateUiState);
    }

    public void removeAppUpdateUiListener(@NonNull AppUpdateUiListener listener) {
        appUpdateUiListeners.remove(listener);
    }

    /** True quando a atualizacao e obrigatoria: o JOGAR so atualiza e nao abre o jogo. */
    public boolean isMandatoryUpdatePending() {
        return mandatoryUpdatePending;
    }

    /** Botao principal do painel (ATUALIZAR / INSTALAR / CONTINUAR / TENTAR DE NOVO). */
    public void onUpdatePanelActionClicked() {
        beginUpdate();
    }

    /**
     * Botao secundario do painel. Durante o download opcional ele cancela; nos outros estados
     * opcionais ele dispensa a atualizacao ("Agora nao"). Em atualizacao obrigatoria nao faz nada.
     */
    public void onUpdatePanelSecondaryClicked() {
        if (mandatoryUpdatePending) {
            return;
        }
        if (updateBusy) {
            requestCancelDownload();
            return;
        }
        declineOptionalUpdate();
    }

    // ---------- Estado -> painel ----------

    private void setUpdatePhase(AppUpdateUiState.Phase phase, String message) {
        updatePhase = phase;
        updateMessage = message == null ? "" : message;
        publishUpdateUi();
    }

    private void publishUpdateUi() {
        appUpdateUiState = buildUpdateUiState();
        for (AppUpdateUiListener listener : new ArrayList<>(appUpdateUiListeners)) {
            listener.onAppUpdateUiChanged(appUpdateUiState);
        }
    }

    private AppUpdateUiState buildUpdateUiState() {
        final boolean mandatory = mandatoryUpdatePending;
        final String notNow = mandatory ? null : getString(R.string.esc_upd_btn_not_now);
        final String versionName = appUpdateResult == null ? "" : appUpdateResult.versionName;
        final String mandatoryHint = mandatory ? getString(R.string.esc_upd_hint_mandatory) : "";

        switch (updatePhase) {
            case CHECKING:
                return new AppUpdateUiState.Builder(updatePhase, false)
                        .title(getString(R.string.esc_upd_checking_title))
                        .indeterminateProgress()
                        .detail(getString(R.string.esc_upd_checking_detail))
                        .build();

            case AVAILABLE:
                return new AppUpdateUiState.Builder(updatePhase, mandatory)
                        .title(getString(R.string.esc_upd_available_title))
                        .detail(getString(R.string.esc_upd_available_detail, versionName))
                        .hint(mandatory
                                ? getString(R.string.esc_upd_hint_mandatory)
                                : getString(R.string.esc_upd_hint_optional))
                        .action(getString(R.string.esc_upd_btn_update))
                        .secondary(notNow)
                        .build();

            case DOWNLOADING: {
                AppUpdateUiState.Builder b = new AppUpdateUiState.Builder(updatePhase, mandatory)
                        .title(getString(R.string.esc_upd_downloading_title))
                        .hint(mandatory ? getString(R.string.esc_upd_hint_mandatory_busy) : "")
                        .secondary(mandatory ? null : getString(R.string.esc_upd_btn_cancel));
                if (updateTotalBytes > 0) {
                    int percent = (int) Math.min(100L, (updateDownloadedBytes * 100L) / updateTotalBytes);
                    b.progress(percent)
                            .percent(percent + "%")
                            .detail(getString(R.string.esc_upd_downloading_detail,
                                    formatBytes(updateDownloadedBytes), formatBytes(updateTotalBytes)));
                } else if (updateDownloadedBytes > 0) {
                    // O servidor nao informou o tamanho total: nao inventa porcentagem.
                    b.indeterminateProgress()
                            .detail(getString(R.string.esc_upd_downloading_unknown,
                                    formatBytes(updateDownloadedBytes)));
                } else {
                    b.indeterminateProgress()
                            .detail(getString(R.string.esc_upd_downloading_start));
                }
                return b.build();
            }

            case CANCELLING:
                return new AppUpdateUiState.Builder(updatePhase, mandatory)
                        .title(getString(R.string.esc_upd_cancelling_title))
                        .indeterminateProgress()
                        .detail(getString(R.string.esc_upd_cancelling_detail))
                        .build();

            case CANCELLED:
                return new AppUpdateUiState.Builder(updatePhase, mandatory)
                        .title(getString(R.string.esc_upd_cancelled_title))
                        .detail(getString(R.string.esc_upd_cancelled_detail))
                        .hint(mandatoryHint)
                        .action(getString(R.string.esc_upd_btn_update))
                        .secondary(notNow)
                        .build();

            case VERIFYING:
                return new AppUpdateUiState.Builder(updatePhase, mandatory)
                        .title(getString(R.string.esc_upd_verifying_title))
                        .indeterminateProgress()
                        .detail(getString(R.string.esc_upd_verifying_detail))
                        .hint(mandatory ? getString(R.string.esc_upd_hint_mandatory_busy) : "")
                        .build();

            case AWAITING_INSTALL:
                return new AppUpdateUiState.Builder(updatePhase, mandatory)
                        .title(getString(R.string.esc_upd_install_title))
                        .progress(100)
                        .percent("100%")
                        .detail(getString(R.string.esc_upd_install_detail))
                        .hint(getString(R.string.esc_upd_install_hint))
                        .action(getString(R.string.esc_upd_btn_install))
                        .secondary(notNow)
                        .build();

            case NEEDS_PERMISSION:
                return new AppUpdateUiState.Builder(updatePhase, mandatory)
                        .title(getString(R.string.esc_upd_permission_title))
                        .detail(updateMessage)
                        .hint(getString(R.string.esc_upd_permission_hint))
                        .action(getString(R.string.esc_upd_btn_continue))
                        .secondary(notNow)
                        .build();

            case ERROR:
                return new AppUpdateUiState.Builder(updatePhase, mandatory)
                        .title(getString(R.string.esc_upd_error_title))
                        .detail(updateMessage)
                        .hint(mandatoryHint)
                        .action(getString(R.string.esc_upd_btn_retry))
                        .secondary(notNow)
                        .build();

            case HIDDEN:
            default:
                return AppUpdateUiState.hidden();
        }
    }

    private String formatBytes(long bytes) {
        return android.text.format.Formatter.formatShortFileSize(this, Math.max(0L, bytes));
    }

    // ---------- Consulta ----------

    // Consulta o version.json em segundo plano. Erro de rede/GitHub nunca bloqueia nada.
    private void checkForAppUpdate(final boolean silentWhileChecking) {
        if (!silentWhileChecking && !updateBusy) {
            setUpdatePhase(AppUpdateUiState.Phase.CHECKING, null);
        }
        AppUpdateChecker.check(this, result -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            handleAppUpdateResult(result);
        });
    }

    private void handleAppUpdateResult(AppUpdateChecker.Result result) {
        if (result.isUpdateAvailable()) {
            appUpdateResult = result;
            mandatoryUpdatePending = result.mandatory;
            if (updateBusy) {
                publishUpdateUi(); // Ja esta baixando/verificando: so atualiza o "obrigatoria".
            } else {
                setUpdatePhase(AppUpdateUiState.Phase.AVAILABLE, null);
            }
            return;
        }

        if (result.status == AppUpdateChecker.Status.UP_TO_DATE) {
            // Versao em dia (ex.: acabou de instalar a atualizacao): libera tudo e limpa sobras.
            appUpdateResult = null;
            mandatoryUpdatePending = false;
            if (!updateBusy) {
                deleteUpdateFiles();
                setUpdatePhase(AppUpdateUiState.Phase.HIDDEN, null);
            }
            return;
        }

        // Erro de conexao / JSON / dados incompletos: NAO bloqueia o jogo e some o "verificando".
        if (updatePhase == AppUpdateUiState.Phase.CHECKING) {
            setUpdatePhase(AppUpdateUiState.Phase.HIDDEN, null);
        }
    }

    // ---------- Cancelar / dispensar ----------

    // Jogador escolheu "Agora nao" numa atualizacao opcional.
    private void declineOptionalUpdate() {
        if (mandatoryUpdatePending) {
            return; // Obrigatoria nunca e dispensada.
        }
        awaitingInstallPermission = false;
        if (!updateBusy) {
            deleteUpdateFiles();
            setUpdatePhase(AppUpdateUiState.Phase.HIDDEN, null);
        }
    }

    // So cancela download OPCIONAL. Atualizacao obrigatoria nao pode ser cancelada.
    private void requestCancelDownload() {
        if (mandatoryUpdatePending
                || appUpdateDownloader == null
                || !appUpdateDownloader.isRunning()
                || updateCancelRequested) {
            return; // Nada para cancelar (ex.: ja esta validando).
        }
        updateCancelRequested = true;
        appUpdateDownloader.cancel();
        setUpdatePhase(AppUpdateUiState.Phase.CANCELLING, null);
    }

    // ---------- Fluxo: baixar -> verificar -> instalar ----------

    // Botao principal do painel e toque no JOGAR obrigatorio.
    private void beginUpdate() {
        if (appUpdateResult == null || updateBusy) {
            return;
        }

        // APK completo ja na memoria da sessao: so valida e instala, sem baixar de novo.
        File apk = downloadedUpdateApk;
        installingReusedFile = false;
        if (apk == null || !apk.isFile()) {
            // O Android pode reiniciar o app ao conceder "apps desconhecidos": se o APK completo
            // ainda estiver no disco, reaproveita em vez de baixar outra vez.
            File onDisk = AppUpdateDownloader.getUpdateFile(this);
            if (onDisk.isFile() && onDisk.length() > 0) {
                apk = onDisk;
                installingReusedFile = true;
            } else {
                apk = null;
            }
        }

        if (apk != null) {
            downloadedUpdateApk = apk;
            startUpdateInstall(apk);
        } else {
            downloadedUpdateApk = null;
            startUpdateDownload();
        }
    }

    private void startUpdateDownload() {
        final AppUpdateChecker.Result update = appUpdateResult;
        if (update == null) {
            return;
        }
        updateBusy = true;
        updateCancelRequested = false;
        awaitingInstallPermission = false;
        installingReusedFile = false;
        updateDownloadedBytes = 0;
        updateTotalBytes = -1;
        setUpdatePhase(AppUpdateUiState.Phase.DOWNLOADING, null);

        final AppUpdateDownloader downloader = new AppUpdateDownloader(this);
        appUpdateDownloader = downloader;
        downloader.start(update.apkUrl, new AppUpdateDownloader.Listener() {
            @Override
            public void onProgress(long downloadedBytes, long totalBytes) {
                if (isUpdateCallbackValid(downloader)) {
                    showDownloadProgress(downloadedBytes, totalBytes);
                }
            }

            @Override
            public void onSuccess(File apkFile) {
                if (isUpdateCallbackValid(downloader)) {
                    onUpdateDownloaded(apkFile);
                }
            }

            @Override
            public void onError(AppUpdateDownloader.ErrorType type, String message) {
                if (isUpdateCallbackValid(downloader)) {
                    onUpdateDownloadFailed(type, message);
                }
            }
        });
    }

    private boolean isUpdateCallbackValid(AppUpdateDownloader downloader) {
        return !isFinishing() && !isDestroyed() && appUpdateDownloader == downloader;
    }

    private void showDownloadProgress(long downloadedBytes, long totalBytes) {
        if (updateCancelRequested) {
            return;
        }
        updateDownloadedBytes = downloadedBytes;
        updateTotalBytes = totalBytes;
        if (updatePhase == AppUpdateUiState.Phase.DOWNLOADING) {
            publishUpdateUi();
        }
    }

    private void onUpdateDownloaded(File apk) {
        updateBusy = false;
        if (updateCancelRequested) {
            // O cancelamento chegou junto com o fim do download: respeita o jogador.
            finishCancelledDownload();
            return;
        }
        downloadedUpdateApk = apk;
        startUpdateInstall(apk);
    }

    private void onUpdateDownloadFailed(AppUpdateDownloader.ErrorType type, String message) {
        updateBusy = false;
        if (type == AppUpdateDownloader.ErrorType.CANCELLED || updateCancelRequested) {
            finishCancelledDownload();
            return;
        }
        deleteUpdateFiles();
        setUpdatePhase(AppUpdateUiState.Phase.ERROR, message);
    }

    private void finishCancelledDownload() {
        updateCancelRequested = false;
        deleteUpdateFiles();
        setUpdatePhase(AppUpdateUiState.Phase.CANCELLED, null);
    }

    private void startUpdateInstall(File apk) {
        AppUpdateChecker.Result update = appUpdateResult;
        if (update == null) {
            return;
        }
        updateBusy = true;
        awaitingInstallPermission = false;
        setUpdatePhase(AppUpdateUiState.Phase.VERIFYING, null);
        AppUpdateInstaller.installAsync(this, apk, update.sha256, this::handleUpdateInstallResult);
    }

    private void handleUpdateInstallResult(AppUpdateInstaller.Result result) {
        updateBusy = false;

        if (result.isInstallerOpened()) {
            awaitingInstallPermission = false;
            setUpdatePhase(AppUpdateUiState.Phase.AWAITING_INSTALL, result.message);
            return;
        }

        if (result.needsInstallPermission()) {
            // Mantem o APK: ao voltar da tela de permissao, continua sem baixar de novo.
            awaitingInstallPermission = true;
            setUpdatePhase(AppUpdateUiState.Phase.NEEDS_PERMISSION, result.message);
            return;
        }

        awaitingInstallPermission = false;
        if (result.status == AppUpdateInstaller.Status.ERROR_OPEN_INSTALLER) {
            // O arquivo e valido; so nao foi possivel abrir o instalador. Pode tentar de novo.
            setUpdatePhase(AppUpdateUiState.Phase.ERROR, result.message);
            return;
        }

        // Arquivo reprovado (SHA-256, pacote, versao, assinatura...): descarta.
        boolean reused = installingReusedFile;
        installingReusedFile = false;
        deleteUpdateFiles();
        if (reused && result.status != AppUpdateInstaller.Status.ERROR_UNKNOWN) {
            // Era uma sobra no disco (talvez de outra versao): baixa um APK novo automaticamente.
            startUpdateDownload();
            return;
        }
        setUpdatePhase(AppUpdateUiState.Phase.ERROR, result.message);
    }

    private boolean canInstallPackages() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                || getPackageManager().canRequestPackageInstalls();
    }

    // Remove o APK baixado e o .part do downloader.
    private void deleteUpdateFiles() {
        downloadedUpdateApk = null;
        installingReusedFile = false;
        File apk = AppUpdateDownloader.getUpdateFile(this);
        File part = new File(apk.getParentFile(), AppUpdateDownloader.FILE_NAME + ".part");
        if (apk.exists()) {
            apk.delete();
        }
        if (part.exists()) {
            part.delete();
        }
    }

    // ---------- Integracao com o botao JOGAR ----------

    // JOGAR continua escrito JOGAR. Com atualizacao obrigatoria pendente, tocar nele inicia
    // (ou retoma) a atualizacao e o jogo nao abre. Ignorado se ja estiver baixando/validando.
    private void startMandatoryUpdateFromPlayButton() {
        if (appUpdateResult == null) {
            return;
        }
        beginUpdate();
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (AuthGate.redirectIfSignedOut(this)) {
            return;
        }
        AuthGate.renewSession(this);

        // Voltou da tela "instalar apps desconhecidos": se agora pode instalar, continua sem baixar de novo.
        if (awaitingInstallPermission
                && !updateBusy
                && updatePhase == AppUpdateUiState.Phase.NEEDS_PERMISSION
                && canInstallPackages()) {
            beginUpdate();
        }
    }

    @Override
    protected void onDestroy() {
        if (appUpdateDownloader != null && appUpdateDownloader.isRunning()) {
            appUpdateDownloader.cancel(); // O downloader apaga o .part sozinho ao cancelar.
        }
        appUpdateDownloader = null;
        appUpdateUiListeners.clear();
        super.onDestroy();
    }

    // Aba aberta no momento (-1 = ainda nao abriu nenhuma). Usada pelo botao Voltar.
    private int currentTabIndex = -1;

    public void openTab(int index) {
        int tabIndex = isTabAllowed(index) ? index : getDefaultTabForRole();
        int pagerPosition = findPagerPositionForTab(tabIndex);
        if (pagerPosition < 0) {
            return;
        }
        if (pager != null) {
            pager.setCurrentItem(pagerPosition);
        }
        currentTabIndex = tabIndex;
        updateSelectedTab(tabIndex);
    }

    public void changeTheme(boolean theme) {
        findViewById(R.id.main_layout).setBackgroundResource(R.drawable.launcher_app_background);
    }

    public class ViewPagerAdapter extends FragmentPagerAdapter {
        public ViewPagerAdapter(FragmentManager fragmentManager) {
            super(fragmentManager, BEHAVIOR_RESUME_ONLY_CURRENT_FRAGMENT);
        }

        @NonNull
        @Override
        public Fragment getItem(int position) {
            int tabIndex = activeTabs != null && position >= 0 && position < activeTabs.length
                    ? activeTabs[position]
                    : TAB_HOME;
            switch (tabIndex) {
                case TAB_HOME:
                    return new HomeFragment();
                case TAB_SERVERS:
                    return new ServersFragment();
                case TAB_HOST:
                    return new HostFragment();
                case TAB_HOST_FILES:
                    return new HostFilesFragment();
                case TAB_EDITOR:
                    return new EditorFragment();
                case TAB_WORKBENCH:
                    return new WorkbenchFragment();
                case TAB_STORE:
                    return new DonateFragment();
                case TAB_SETTINGS:
                    return new SettingsFragment();
                case TAB_CREDITS:
                    return new CreditsFragment();
                default:
                    return new HomeFragment();
            }
        }

        @Override
        public int getCount() {
            return activeTabs == null ? 0 : activeTabs.length;
        }
    }

    public boolean isTabAllowed(int tabIndex) {
        if (activeTabs == null) {
            return true;
        }

        for (int activeTab : activeTabs) {
            if (activeTab == tabIndex) {
                return true;
            }
        }
        return false;
    }

    private int[] resolveActiveTabs() {
        return new int[] {
                TAB_HOME,
                TAB_SERVERS,
                TAB_HOST,
                TAB_HOST_FILES,
                TAB_EDITOR,
                TAB_WORKBENCH,
                TAB_STORE,
                TAB_SETTINGS,
                TAB_CREDITS
        };
    }

    private int resolveInitialTab() {
        int requestedTab = getIntent().getIntExtra(EntryActivity.EXTRA_INITIAL_TAB, getDefaultTabForRole());
        return isTabAllowed(requestedTab) ? requestedTab : getDefaultTabForRole();
    }

    private int getDefaultTabForRole() {
        return TAB_HOME;
    }

    private int findPagerPositionForTab(int tabIndex) {
        if (activeTabs == null) {
            return -1;
        }

        for (int i = 0; i < activeTabs.length; i++) {
            if (activeTabs[i] == tabIndex) {
                return i;
            }
        }
        return -1;
    }

    private void applyRoleNavigation() {
        int[] tabs = {
                TAB_HOME,
                TAB_SERVERS,
                TAB_HOST,
                TAB_HOST_FILES,
                TAB_EDITOR,
                TAB_WORKBENCH,
                TAB_STORE,
                TAB_SETTINGS,
                TAB_CREDITS
        };

        int[] items = {
                R.id.nav_item_home,
                R.id.nav_item_servers,
                R.id.nav_item_host,
                R.id.nav_item_files,
                R.id.nav_item_editor,
                R.id.nav_item_workbench,
                R.id.nav_item_donate,
                R.id.nav_item_settings,
                R.id.nav_item_credits
        };

        for (int i = 0; i < tabs.length; i++) {
            View item = findViewById(items[i]);
            if (item != null) {
                item.setVisibility(isTabAllowed(tabs[i]) ? View.VISIBLE : View.GONE);
            }
        }
    }

    private boolean isLauncherRole() {
        return "launcher".equals(BuildConfig.XYRON_APK_ROLE);
    }

    private boolean isToolsRole() {
        return "tools".equals(BuildConfig.XYRON_APK_ROLE);
    }

    private void updateSelectedTab(int selected) {
        int[] buttons = {
                R.id.btn_home,
                R.id.btn_servers,
                R.id.btn_host,
                R.id.btn_files,
                R.id.btn_editor,
                R.id.btn_workbench,
                R.id.btn_donate,
                R.id.btn_settings,
                R.id.btn_credits
        };

        int[] items = {
                R.id.nav_item_home,
                R.id.nav_item_servers,
                R.id.nav_item_host,
                R.id.nav_item_files,
                R.id.nav_item_editor,
                R.id.nav_item_workbench,
                R.id.nav_item_donate,
                R.id.nav_item_settings,
                R.id.nav_item_credits
        };

        int[] labels = {
                R.id.nav_label_home,
                R.id.nav_label_servers,
                R.id.nav_label_host,
                R.id.nav_label_files,
                R.id.nav_label_editor,
                R.id.nav_label_workbench,
                R.id.nav_label_donate,
                R.id.nav_label_settings,
                R.id.nav_label_credits
        };

        int activeLabelColor = getResources().getColor(R.color.launcher_accent_gold_bright);
        int inactiveLabelColor = getResources().getColor(R.color.launcher_text_muted);

        for (int i = 0; i < buttons.length; i++) {
            ImageButton btn = findViewById(buttons[i]);
            btn.setImageResource(i == selected ? tabSelectedImages[i] : tabImages[i]);
            btn.setBackgroundResource(i == selected
                    ? R.drawable.launcher_nav_button_active
                    : R.drawable.launcher_nav_button_idle);
            btn.setAlpha(i == selected ? 1.0f : 0.74f);

            View item = findViewById(items[i]);
            if (item != null) {
                item.setAlpha(i == selected ? 1.0f : 0.82f);
            }

            TextView label = findViewById(labels[i]);
            if (label != null) {
                label.setTextColor(i == selected ? activeLabelColor : inactiveLabelColor);
            }
        }
    }

    private void configureNavButton(ImageButton button) {
        if (button == null) {
            return;
        }
        button.setOnTouchListener(new ButtonAnimator(this, button));
    }

    private void configureNavShortcut(View shortcut, int tabIndex) {
        if (shortcut == null) {
            return;
        }
        shortcut.setOnTouchListener(new ButtonAnimator(this, shortcut));
        shortcut.setOnClickListener(v -> openTab(tabIndex));
    }

    @Override
    public void onBackPressed() {
        // O menu de baixo/topo esta escondido: o Voltar leva de qualquer aba para a Home.
        int homeTab = getDefaultTabForRole();
        if (currentTabIndex >= 0 && currentTabIndex != homeTab) {
            openTab(homeTab);
            return;
        }
        super.onBackPressed();
    }
}
