package com.xyron.game.launcher.fragments;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;

import com.xyron.game.BuildConfig;
import com.xyron.game.R;
import com.xyron.game.launcher.MainActivity;
import com.xyron.game.launcher.UpdateActivity;
import com.xyron.game.launcher.auth.AccountNicknameLabel;
import com.xyron.game.launcher.auth.AuthServices;
import com.xyron.game.launcher.util.AppUpdateUiState;
import com.xyron.game.launcher.util.ButtonAnimator;
import com.xyron.game.launcher.util.GameDataVerifier;
import com.xyron.game.launcher.util.NicknameStore;
import com.xyron.game.launcher.util.ServerConfigManager;



/**
 * Home do launcher ESCUNA (Etapa 2): botoes do topo, servidor, conta, JOGAR e status.
 */
public class HomeFragment extends Fragment {
    private static final String SERVER_NAME = "Escuna Roleplay";

    // Links: preencha quando tiver. Enquanto estiverem vazios, o botao mostra "em breve".
    private static final String DISCORD_URL = "";
    private static final String YOUTUBE_URL = "";
    private static final String SITE_URL = "";

    private TextView statusText;
    /** Nickname permanente da conta ESCUNA (só leitura). */
    private TextView accountNickname;
    private boolean hasGameData = true;

    // Painel de atualizacao do APK. Quem controla a atualizacao e a MainActivity: aqui so desenhamos.
    private View updatePanel;
    private View updateShade;
    private TextView updateTitle;
    private TextView updatePercent;
    private ProgressBar updateProgress;
    private TextView updateDetail;
    private TextView updateHint;
    private TextView updateActionButton;
    private TextView updateSecondaryButton;
    private final MainActivity.AppUpdateUiListener updateListener = this::renderUpdatePanel;

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View root = inflater.inflate(R.layout.fragment_home, container, false);

        statusText = root.findViewById(R.id.esc_status_text);
        accountNickname = root.findViewById(R.id.esc_account_nickname);
        // Toque só consulta o servidor de novo; o valor não pode ser editado.
        accountNickname.setOnClickListener(v -> loadAccountNickname());

        setupButton(root.findViewById(R.id.esc_btn_config), v -> openTab(MainActivity.TAB_SETTINGS));
        setupButton(root.findViewById(R.id.esc_btn_discord), v -> openLink(DISCORD_URL));
        setupButton(root.findViewById(R.id.esc_btn_youtube), v -> openLink(YOUTUBE_URL));
        setupButton(root.findViewById(R.id.esc_btn_site), v -> openLink(SITE_URL));

        setupButton(root.findViewById(R.id.esc_server_button), v -> openTab(MainActivity.TAB_SERVERS));

