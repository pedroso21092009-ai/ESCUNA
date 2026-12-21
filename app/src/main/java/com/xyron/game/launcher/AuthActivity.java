package com.xyron.game.launcher;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.method.HideReturnsTransformationMethod;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.android.volley.DefaultRetryPolicy;
import com.android.volley.ParseError;
import com.android.volley.Request;
import com.android.volley.RequestQueue;
import com.android.volley.VolleyError;
import com.android.volley.toolbox.JsonObjectRequest;
import com.android.volley.toolbox.Volley;
import com.xyron.game.BuildConfig;
import com.xyron.game.R;
import com.xyron.game.launcher.auth.AuthServices;
import com.xyron.game.launcher.auth.AuthSession;
import com.xyron.game.launcher.auth.Callback;
import com.xyron.game.launcher.auth.EmailAuth;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;

/**
 * Login com Discord, e cadastro/login por e-mail e senha (regras em auth/EmailAuth).
 * Etapa 1: inicia o fluxo (PKCE) e abre o navegador.
 * Etapa 2: recebe escuna://auth/callback, valida o state e troca o code por tokens.
 * Etapa 3: depois da troca, a sessão é salva criptografada (Android Keystore) pelo SessionManager.
 * Renovação e logout ficam no pacote .auth; o logout é acionado em Configurações > Manutenção.
 * Os tokens nunca são exibidos nem registrados em log.
 */
public class AuthActivity extends AppCompatActivity {

    private static final String REDIRECT_URI = "escuna://auth/callback";
    private static final String CALLBACK_SCHEME = "escuna";
    private static final String CALLBACK_HOST = "auth";
    private static final String CALLBACK_PATH = "/callback";

    private static final String START_PATH = "/auth/oauth/discord/start";
    private static final String EXCHANGE_PATH = "/auth/oauth/exchange";
    private static final String REQUEST_TAG = "auth_request";
    private static final int TIMEOUT_MS = 15000;

    private static final String BUTTON_TEXT = "CONTINUAR COM DISCORD";
    private static final String BUTTON_TEXT_OPENING = "ABRINDO DISCORD...";
    private static final String BUTTON_TEXT_FINISHING = "CONCLUINDO LOGIN...";

    private static final String STATE_KEY_VERIFIER = "auth_code_verifier";
    private static final String STATE_KEY_CLIENT_STATE = "auth_client_state";

    private RequestQueue requestQueue;
    private TextView discordButton;
    private boolean requestInProgress = false;

    private static final String LINK_START_PATH = "/auth/oauth/discord/link/start";
    private static final String LINK_COMPLETE_PATH = "/auth/oauth/link/complete";
    private static final String STATE_KEY_WANTS_LINK = "auth_wants_link";
    private static final String STATE_KEY_LINKING = "auth_linking";

    // O Discord informou um e-mail que já tem conta: vincular depois que a senha for confirmada.
    private boolean wantsLink = false;
    // Fluxo de vínculo em andamento (o jogador já está logado).
    private boolean linking = false;

    private static final String STATE_KEY_REGISTER_MODE = "auth_register_mode";

    private EmailAuth emailAuth;
    private TextView titleText;
    private EditText emailField;
    private EditText nicknameField;
    private EditText passwordField;
    private TextView passwordToggle;
    private TextView primaryButton;
    private TextView secondaryButton;
    private boolean registerMode = false;
    private boolean passwordVisible = false;
    private boolean emailInProgress = false;

    // Guardados só em memória (e no estado temporário da Activity, ver onSaveInstanceState).
    // São de uso único: apagados assim que o retorno do Discord é processado.
    private String codeVerifier;
    private String clientState;

