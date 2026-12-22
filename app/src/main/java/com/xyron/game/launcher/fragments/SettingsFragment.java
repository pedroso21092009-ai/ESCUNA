package com.xyron.game.launcher.fragments;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.SwitchCompat;
import androidx.fragment.app.Fragment;

import com.xyron.game.BuildConfig;
import com.xyron.game.R;
import com.xyron.game.launcher.EntryActivity;
import com.xyron.game.launcher.MainActivity;
import com.xyron.game.launcher.SplashActivity;
import com.xyron.game.launcher.AuthActivity;
import com.xyron.game.launcher.auth.AuthServices;
import com.xyron.game.launcher.auth.Callback;
import com.xyron.game.launcher.auth.ProfileInfo;
import com.xyron.game.launcher.auth.ProfileService;
import com.xyron.game.launcher.util.ButtonAnimator;
import com.xyron.game.launcher.util.NicknameStore;
import com.xyron.game.launcher.util.ServerConfigManager;
import com.xyron.game.launcher.util.SharedPreferenceCore;
import com.xyron.game.launcher.util.Util;

import org.ini4j.Wini;

import java.io.File;
import java.io.IOException;
import java.util.TimeZone;

public class SettingsFragment extends Fragment {

    private Wini mWini;
    private SwitchCompat mKeyboardSwitch;
    private SwitchCompat mVoipSwitch;
    private TextView nicknameValue;
    // Cada carga do perfil tem um número; respostas de cargas antigas são ignoradas.
    private int profileLoad;