        setupButton(root.findViewById(R.id.play_button), v -> {
            // Atualizacao obrigatoria: o JOGAR inicia a atualizacao.
            if (getActivity() instanceof MainActivity
                    && ((MainActivity) getActivity()).isMandatoryUpdatePending()) {
                ((MainActivity) getActivity()).startGta();
                return;
            }
            // O jogo conecta com o nome da conta: sem ele, não abre.
            if (syncGameNickname().isEmpty()) {
                Toast.makeText(getContext(),
                        "Nome da conta ainda não carregado. Verifique a internet e tente novamente.",
                        Toast.LENGTH_LONG).show();
                loadAccountNickname();
                return;
            }
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).startGta();
            }
        });

        if (statusText != null) {
            statusText.setOnClickListener(v -> {
                if (!hasGameData) {
                    Intent intent = new Intent(requireContext(), UpdateActivity.class);
                    intent.putExtra("mode", UpdateActivity.UpdateMode.GameDataUpdate.name());
                    startActivity(intent);
                }
            });
        }

        setupUpdatePanel(root);

        updateStatus();
        return root;
    }

    @Override
    public void onDestroyView() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).removeAppUpdateUiListener(updateListener);
        }
        updatePanel = null;
        updateShade = null;
        updateTitle = null;
        updatePercent = null;
        updateProgress = null;
        updateDetail = null;
        updateHint = null;
        updateActionButton = null;
        updateSecondaryButton = null;
        accountNickname = null;
        super.onDestroyView();
    }

    @Override
    public void onResume() {
        super.onResume();
        syncGameNickname();
        loadAccountNickname();
        updateStatus();
    }

    // ---- Nickname permanente da conta ESCUNA ----

    // Mostra o valor salvo na sessao e confirma com o backend (GET /accounts/me).
    private void loadAccountNickname() {
        final TextView target = accountNickname;
        Context context = getContext();
        if (target == null || context == null) {
            return;
        }
        final Context app = context.getApplicationContext();
        target.setText(AccountNicknameLabel.loading(
                AuthServices.sessionManager(app).currentNickname()));
        AuthServices.nicknameService(app).checkAccountNickname(result -> {
            if (accountNickname != target) {
                return; // a tela foi fechada ou recriada
            }
            target.setText(AccountNicknameLabel.after(result.status, result.nickname,
                    AuthServices.sessionManager(app).currentNickname()));
            syncGameNickname();
        });
    }

    // ---- Painel de atualizacao do APK ----

    private void setupUpdatePanel(View root) {
        updatePanel = root.findViewById(R.id.home_update_panel);
        updateShade = root.findViewById(R.id.home_update_shade);
        updateTitle = root.findViewById(R.id.home_update_title);
        updatePercent = root.findViewById(R.id.home_update_percent);
        updateProgress = root.findViewById(R.id.home_update_progress);
        updateDetail = root.findViewById(R.id.home_update_detail);
        updateHint = root.findViewById(R.id.home_update_hint);
        updateActionButton = root.findViewById(R.id.home_update_action);
        updateSecondaryButton = root.findViewById(R.id.home_update_cancel);

        setupButton(updateActionButton, v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).onUpdatePanelActionClicked();
            }
        });
        setupButton(updateSecondaryButton, v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).onUpdatePanelSecondaryClicked();
            }
        });

        // Ao registrar, a MainActivity ja entrega o estado atual: o progresso continua
        // mesmo que esta Home tenha sido recriada ao trocar de aba.
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).addAppUpdateUiListener(updateListener);
        }
    }

    private void renderUpdatePanel(@NonNull AppUpdateUiState state) {
        if (updatePanel == null) {
            return;
        }
        boolean visible = state.isVisible();
        updatePanel.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (updateShade != null) {
            updateShade.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
        if (!visible) {
            return;
        }

        updateTitle.setText(state.title);
        updatePercent.setText(state.percentText);

        if (state.progressVisible) {
            updateProgress.setVisibility(View.VISIBLE);
            updateProgress.setIndeterminate(state.indeterminate);
            if (!state.indeterminate) {
                updateProgress.setMax(100);
                updateProgress.setProgress(state.progress);
            }
        } else {
            updateProgress.setVisibility(View.GONE);
        }

        updateDetail.setText(state.detail);
        updateDetail.setVisibility(state.detail.isEmpty() ? View.GONE : View.VISIBLE);

        updateHint.setText(state.hint);
        updateHint.setVisibility(state.hint.isEmpty() ? View.GONE : View.VISIBLE);

        showPanelButton(updateActionButton, state.actionLabel);
        showPanelButton(updateSecondaryButton, state.secondaryLabel);
    }

    private void showPanelButton(TextView button, String label) {
        if (button == null) {
            return;
        }
        if (label == null) {
            button.setVisibility(View.GONE);
        } else {
            button.setText(label);
            button.setVisibility(View.VISIBLE);
        }
    }

    private void setupButton(View view, View.OnClickListener listener) {
        if (view == null) {
            return;
        }
        view.setOnTouchListener(new ButtonAnimator(requireContext(), view));
        view.setOnClickListener(listener);
    }

    private void openTab(int tab) {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).openTab(tab);
        }
    }

    private void openLink(String url) {
        if (TextUtils.isEmpty(url)) {
            Toast.makeText(getContext(), "Link em breve.", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(getContext(), "Nao foi possivel abrir o link.", Toast.LENGTH_SHORT).show();
        }
    }

    // ---- Status (so o estado dos arquivos do jogo) ----

    private void updateStatus() {
        Context context = getContext();
        if (context == null || statusText == null) {
            return;
        }
        hasGameData = isLauncherRole() || GameDataVerifier.hasRequiredGameData(context);
        statusText.setText(hasGameData
                ? "Tudo pronto"
                : "Falta instalar os arquivos do jogo. Toque aqui para baixar.");
    }

    // ---- settings.ini ----

    // Grava no jogo o nome da conta logada (só para conectar; não é o nome do personagem).
    private String syncGameNickname() {
        Context context = getContext();
        return context == null ? "" : new NicknameStore(context).loadIntoGame();
    }

    private boolean isLauncherRole() {
        return "launcher".equals(BuildConfig.XYRON_APK_ROLE);
    }
}
