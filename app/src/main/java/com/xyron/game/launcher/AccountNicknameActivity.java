package com.xyron.game.launcher;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import com.xyron.game.R;
import com.xyron.game.launcher.auth.AuthServices;
import com.xyron.game.launcher.auth.Callback;
import com.xyron.game.launcher.auth.NicknameService;

public class AccountNicknameActivity extends SampActivity {

    private EditText nicknameInput;
    private TextView statusText;
    private TextView confirmButton;
    private boolean submitting = false;
    private boolean canSubmit = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_account_nickname);

        nicknameInput = findViewById(R.id.account_nickname_input);
        nicknameInput.setVisibility(View.GONE);
        statusText = findViewById(R.id.account_nickname_status);
        confirmButton = findViewById(R.id.account_nickname_button);

        confirmButton.setOnClickListener(v -> {
            if (canSubmit) {
                submitNickname();
            } else {
                checkNickname();
            }
        });

        checkNickname();
    }

    private void checkNickname() {
        if (submitting) return;

        submitting = true;
        canSubmit = false;
        setLoading(true, "VERIFICANDO CONTA...");
        showStatus("Consultando seu nickname no servidor ESCUNA...", false);

        AuthServices.nicknameService(getApplicationContext()).checkAccountNickname(
                result -> {
                    if (isFinishing() || isDestroyed()) return;

                    submitting = false;
                    setLoading(false, "TENTAR NOVAMENTE");

                    switch (result.status) {
                        case EXISTING:
                            openEntry();
                            break;

                        case NEEDS_NICKNAME:
                            canSubmit = true;
                            nicknameInput.setVisibility(View.VISIBLE);
                            setLoading(false, "CONFIRMAR NICKNAME");
                            showStatus("Sua conta ainda nÃ£o possui nickname. Escolha um para continuar.", false);
                            break;

                        case SESSION_EXPIRED:
                            openAuthentication();
                            break;

                        case NO_CONNECTION:
                            showStatus("NÃ£o foi possÃ­vel conectar ao servidor. Verifique sua internet e tente novamente.", true);
                            break;

                        case NOT_CONFIGURED:
                            showStatus("O servidor ESCUNA ainda nÃ£o estÃ¡ configurado. Tente novamente mais tarde.", true);
                            break;

                        case STORAGE_ERROR:
                            showStatus("NÃ£o foi possÃ­vel verificar os dados salvos neste aparelho.", true);
                            break;

                        case BUSY:
                            showStatus("JÃ¡ existe uma consulta em andamento. Tente novamente.", true);
                            break;

                        case CANCELLED:
                            showStatus("A sessÃ£o mudou durante a consulta. Tente novamente.", true);
                            break;

                        case SERVER_ERROR:
                        default:
                            showStatus("O servidor nÃ£o conseguiu confirmar seu nickname. Tente novamente.", true);
                            break;
                    }
                }
        );
    }

    private void submitNickname() {
        if (submitting || !canSubmit) return;

        String nickname = nicknameInput.getText() == null
                ? ""
                : nicknameInput.getText().toString().trim();

        submitting = true;
        canSubmit = false;
        setLoading(true, "REGISTRANDO...");
        showStatus("Registrando seu nickname...", false);

        AuthServices.nicknameService(getApplicationContext()).setNickname(
                nickname,
                new Callback<NicknameService.Result>() {
                    @Override
                    public void onResult(NicknameService.Result result) {
                        if (isFinishing() || isDestroyed()) return;

                        submitting = false;

                        switch (result.status) {
                            case SUCCESS:
                                Toast.makeText(
                                        AccountNicknameActivity.this,
                                        "Nickname registrado com sucesso!",
                                        Toast.LENGTH_LONG
                                ).show();
                                openEntry();
                                break;

                            case ALREADY_SET:
                                showStatus("Sua conta jÃ¡ possui um nickname. Vamos confirmar seus dados.", false);
                                checkNickname();
                                break;

                            case SESSION_EXPIRED:
                                openAuthentication();
                                break;

                            case INVALID:
                                canSubmit = true;
                                setLoading(false, "CONFIRMAR NICKNAME");
                                showStatus("Use de 3 a 20 caracteres: letras sem acento, nÃºmeros ou underline (_).", true);
                                break;

                            case TAKEN:
                                canSubmit = true;
                                setLoading(false, "CONFIRMAR NICKNAME");
                                showStatus("Esse nickname jÃ¡ estÃ¡ em uso. Escolha outro.", true);
                                break;

                            case STORAGE_ERROR:
                                setLoading(false, "TENTAR NOVAMENTE");
                                showStatus("O servidor registrou o nickname, mas nÃ£o foi possÃ­vel sincronizar este aparelho. Tente novamente.", true);
                                break;

                            case NO_CONNECTION:
                            case TOO_MANY_REQUESTS:
                            case UNAUTHORIZED:
                            case ACCOUNT_UNAVAILABLE:
                            case SERVER_ERROR:
                            case NOT_CONFIGURED:
                            case CANCELLED:
                            case BUSY:
                            default:
                                canSubmit = true;
                                setLoading(false, "CONFIRMAR NICKNAME");
                                showStatus(
                                        result.message == null
                                                ? "NÃ£o foi possÃ­vel registrar. Tente novamente."
                                                : result.message,
                                        true
                                );
                                break;
                        }
                    }
                }
        );
    }

    private void setLoading(boolean loading, String buttonText) {
        confirmButton.setEnabled(!loading);
        confirmButton.setAlpha(loading ? 0.55f : 1f);
        confirmButton.setText(buttonText);
        nicknameInput.setEnabled(!loading);
    }

    private void showStatus(String message, boolean error) {
        statusText.setText(message);
        statusText.setVisibility(View.VISIBLE);
        statusText.setTextColor(getResources().getColor(
                error ? android.R.color.holo_red_light : R.color.auth_text_secondary
        ));
    }

    private void openEntry() {
        Intent intent = new Intent(this, EntryActivity.class);
        if (getIntent() != null && getIntent().getExtras() != null) {
            intent.putExtras(getIntent().getExtras());
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void openAuthentication() {
        Intent intent = new Intent(this, AuthActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}