    @Override
    public View onCreateView(LayoutInflater layoutInflater, ViewGroup viewGroup, Bundle bundle) {
        View view = layoutInflater.inflate(R.layout.fragment_settings, viewGroup, false);

        mKeyboardSwitch = view.findViewById(R.id.keyboard_switch);
        mVoipSwitch = view.findViewById(R.id.voip_switch);
        TextView reinstallButton = view.findViewById(R.id.button_reinstall);

        // Botao Voltar da tela (o menu antigo esta escondido): volta para a Home.
        View backButton = view.findViewById(R.id.settings_back_button);
        if (backButton != null) {
            backButton.setOnClickListener(v -> {
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).openTab(MainActivity.TAB_HOME);
                }
            });
        }

        // Menu lateral de categorias: Meu Perfil, Jogo, Voz e Manutencao.
        final View[] menuItems = {
                view.findViewById(R.id.settings_menu_profile),
                view.findViewById(R.id.settings_menu_game),
                view.findViewById(R.id.settings_menu_voice),
                view.findViewById(R.id.settings_menu_maintenance)
        };
        final View[] panels = {
                view.findViewById(R.id.settings_panel_profile),
                view.findViewById(R.id.settings_panel_game),
                view.findViewById(R.id.settings_panel_voice),
                view.findViewById(R.id.settings_panel_maintenance)
        };
        for (int i = 0; i < menuItems.length; i++) {
            final int index = i;
            if (menuItems[i] != null) {
                menuItems[i].setOnClickListener(v -> {
                    selectCategory(menuItems, panels, index);
                });
            }
        }
        selectCategory(menuItems, panels, 0);

        openSettingsFile();
        configureChatSpinner(view);
        loadNickname();

        // Editar nome e Adicionar servidor foram removidos desta tela (nick fica na Home;
        // so ha servidores fixos). showNicknameDialog() e showAddServerDialog() continuam no codigo.

        if (reinstallButton != null) {
            if (isLauncherRole()) {
                reinstallButton.setText("Abrir download do Game");
            } else if (isToolsRole()) {
                reinstallButton.setText("Download fica no Game");
            }
            reinstallButton.setOnTouchListener(new ButtonAnimator(getContext(), reinstallButton));
            reinstallButton.setOnClickListener(v -> handleDataAction());
        }

        // Etapa 3: "Sair da conta" (painel Manutencao).
        TextView logoutButton = view.findViewById(R.id.button_logout);
        if (logoutButton != null) {
            logoutButton.setOnTouchListener(new ButtonAnimator(getContext(), logoutButton));
            logoutButton.setOnClickListener(v -> confirmLogout(logoutButton));
        }

        if (mKeyboardSwitch != null) {
            mKeyboardSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton compoundButton, boolean checked) {
                    new SharedPreferenceCore().setBoolean(
                            requireContext().getApplicationContext(),
                            "ANDROID_KEYBOARD",
                            checked
                    );
                    saveIniValue("gui", "androidkeyboard23123", checked);
                }
            });
        }

        if (mVoipSwitch != null) {
            mVoipSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton compoundButton, boolean checked) {
                    new SharedPreferenceCore().setBoolean(
                            requireContext().getApplicationContext(),
                            "VOICE_CHAT_ENABLE",
                            checked
                    );
                    saveIniValue("gui", "VoiceChatEnable", checked);
                }
            });
        }

        return view;
    }

    // Preenche o painel Meu Perfil com os dados da sessao e da API.
    private void loadProfile(View view) {
        final int load = ++profileLoad;
        Context context = requireContext().getApplicationContext();

        String saved = AuthServices.sessionManager(context).currentNickname();
        setProfileText(view, R.id.profile_nickname,
                saved != null ? saved : "Nao definido");
        setProfileText(view, R.id.profile_account_id, "Carregando...");
        setProfileText(view, R.id.profile_created_at, "Carregando...");
        setProfileText(view, R.id.profile_discord_id, "Nao fornecido pela API");
        setProfileText(view, R.id.profile_discord, "Carregando...");
        setProfileText(view, R.id.profile_email, "Carregando...");
        view.findViewById(R.id.profile_status).setVisibility(View.GONE);

        ProfileService service = AuthServices.profileService(context);

        service.fetch(ProfileService.ACCOUNT_PATH, result -> {
            if (load != profileLoad || getView() != view) return;

            ProfileInfo.Account account =
                    ProfileInfo.parseAccount(result.body, TimeZone.getDefault());

            if (account == null) {
                setProfileText(view, R.id.profile_account_id, "Nao foi possivel carregar");
                setProfileText(view, R.id.profile_created_at, "Nao foi possivel carregar");
                showProfileError(view, result.status);
                return;
            }

            setProfileText(view, R.id.profile_account_id, account.id);
            setProfileText(view, R.id.profile_created_at,
                    account.createdAt != null ? account.createdAt : "Nao disponivel");
        });

        service.fetch(ProfileService.IDENTITIES_PATH, result -> {
            if (load != profileLoad || getView() != view) return;

            ProfileInfo.Discord discord = ProfileInfo.parseDiscord(result.body);

            if (discord == null) {
                setProfileText(view, R.id.profile_discord, "Nao foi possivel carregar");
                setProfileText(view, R.id.profile_email, "Nao foi possivel carregar");
                showProfileError(view, result.status);
                return;
            }

            if (!discord.linked) {
                setProfileText(view, R.id.profile_discord, "Nao vinculado");
                setProfileText(view, R.id.profile_email, "Nenhum e-mail vinculado");
                return;
            }

            setProfileText(view, R.id.profile_discord,
                    discord.username != null ? discord.username : "Nao disponivel");

            String email = discord.emailVerified && discord.email != null
                    ? discord.email : "Nao disponivel";
            setProfileText(view, R.id.profile_email, email);
        });
    }

    private void setProfileText(View view, int id, String text) {
        ((TextView) view.findViewById(id)).setText(text);
    }

    private void showProfileError(View view, ProfileService.Status status) {
        String message;
        switch (status) {
            case SESSION_EXPIRED:
                message = "Sua sessão expirou. Entre novamente.";
                break;
            case NO_CONNECTION:
                message = "Sem conexão com o servidor. Toque em Meu Perfil para tentar de novo.";
                break;
            case TOO_MANY_REQUESTS:
                message = "Muitas tentativas. Aguarde um minuto e tente de novo.";
                break;
            case NOT_CONFIGURED:
                message = "O servidor ESCUNA não está configurado.";
                break;
            default:
                message = "Erro no servidor. Toque em Meu Perfil para tentar de novo.";
                break;
        }
        setProfileText(view, R.id.profile_status, message);
        view.findViewById(R.id.profile_status).setVisibility(View.VISIBLE);
    }

    // Mostra o painel da categoria escolhida e destaca o item do menu.
    private void selectCategory(View[] menuItems, View[] panels, int selected) {
        for (int i = 0; i < menuItems.length; i++) {
            if (menuItems[i] != null) {
                menuItems[i].setSelected(i == selected);
            }
            if (panels[i] != null) {
                panels[i].setVisibility(i == selected ? View.VISIBLE : View.GONE);
            }
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (mKeyboardSwitch != null) {
            mKeyboardSwitch.setChecked(new SharedPreferenceCore().getBoolean(
                    requireContext().getApplicationContext(),
                    "ANDROID_KEYBOARD"
            ));
        }
        if (mVoipSwitch != null) {
            mVoipSwitch.setChecked(parseBooleanSetting(
                    readIniValue("gui", "VoiceChatEnable", "true"),
                    true
            ));
        }
        loadNickname();
        if (getView() != null) {
            loadProfile(getView());
        }
    }

    private void openSettingsFile() {
        if (getActivity() == null || getActivity().getExternalFilesDir(null) == null) {
            return;
        }

        File file = new File(getActivity().getExternalFilesDir(null), "SAMP/settings.ini");
        try {
            if (!file.exists()) {
                File parent = file.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                file.createNewFile();
            }
            mWini = new Wini(file);
        } catch (IOException e) {
            mWini = null;
            e.printStackTrace();
        }
    }

    private void configureChatSpinner(View view) {
        Spinner spinner = view.findViewById(R.id.chat_count_select);
        if (spinner == null) {
            return;
        }

        String[] sort = {"5", "10", "15", "20"};
        ArrayAdapter<String> adapter = new ArrayAdapter<>(requireActivity(), R.layout.spinner_item, sort);
        adapter.setDropDownViewResource(R.layout.spinner_dropdown_item);
        spinner.setAdapter(adapter);

        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> adapterView, View selectedView, int index, long id) {
                int chatCount = 5;
                switch (index) {
                    case 1:
                        chatCount = 10;
                        break;
                    case 2:
                        chatCount = 15;
                        break;
                    case 3:
                        chatCount = 20;
                        break;
                    default:
                        chatCount = 5;
                        break;
                }

                Log.d("x1y2z", "chatCount " + chatCount);
                saveIniValue("gui", "ChatMaxMessages", chatCount);
            }

            @Override
            public void onNothingSelected(AdapterView<?> adapterView) {
            }
        });

        String message = readIniValue("gui", "ChatMaxMessages", "5");
        switch (message) {
            case "10":
                spinner.setSelection(1);
                break;
            case "15":
                spinner.setSelection(2);
                break;
            case "20":
                spinner.setSelection(3);
                break;
            default:
                spinner.setSelection(0);
                break;
        }
    }

    private void loadNickname() {
        if (nicknameValue == null) {
            return;
        }

        String nickname = new NicknameStore(requireContext()).loadIntoGame();
        nicknameValue.setText(nickname.isEmpty() ? "Nenhum nome definido" : nickname);
    }

    private void saveNickname(String nickname) {
        if (nickname.isEmpty()) {
            Toast.makeText(getContext(), "Digite um nome para salvar no jogo.", Toast.LENGTH_SHORT).show();
            return;
        }

        if (!saveIniValue("client", "name", nickname)) {
            Toast.makeText(getContext(), "Nao foi possivel salvar o nome.", Toast.LENGTH_SHORT).show();
            return;
        }

        new NicknameStore(requireContext()).remember(nickname);
        Toast.makeText(getContext(), "Nome salvo no launcher e no arquivo do jogo.", Toast.LENGTH_SHORT).show();
        loadNickname();
    }

    private void handleDataAction() {
        if (getActivity() == null) {
            return;
        }

        if (isLauncherRole()) {
            launchGameDataUpdate();
            return;
        }

        if (isToolsRole()) {
            Toast.makeText(getContext(), "Baixe ou reinstale a data pelo APK News RP.", Toast.LENGTH_LONG).show();
            return;
        }

        File dir = new File(getActivity().getExternalFilesDir(null) + "/");
        Util.delete(dir);
        Intent intent = new Intent(getActivity(), EntryActivity.class);
        intent.putExtra(EntryActivity.EXTRA_FORCE_UPDATE_DATA, true);
        startActivity(intent);
        getActivity().finish();
    }

    // ---------------------------------------------------------------- Etapa 3: sair da conta

    private void confirmLogout(TextView logoutButton) {
        if (getContext() == null) {
            return;
        }
        new AlertDialog.Builder(requireContext())
                .setTitle("Sair da conta")
                .setMessage("Você vai sair da sua conta ESCUNA neste aparelho e precisará entrar "
                        + "com o Discord novamente. Os dados do jogo e as configurações do "
                        + "launcher não serão apagados.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Sair", (dialog, which) -> performLogout(logoutButton))
                .show();
    }

    private void performLogout(TextView logoutButton) {
        if (getActivity() == null) {
            return;
        }
        final android.app.Activity activity = getActivity();
        final Context appContext = activity.getApplicationContext();
        logoutButton.setEnabled(false);

        // 1) Os tokens locais sao apagados na hora; 2) o servidor e avisado em seguida.
        // Se o servidor estiver fora do ar, a sessao local ja foi apagada de qualquer forma.
        AuthServices.sessionManager(appContext).logout(new Callback<Boolean>() {
            @Override
            public void onResult(Boolean cleared) {
                if (cleared == null || !cleared) {
                    logoutButton.setEnabled(true);
                    Toast.makeText(appContext,
                            "Não foi possível encerrar a sessão neste aparelho. Tente de novo.",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                Intent intent = new Intent(appContext, AuthActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                appContext.startActivity(intent);
                if (!activity.isFinishing()) {
                    activity.finish();
                }
            }
        }, new Callback<Boolean>() {
            @Override
            public void onResult(Boolean confirmed) {
                if (confirmed != null && !confirmed) {
                    Toast.makeText(appContext,
                            "Você saiu neste aparelho, mas o servidor não confirmou o logout.",
                            Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private void launchGameDataUpdate() {
        Intent intent = new Intent();
        intent.setClassName(BuildConfig.XYRON_GAME_PACKAGE, "com.xyron.game.launcher.EntryActivity");
        intent.putExtra(EntryActivity.EXTRA_FORCE_UPDATE_DATA, true);
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(getContext(), "Instale o APK News RP para baixar a data.", Toast.LENGTH_LONG).show();
        }
    }

    private String readIniValue(String section, String key, String fallback) {
        if (mWini == null) {
            return fallback;
        }

        String value = mWini.get(section, key);
        return value == null ? fallback : value.trim();
    }

    private boolean saveIniValue(String section, String key, Object value) {
        if (mWini == null) {
            return false;
        }

        try {
            mWini.put(section, key, value);
            mWini.store();
            return true;
        } catch (IOException e) {
            e.printStackTrace();
            return false;
        }
    }

    private boolean parseBooleanSetting(String value, boolean fallback) {
        if (value == null || value.trim().isEmpty()) {
            return fallback;
        }

        String normalized = value.trim().toLowerCase();
        if ("1".equals(normalized) || "true".equals(normalized) || "yes".equals(normalized)) {
            return true;
        }
        if ("0".equals(normalized) || "false".equals(normalized) || "no".equals(normalized)) {
            return false;
        }
        return fallback;
    }

    private boolean isLauncherRole() {
        return "launcher".equals(BuildConfig.XYRON_APK_ROLE);
    }

    private boolean isToolsRole() {
        return "tools".equals(BuildConfig.XYRON_APK_ROLE);
    }

    private void showAddServerDialog() {
        if (getContext() == null) {
            return;
        }

        View dialogView = LayoutInflater.from(requireContext()).inflate(
                R.layout.dialog_add_server,
                null,
                false
        );
        EditText input = dialogView.findViewById(R.id.dialog_server_input);
        TextView cancelButton = dialogView.findViewById(R.id.dialog_server_cancel);
        TextView saveButton = dialogView.findViewById(R.id.dialog_server_save);
        TextView limitText = dialogView.findViewById(R.id.dialog_server_limit);

        if (limitText != null) {
            limitText.setText("Voce pode salvar ate "
                    + ServerConfigManager.getMaxSavedServers()
                    + " servidores.");
        }

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setView(dialogView)
                .create();
        dialog.setCancelable(true);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        if (cancelButton != null) {
            cancelButton.setOnTouchListener(new ButtonAnimator(getContext(), cancelButton));
            cancelButton.setOnClickListener(v -> dialog.dismiss());
        }

        if (saveButton != null) {
            saveButton.setOnTouchListener(new ButtonAnimator(getContext(), saveButton));
            saveButton.setOnClickListener(v -> {
                String rawAddress = input != null && input.getText() != null
                        ? input.getText().toString().trim()
                        : "";

                if (!ServerConfigManager.isValidRawAddress(rawAddress)) {
                    Toast.makeText(
                            getContext(),
                            "Use o formato IP:PORTA, por exemplo 127.0.0.1:7777.",
                            Toast.LENGTH_LONG
                    ).show();
                    return;
                }

                ServerConfigManager.ServerOption option =
                        ServerConfigManager.addOrUpdateServer(requireContext(), rawAddress);
                if (!option.isValid()) {
                    Toast.makeText(
                            getContext(),
                            "Voce pode salvar no maximo "
                                    + ServerConfigManager.getMaxSavedServers()
                                    + " servidores.",
                            Toast.LENGTH_SHORT
                    ).show();
                    return;
                }

                Toast.makeText(
                        getContext(),
                        "Servidor adicionado. Ele ja aparece na aba Servidores.",
                        Toast.LENGTH_SHORT
                ).show();
                dialog.dismiss();
            });
        }

        dialog.show();
        if (input != null) {
            input.requestFocus();
        }
    }

    private void showNicknameDialog() {
        if (getContext() == null) {
            return;
        }

        View dialogView = LayoutInflater.from(requireContext()).inflate(
                R.layout.dialog_edit_name,
                null,
                false
        );
        EditText input = dialogView.findViewById(R.id.dialog_name_input);
        TextView cancelButton = dialogView.findViewById(R.id.dialog_name_cancel);
        TextView saveButton = dialogView.findViewById(R.id.dialog_name_save);

        if (input != null) {
            String currentNickname = readIniValue("client", "name", "");
            input.setText(currentNickname);
            input.setSelection(input.getText() != null ? input.getText().length() : 0);
        }

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setView(dialogView)
                .create();
        dialog.setCancelable(true);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        if (cancelButton != null) {
            cancelButton.setOnTouchListener(new ButtonAnimator(getContext(), cancelButton));
            cancelButton.setOnClickListener(v -> dialog.dismiss());
        }

        if (saveButton != null) {
            saveButton.setOnTouchListener(new ButtonAnimator(getContext(), saveButton));
            saveButton.setOnClickListener(v -> {
                String nickname = input != null && input.getText() != null
                        ? input.getText().toString().trim()
                        : "";
                if (nickname.isEmpty()) {
                    Toast.makeText(getContext(), "Digite um nome para salvar no jogo.", Toast.LENGTH_SHORT).show();
                    return;
                }
                saveNickname(nickname);
                dialog.dismiss();
            });
        }

        dialog.show();
        if (input != null) {
            input.requestFocus();
        }
    }
}