    // Resultado da troca. Só em memória e só até ser salvo; depois é descartado.
    private OAuthExchangeResult authResult;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_auth);

        if (savedInstanceState != null) {
            codeVerifier = savedInstanceState.getString(STATE_KEY_VERIFIER);
            clientState = savedInstanceState.getString(STATE_KEY_CLIENT_STATE);
            wantsLink = savedInstanceState.getBoolean(STATE_KEY_WANTS_LINK, false);
            linking = savedInstanceState.getBoolean(STATE_KEY_LINKING, false);
        }

        requestQueue = Volley.newRequestQueue(getApplicationContext());
        discordButton = findViewById(R.id.auth_discord_button);
        discordButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startDiscordLogin();
            }
        });

        setupEmailForm();
        setRegisterMode(savedInstanceState != null
                && savedInstanceState.getBoolean(STATE_KEY_REGISTER_MODE, false));
        applyCompactLayoutIfShort();
        setupKeyboardScroll();

        // Caso a Activity tenha sido criada já pelo retorno do Discord.
        handleCallbackIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleCallbackIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Cobre o login que terminou enquanto a tela era recriada. Se o jogador voltar do navegador
        // sem concluir o vínculo, ele segue para o launcher com a conta que já está logada.
        if (!requestInProgress && AuthServices.sessionManager(getApplicationContext()).hasUsableSession()) {
            openLauncher();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_KEY_REGISTER_MODE, registerMode);
        outState.putBoolean(STATE_KEY_WANTS_LINK, wantsLink);
        outState.putBoolean(STATE_KEY_LINKING, linking);
        // Permite continuar o login se o Android encerrar o app enquanto o navegador está aberto.
        if (codeVerifier != null && clientState != null) {
            outState.putString(STATE_KEY_VERIFIER, codeVerifier);
            outState.putString(STATE_KEY_CLIENT_STATE, clientState);
        }
    }

    @Override
    protected void onDestroy() {
        if (requestQueue != null) {
            requestQueue.cancelAll(REQUEST_TAG);
        }
        authResult = null;
        super.onDestroy();
    }

    // ---------------------------------------------------------------- Etapa 1: início do login

    private void startDiscordLogin() {
        if (requestInProgress || emailInProgress) {
            return;
        }
        wantsLink = false;
        linking = false;
        startDiscordFlow(START_PATH, null);
    }

    /** accessToken nulo = login; preenchido = vínculo à conta logada. */
    private void startDiscordFlow(String path, final String accessToken) {
        String baseUrl = resolveBaseUrl();
        if (baseUrl == null) {
            return;
        }

        final String newVerifier = PkceUtil.generateCodeVerifier();
        final String newState = PkceUtil.generateClientState();
        String codeChallenge = PkceUtil.createCodeChallenge(newVerifier);

        JSONObject body = new JSONObject();
        try {
            body.put("redirectUri", REDIRECT_URI);
            body.put("codeChallenge", codeChallenge);
            body.put("clientState", newState);
        } catch (JSONException e) {
            showMessage("Não foi possível preparar o login. Tente novamente.");
            return;
        }

        setLoading(true, BUTTON_TEXT_OPENING);

        JsonObjectRequest request = new JsonObjectRequest(
                Request.Method.POST,
                baseUrl + path,
                body,
                response -> {
                    setLoading(false, BUTTON_TEXT);
                    if (isFinishing()) {
                        return;
                    }
                    String authorizationUrl = response.optString("authorizationUrl", "").trim();
                    if (!authorizationUrl.startsWith("https://")) {
                        showMessage("O servidor respondeu sem um link de login válido.");
                        leaveIfLinking();
                        return;
                    }
                    codeVerifier = newVerifier;
                    clientState = newState;
                    openInBrowser(authorizationUrl);
                },
                error -> {
                    setLoading(false, BUTTON_TEXT);
                    if (isFinishing()) {
                        return;
                    }
                    if (error.networkResponse != null) {
                        showMessage("O servidor recusou o início do login (código "
                                + error.networkResponse.statusCode + ").");
                    } else {
                        showMessage("Não foi possível conectar ao servidor ESCUNA. Verifique sua internet.");
                    }
                    leaveIfLinking();
                }) {
            @Override
            public Map<String, String> getHeaders() {
                return authHeaders(accessToken);
            }
        };
        // Sem repetição automática: evita enviar o mesmo POST duas vezes.
        request.setRetryPolicy(new DefaultRetryPolicy(TIMEOUT_MS, 0, 1f));
        request.setTag(REQUEST_TAG);
        requestQueue.add(request);
    }

    private void openInBrowser(String authorizationUrl) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(authorizationUrl)));
        } catch (ActivityNotFoundException e) {
            showMessage("Nenhum navegador encontrado para abrir o login do Discord.");
            leaveIfLinking();
        }
    }

    // ------------------------------------------- Vínculo do Discord a uma conta de e-mail

    private void startDiscordLink() {
        wantsLink = false;
        linking = true;
        setLoading(true, BUTTON_TEXT_OPENING);
        AuthServices.sessionManager(getApplicationContext()).getValidAccessToken(token -> {
            setLoading(false, BUTTON_TEXT);
            if (isFinishing() || isDestroyed()) {
                return;
            }
            if (!token.isOk()) {
                leaveIfLinking();
                return;
            }
            startDiscordFlow(LINK_START_PATH, token.accessToken);
        });
    }

    private void completeDiscordLink(final String code, final String verifier) {
        setLoading(true, BUTTON_TEXT_FINISHING);
        AuthServices.sessionManager(getApplicationContext()).getValidAccessToken(token -> {
            final String baseUrl = resolveBaseUrl();
            if (!token.isOk() || baseUrl == null) {
                setLoading(false, BUTTON_TEXT);
                showMessage("Não foi possível vincular o Discord agora.");
                leaveIfLinking();
                return;
            }
            JSONObject body = new JSONObject();
            try {
                body.put("code", code);
                body.put("codeVerifier", verifier);
            } catch (JSONException e) {
                setLoading(false, BUTTON_TEXT);
                leaveIfLinking();
                return;
            }
            JsonObjectRequest request = new JsonObjectRequest(
                    Request.Method.POST, baseUrl + LINK_COMPLETE_PATH, body,
                    response -> {
                        setLoading(false, BUTTON_TEXT);
                        showMessage("Discord vinculado à sua conta ESCUNA.");
                        leaveIfLinking();
                    },
                    error -> {
                        setLoading(false, BUTTON_TEXT);
                        showMessage(error.networkResponse != null && error.networkResponse.statusCode == 409
                                ? "Este Discord já está vinculado a outra conta."
                                : "Não foi possível vincular o Discord agora.");
                        leaveIfLinking();
                    }) {
                @Override
                public Map<String, String> getHeaders() {
                    return authHeaders(token.accessToken);
                }
            };
            request.setRetryPolicy(new DefaultRetryPolicy(TIMEOUT_MS, 0, 1f));
            request.setTag(REQUEST_TAG);
            requestQueue.add(request);
        });
    }

    private Map<String, String> authHeaders(String accessToken) {
        Map<String, String> headers = new HashMap<>();
        if (accessToken != null) {
            headers.put("Authorization", "Bearer " + accessToken);
        }
        return headers;
    }

    /** No vínculo o jogador já está logado: qualquer resultado leva ao launcher. */
    private void leaveIfLinking() {
        if (linking) {
            linking = false;
            openLauncher();
        }
    }

    // ------------------------------------------------- Etapa 2: retorno e troca do código

    private void handleCallbackIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        Uri data = intent.getData();
        if (!isAuthCallback(data)) {
            return;
        }
        // Consome o intent: se a Activity for recriada, o mesmo retorno não é processado de novo.
        setIntent(new Intent());

        if (requestInProgress) {
            return;
        }

        final String expectedState = clientState;
        final String verifier = codeVerifier;
        String receivedState = data.getQueryParameter("state");

        // Só um retorno com o state deste login consome o fluxo. Um link escuna:// forjado
        // ou antigo é recusado sem apagar o login que ainda está em andamento.
        if (verifier == null || verifier.isEmpty() || !statesMatch(expectedState, receivedState)) {
            showMessage("Não foi possível confirmar este login. "
                    + "Toque em CONTINUAR COM DISCORD para tentar de novo.");
            return;
        }

        // Uso único.
        clientState = null;
        codeVerifier = null;

        String error = data.getQueryParameter("error");
        if (error != null && !error.isEmpty()) {
            wantsLink = !linking && "account_exists_other_method".equals(error);
            showMessage(describeCallbackError(error));
            leaveIfLinking();
            return;
        }

        String code = data.getQueryParameter("code");
        if (code == null || code.isEmpty()) {
            showMessage("O retorno do login veio incompleto. Tente entrar novamente.");
            leaveIfLinking();
            return;
        }

        if (linking) {
            completeDiscordLink(code, verifier);
        } else {
            exchangeCodeForTokens(code, verifier);
        }
    }

    private String describeCallbackError(String error) {
        switch (error) {
            case "access_denied":
                return "Você cancelou a autorização no Discord.";
            case "account_exists_other_method":
                return "Este e-mail já tem uma conta ESCUNA. Entre com e-mail e senha para vincular o Discord.";
            case "account_unavailable":
                return "Conta indisponível.";
            case "temporarily_unavailable":
            case "provider_unavailable":
                return "O login com Discord está indisponível agora. Tente mais tarde.";
            default:
                return "Não foi possível concluir o login com o Discord.";
        }
    }

    private boolean isAuthCallback(Uri data) {
        return data != null
                && CALLBACK_SCHEME.equals(data.getScheme())
                && CALLBACK_HOST.equals(data.getHost())
                && CALLBACK_PATH.equals(data.getPath());
    }

    // Comparação em tempo constante, para não revelar o state por diferença de tempo.
    private boolean statesMatch(String expected, String received) {
        if (expected == null || received == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                received.getBytes(StandardCharsets.UTF_8));
    }

    private void exchangeCodeForTokens(String code, String verifier) {
        String baseUrl = resolveBaseUrl();
        if (baseUrl == null) {
            return;
        }

        JSONObject body = new JSONObject();
        try {
            body.put("code", code);
            body.put("codeVerifier", verifier);
        } catch (JSONException e) {
            showMessage("Não foi possível concluir o login. Tente novamente.");
            return;
        }

        setLoading(true, BUTTON_TEXT_FINISHING);

        JsonObjectRequest request = new JsonObjectRequest(
                Request.Method.POST,
                baseUrl + EXCHANGE_PATH,
                body,
                response -> {
                    setLoading(false, BUTTON_TEXT);
                    if (isFinishing()) {
                        return;
                    }
                    try {
                        authResult = OAuthExchangeResult.fromJson(response);
                    } catch (JSONException e) {
                        authResult = null;
                        showMessage("O servidor respondeu em um formato inesperado.");
                        return;
                    }
                    boolean saved = saveSession(authResult);
                    boolean isNewAccount = authResult.isNewAccount;
                    authResult = null; // não manter tokens em memória além do necessário
                    if (!saved) {
                        showMessage("O login funcionou, mas não foi possível guardar a sessão "
                                + "com segurança neste aparelho. Tente entrar novamente.");
                        return;
                    }
                    showMessage(isNewAccount
                            ? "Login concluído! Sua conta ESCUNA foi criada."
                            : "Login concluído! Bem-vindo de volta.");
                    openLauncher();
                },
                error -> {
                    setLoading(false, BUTTON_TEXT);
                    if (isFinishing()) {
                        return;
                    }
                    showMessage(describeExchangeError(error));
                });
        // O code é de uso único: nunca repetir a requisição automaticamente.
        request.setRetryPolicy(new DefaultRetryPolicy(TIMEOUT_MS, 0, 1f));
        request.setTag(REQUEST_TAG);
        requestQueue.add(request);
    }

    // Etapa 3: grava os tokens criptografados. Nunca registra nem exibe os tokens.
    private boolean saveSession(OAuthExchangeResult result) {
        try {
            AuthSession session = AuthSession.fromTokens(
                    result.tokenType, result.accessToken, result.accessTokenExpiresAt,
                    result.expiresIn, result.refreshToken, result.refreshTokenExpiresAt,
                    System.currentTimeMillis());
            if (result.nicknameKnown) {
                session = session.withNickname(result.nickname);
            }
            return AuthServices.sessionManager(getApplicationContext()).saveSession(session);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private String describeExchangeError(VolleyError error) {
        if (error instanceof ParseError) {
            return "O servidor respondeu em um formato inesperado.";
        }
        if (error.networkResponse == null) {
            return "Não foi possível conectar ao servidor ESCUNA. Verifique sua internet.";
        }
        int status = error.networkResponse.statusCode;
        if (status == 403) {
            return "Conta indisponível.";
        }
        if (status == 400 || status == 401 || status == 422) {
            return "O código de login é inválido ou expirou. "
                    + "Toque em CONTINUAR COM DISCORD para tentar de novo.";
        }
        if (status == 429) {
            return "Muitas tentativas seguidas. Aguarde um pouco e tente novamente.";
        }
        if (status >= 500) {
            return "O servidor ESCUNA está com problemas. Tente novamente em instantes.";
        }
        return "O servidor recusou a conclusão do login (código " + status + ").";
    }

    // -------------------------------------------------------------------------- Utilitários

    /** Retorna a base URL (HTTPS, sem "/" no final) ou null, depois de avisar o usuário. */
    private String resolveBaseUrl() {
        String baseUrl = BuildConfig.ESCUNA_API_BASE_URL == null
                ? "" : BuildConfig.ESCUNA_API_BASE_URL.trim();
        if (baseUrl.isEmpty()) {
            showMessage("Login indisponível: o servidor ESCUNA ainda não foi configurado.");
            return null;
        }
        if (!(baseUrl.startsWith("https://") || baseUrl.startsWith("http://192.168.18.18:3000"))) {
            showMessage("Login indisponível: o endereço do servidor precisa ser HTTPS.");
            return null;
        }
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        return baseUrl;
    }

    private void setLoading(boolean loading, String buttonText) {
        requestInProgress = loading;
        discordButton.setEnabled(!loading);
        discordButton.setAlpha(loading ? 0.6f : 1f);
        discordButton.setText(buttonText);
        updateEmailControls();
    }

    // ------------------------------------------------------------------ E-mail e senha

    private void setupEmailForm() {
        emailAuth = AuthServices.emailAuth(getApplicationContext());
        titleText = findViewById(R.id.auth_title);
        nicknameField = findViewById(R.id.auth_nickname);
        emailField = findViewById(R.id.auth_email);
        passwordField = findViewById(R.id.auth_password);
        passwordToggle = findViewById(R.id.auth_password_toggle);
        primaryButton = findViewById(R.id.auth_primary_button);
        secondaryButton = findViewById(R.id.auth_secondary_button);

        primaryButton.setOnClickListener(v -> submitEmailForm());
        secondaryButton.setOnClickListener(v -> setRegisterMode(!registerMode));
        passwordToggle.setOnClickListener(v -> togglePassword());
        passwordField.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitEmailForm();
            }
            return false; // deixa o Android fechar o teclado
        });
    }

    private void setRegisterMode(boolean register) {
        registerMode = register;
        titleText.setText(register ? "Criar conta" : "Login");
        primaryButton.setText(register ? "CRIAR CONTA" : "ENTRAR");
        secondaryButton.setText(register ? "JÁ TENHO CONTA" : "CRIAR CONTA");
        passwordField.setHint(register ? "Senha (mínimo 8 caracteres)" : "Senha");
        nicknameField.setVisibility(register ? View.VISIBLE : View.GONE);
    }

    private void togglePassword() {
        passwordVisible = !passwordVisible;
        int cursor = passwordField.getSelectionEnd();
        passwordField.setTransformationMethod(passwordVisible
                ? HideReturnsTransformationMethod.getInstance()
                : PasswordTransformationMethod.getInstance());
        passwordField.setSelection(Math.max(cursor, 0));
        passwordToggle.setText(passwordVisible ? "Ocultar" : "Mostrar");
    }

    private void submitEmailForm() {
        if (requestInProgress || emailInProgress) {
            return;
        }

        final boolean registering = registerMode;
        final String email = emailField.getText().toString().trim();
        final String password = passwordField.getText().toString();
        final String nickname = nicknameField.getText().toString().trim();

        emailInProgress = true;
        updateEmailControls();
        primaryButton.setText(registering ? "CRIANDO..." : "ENTRANDO...");

        if (registering) {
            emailAuth.register(email, password, nickname, result -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }

                if (!result.success) {
                    emailInProgress = false;
                    updateEmailControls();
                    showMessage(result.message);
                    return;
                }

                primaryButton.setText("ENTRANDO...");
                showMessage("Conta criada! Entrando...");

                emailAuth.login(email, password, loginResult -> {
                    emailInProgress = false;

                    if (isFinishing() || isDestroyed()) {
                        return;
                    }

                    updateEmailControls();

                    if (loginResult.success) {
                        passwordField.setText("");

                        if (wantsLink) {
                            startDiscordLink();
                        } else {
                            openLauncher();
                        }
                    } else {
                        setRegisterMode(false);
                        showMessage("Conta criada. Entre com seu e-mail e senha. " + loginResult.message);
                    }
                });
            });

            return;
        }

        emailAuth.login(email, password, result -> {
            emailInProgress = false;

            if (isFinishing() || isDestroyed()) {
                return;
            }

            updateEmailControls();

            if (result.success) {
                passwordField.setText("");

                if (wantsLink) {
                    startDiscordLink();
                } else {
                    openLauncher();
                }
            } else {
                showMessage(result.message);
            }
        });
    }

    /** Enquanto um pedido está em andamento, só ele pode continuar. */
    private void updateEmailControls() {
        boolean enabled = !requestInProgress && !emailInProgress;
        for (View view : new View[]{nicknameField, emailField, passwordField, primaryButton, secondaryButton}) {
            view.setEnabled(enabled);
            view.setAlpha(enabled ? 1f : 0.6f);
        }
        discordButton.setEnabled(enabled);
        if (!requestInProgress) {
            discordButton.setAlpha(emailInProgress ? 0.6f : 1f);
        }
    }

    private void openLauncher() {
        if (isFinishing()) {
            return;
        }
        Intent intent = new Intent(this, EntryActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    // ------------------------------------------------------------------ Teclado

    /** Quando o teclado reduz a tela ou o foco muda, rola até o campo e os botões. */
    private void setupKeyboardScroll() {
        final ScrollView scroll = findViewById(R.id.auth_scroll);
        scroll.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (b - t != oldB - oldT) {
                view.post(() -> scrollToForm(scroll));
            }
        });
        View.OnFocusChangeListener onFocus = (view, hasFocus) -> {
            if (hasFocus) {
                scroll.post(() -> scrollToForm(scroll));
            }
        };
        nicknameField.setOnFocusChangeListener(onFocus);
        emailField.setOnFocusChangeListener(onFocus);
        passwordField.setOnFocusChangeListener(onFocus);
    }

    private void scrollToForm(ScrollView scroll) {
        View focused = nicknameField.hasFocus() ? nicknameField
                : emailField.hasFocus() ? emailField
                : passwordField.hasFocus() ? passwordField
                : null;

        if (focused == null) {
            return;
        }

        View content = findViewById(R.id.auth_panel_content);
        int target = FormScroll.target(
                topIn(content, focused) - dp(4),
                topIn(content, primaryButton) + primaryButton.getHeight() + dp(4),
                scroll.getHeight());
        scroll.smoothScrollTo(0, target);
    }
    private static int topIn(View ancestor, View view) {
        int top = 0;
        while (view != ancestor) {
            top += view.getTop();
            view = (View) view.getParent();
        }
        return top;
    }

    /** Celulares baixos (deitados): só reduz espaços e alturas para caber melhor na tela. */
    private void applyCompactLayoutIfShort() {
        if (getResources().getConfiguration().screenHeightDp >= 500) {
            return;
        }
        View panel = findViewById(R.id.auth_panel_content);
        panel.setPadding(panel.getPaddingLeft(), dp(16), panel.getPaddingRight(), dp(16));
        setSize(R.id.auth_logo, 42, 54);
        setVerticalMargins(R.id.auth_top_divider, 10);
        setVerticalMargins(R.id.auth_bottom_divider, 10);
        setHeight(primaryButton, 46);
        setHeight(secondaryButton, 46);
        setHeight(discordButton, 46);
        setHeight((View) passwordField.getParent(), 42);
        setHeight(nicknameField, 42);
        setHeight(emailField, 42);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void setHeight(View view, int heightDp) {
        ViewGroup.LayoutParams params = view.getLayoutParams();
        params.height = dp(heightDp);
        view.setLayoutParams(params);
    }

    private void setSize(int id, int widthDp, int heightDp) {
        View view = findViewById(id);
        view.getLayoutParams().width = dp(widthDp);
        setHeight(view, heightDp);
    }

    private void setVerticalMargins(int id, int marginDp) {
        View view = findViewById(id);
        ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
        params.topMargin = dp(marginDp);
        params.bottomMargin = dp(marginDp);
        view.setLayoutParams(params);
    }

    private void showMessage(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
