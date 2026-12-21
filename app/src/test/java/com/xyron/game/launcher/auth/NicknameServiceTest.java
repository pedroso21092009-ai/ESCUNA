package com.xyron.game.launcher.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

public class NicknameServiceTest {

    private static final long NOW = 1_000_000L;

    /** Backend falso. A criptografia e o disco tambÃƒÂ©m sÃƒÂ£o falsos. */
    private static final class FakeApi implements AuthApi, NicknameApi {
        final ArrayDeque<NicknameApi.Response> answers = new ArrayDeque<>();
        final ArrayDeque<NicknameApi.Response> lookupAnswers = new ArrayDeque<>();
        final List<String> tokens = new ArrayList<>();
        Callback<NicknameApi.Response> held;
        boolean hold;
        RefreshResponse refresh = RefreshResponse.success(
                new TokenPayload("Bearer", "novo", "", 900, "r2", ""));

        @Override
        public void getNickname(String token, Callback<NicknameApi.Response> c) {
            tokens.add(token);
            c.onResult(lookupAnswers.remove());
        }
        @Override
        public void setNickname(String token, String nickname, Callback<NicknameApi.Response> c) {
            tokens.add(token);
            if (hold) {
                held = c;
            } else {
                c.onResult(answers.remove());
            }
        }

        @Override
        public void refresh(String token, Callback<RefreshResponse> c) {
            c.onResult(refresh);
        }

        @Override
        public void logout(String token, Callback<Boolean> c) {
            c.onResult(true);
        }

        @Override
        public void register(String e, String p, String n, Callback<EmailResponse> c) {
        }

        @Override
        public void login(String e, String p, Callback<EmailResponse> c) {
        }
    }

    private static final class Memory implements SessionStorage, SessionCrypto {
        byte[] data;
        boolean failWrite;

        @Override public byte[] read() { return data; }
        @Override public boolean write(byte[] d) {
            if (failWrite) {
                return false;
            }
            data = d;
            return true;
        }
        @Override public boolean clear() { data = null; return true; }
        @Override public byte[] encrypt(byte[] plain) { return plain.clone(); }
        @Override public byte[] decrypt(byte[] blob) { return blob.clone(); }
        @Override public void reset() { }
    }

    private final FakeApi api = new FakeApi();
    private final Memory memory = new Memory();
    private SessionManager sessions;
    private NicknameService service;
    private NicknameService.Result result;
    private final Callback<NicknameService.Result> capture = r -> result = r;

    @Before
    public void setUp() {
        sessions = new SessionManager(new SecureSessionStore(memory, memory), api, () -> NOW);
        service = new NicknameService(sessions, api);
        signIn("acesso");
    }

    private void signIn(String access) {
        sessions.saveSession(new AuthSession("Bearer", access, "r", NOW + 3_600_000, 0)
                .withNickname(null));
    }
    private void signInWithoutKnownNickname() {
        sessions.saveSession(new AuthSession("Bearer", "acesso", "r", NOW + 3_600_000, 0));
    }

    private void answer(int status, String nickname) {
        api.answers.add(new NicknameApi.Response(status, nickname));
    }

    private void answer(int status, String nickname, String errorCode) {
        api.answers.add(new NicknameApi.Response(status, nickname, false, errorCode));
    }

    private void assertFailure(NicknameService.Status status) {
        assertEquals(status, result.status);
        assertFalse(result.isSuccess());
        assertNull(sessions.currentNickname());
    }

    @Test
    public void consultaConfirmaContaSemNickname() {
        api.lookupAnswers.add(new NicknameApi.Response(200, null, true));
        final NicknameService.AccountNicknameResult[] checked = new NicknameService.AccountNicknameResult[1];

        service.checkAccountNickname(r -> checked[0] = r);

        assertEquals(NicknameService.AccountNicknameStatus.NEEDS_NICKNAME, checked[0].status);
        assertTrue(sessions.isNicknameKnown());
        assertNull(sessions.currentNickname());
        assertEquals("acesso", api.tokens.get(0));
    }

    @Test
    public void consultaConfirmaNicknameExistente() {
        api.lookupAnswers.add(new NicknameApi.Response(200, "Daniel", true));
        final NicknameService.AccountNicknameResult[] checked = new NicknameService.AccountNicknameResult[1];

        service.checkAccountNickname(r -> checked[0] = r);

        assertEquals(NicknameService.AccountNicknameStatus.EXISTING, checked[0].status);
        assertEquals("Daniel", checked[0].nickname);
        assertEquals("Daniel", sessions.currentNickname());
    }

    @Test
    public void consultaCampoAusenteNaoLiberaCadastro() {
                signInWithoutKnownNickname();
api.lookupAnswers.add(new NicknameApi.Response(200, null, false));
        final NicknameService.AccountNicknameResult[] checked = new NicknameService.AccountNicknameResult[1];

        service.checkAccountNickname(r -> checked[0] = r);

        assertEquals(NicknameService.AccountNicknameStatus.SERVER_ERROR, checked[0].status);
        assertFalse(sessions.isNicknameKnown());
    }

    @Test
    public void consultaSemConexaoNaoConfirmaNickname() {
                signInWithoutKnownNickname();
api.lookupAnswers.add(new NicknameApi.Response(
                NicknameApi.Response.NO_CONNECTION, null, false));
        final NicknameService.AccountNicknameResult[] checked = new NicknameService.AccountNicknameResult[1];

        service.checkAccountNickname(r -> checked[0] = r);

        assertEquals(NicknameService.AccountNicknameStatus.NO_CONNECTION, checked[0].status);
        assertFalse(sessions.isNicknameKnown());
    }
    @Test
    public void sucessoUsaOTokenAtualEGravaONickDoBackend() {
        answer(200, "Daniel_1");
        service.setNickname("  daniel_1 ", capture);
        assertTrue(result.isSuccess());
        assertEquals("acesso", api.tokens.get(0));
        assertEquals("Daniel_1", sessions.currentNickname());
    }

    @Test
    public void formatoInvalidoNaoChamaOServidor() {
        for (String bad : new String[] {null, "", "ab", "a23456789012345678901", "joÃƒÂ£o",
                "com espaco", "nick[1]"}) {
            service.setNickname(bad, capture);
            assertFailure(NicknameService.Status.INVALID);
        }
        assertTrue(api.tokens.isEmpty());
    }

    @Test
    public void errosDoBackendNuncaViramSucesso() {
        int[] codes = {400, 403, 409, 422, 429, 500, -1, -2, 200};
        NicknameService.Status[] expected = {
                NicknameService.Status.INVALID, NicknameService.Status.ACCOUNT_UNAVAILABLE,
                NicknameService.Status.SERVER_ERROR, NicknameService.Status.INVALID,
                NicknameService.Status.TOO_MANY_REQUESTS, NicknameService.Status.SERVER_ERROR,
                NicknameService.Status.NO_CONNECTION, NicknameService.Status.NOT_CONFIGURED,
                NicknameService.Status.SERVER_ERROR};
        for (int i = 0; i < codes.length; i++) {
            answer(codes[i], null);
            service.setNickname("Daniel", capture);
            assertFailure(expected[i]);
        }
    }

    @Test
    public void nicknameOcupadoEIdentificadoPeloCodigoDoBackend() {
        answer(409, null, "nickname_taken");

        service.setNickname("Daniel", capture);

        assertEquals(NicknameService.Status.TAKEN, result.status);
        assertNull(sessions.currentNickname());
    }

    @Test
    public void nicknameJaDefinidoConsultaEConfirmaOValorReal() {
        answer(409, null, "nickname_already_set");
        api.lookupAnswers.add(new NicknameApi.Response(200, "Daniel_Real", true));

        service.setNickname("OutroNick", capture);

        assertEquals(NicknameService.Status.ALREADY_SET, result.status);
        assertNull(sessions.currentNickname());

        final NicknameService.AccountNicknameResult[] checked =
                new NicknameService.AccountNicknameResult[1];

        service.checkAccountNickname(r -> checked[0] = r);

        assertEquals(NicknameService.AccountNicknameStatus.EXISTING, checked[0].status);
        assertEquals("Daniel_Real", checked[0].nickname);
        assertEquals("Daniel_Real", sessions.currentNickname());
    }

    @Test
    public void codigo409DesconhecidoNuncaViraNicknameOcupado() {
        answer(409, null, "outro_erro");

        service.setNickname("Daniel", capture);

        assertEquals(NicknameService.Status.SERVER_ERROR, result.status);
        assertNull(sessions.currentNickname());
    }

    @Test
    public void status401RenovaERepeteUmaVez() {
        answer(401, null);
        answer(200, "Daniel");
        service.setNickname("Daniel", capture);
        assertTrue(result.isSuccess());
        assertEquals("novo", api.tokens.get(1));
    }

    @Test
    public void segundo401NaoEntraEmLoop() {
        answer(401, null);
        answer(401, null);
        service.setNickname("Daniel", capture);
        assertFailure(NicknameService.Status.UNAUTHORIZED);
        assertEquals(2, api.tokens.size());
    }

    @Test
    public void refreshRecusadoEncerraASessao() {
        answer(401, null);
        api.refresh = AuthApi.RefreshResponse.fromHttpError(401);
        service.setNickname("Daniel", capture);
        assertFailure(NicknameService.Status.SESSION_EXPIRED);
        assertFalse(sessions.hasSession());
    }

    @Test
    public void nickExistenteNaoETrocado() {
        answer(200, "Daniel");
        service.setNickname("Daniel", capture);
        service.setNickname("Outro", capture);
        assertEquals(NicknameService.Status.ALREADY_SET, result.status);
        assertEquals("Daniel", sessions.currentNickname());
        assertEquals(1, api.tokens.size());
    }

    @Test
    public void toqueDuploEnviaUmaVez() {
        api.hold = true;
        service.setNickname("Daniel", capture);
        service.setNickname("Daniel", capture);
        assertEquals(NicknameService.Status.BUSY, result.status);
        assertEquals(1, api.tokens.size());
    }

    @Test
    public void respostaAtrasadaNaoAfetaOutraContaNemOLogout() {
        api.hold = true;
        service.setNickname("Daniel", capture);
        signIn("outra-conta");
        api.held.onResult(new NicknameApi.Response(200, "Daniel"));
        assertFailure(NicknameService.Status.CANCELLED);

        service.setNickname("Daniel", capture);
        sessions.logout(null, null);
        api.held.onResult(new NicknameApi.Response(200, "Daniel"));
        assertFailure(NicknameService.Status.CANCELLED);
        assertFalse(sessions.hasSession());
    }

    @Test
    public void falhaAoGravarNaoViraSucesso() {
        memory.failWrite = true;
        answer(200, "Daniel");
        service.setNickname("Daniel", capture);
        assertFailure(NicknameService.Status.STORAGE_ERROR);
    }

    @Test
    public void leituraDoCampoNickname() throws JSONException {
        assertFalse(NicknameField.from(new JSONObject("{}")).known);
        NicknameField empty = NicknameField.from(new JSONObject("{\"nickname\":null}"));
        assertTrue(empty.known);
        assertNull(empty.value);
        assertEquals("Ana_2",
                NicknameField.from(new JSONObject("{\"nickname\":\"Ana_2\"}")).value);
        assertFalse(NicknameField.from(new JSONObject("{\"nickname\":7}")).known);
    }

    @Test
    public void refreshAtualizaSemApagarNickConfirmado() {
        AuthSession base = new AuthSession("Bearer", "a", "r", 0, 0);
        AuthSession named = AuthSession.fromRefresh(base,
                new TokenPayload("Bearer", "b", "", 900, "", "", "Ana", true), NOW);
        assertEquals("Ana", named.nickname);
        TokenPayload absent = new TokenPayload("Bearer", "c", "", 900, "", "");
        TokenPayload nullNick = new TokenPayload("Bearer", "c", "", 900, "", "", null, true);
        assertEquals("Ana", AuthSession.fromRefresh(named, absent, NOW).nickname);
        assertEquals("Ana", AuthSession.fromRefresh(named, nullNick, NOW).nickname);
        assertTrue(AuthSession.fromRefresh(base, nullNick, NOW).nicknameKnown);
    }

    @Test
    public void loginPorEmailGravaONick() {
        AuthApi loginApi = new FakeLogin();
        new EmailAuth(loginApi, sessions::saveSession, () -> NOW).login("a@b.com", "x", r -> { });
        assertEquals("Ana", sessions.currentNickname());
    }

    private static final class FakeLogin implements AuthApi {
        @Override public void login(String e, String p, Callback<EmailResponse> c) {
            c.onResult(new EmailResponse(200,
                    new TokenPayload("Bearer", "a", "", 900, "r", "", "Ana", true)));
        }
        @Override public void register(String e, String p, String n, Callback<EmailResponse> c) { }
        @Override public void refresh(String t, Callback<RefreshResponse> c) { }
        @Override public void logout(String t, Callback<Boolean> c) { }
    }

    @Test
    public void sessaoAntigaContinuaLegivelENickPersiste() throws IOException {
        // Bytes no formato gravado pela versÃƒÂ£o anterior do app.
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(1);
        for (String value : new String[] {"Bearer", "a", "r"}) {
            out.writeInt(value.length());
            out.writeBytes(value);
        }
        out.writeLong(5);
        out.writeLong(6);
        AuthSession old = AuthSession.fromBytes(bytes.toByteArray());
        assertEquals("r", old.refreshToken);
        assertFalse(old.nicknameKnown);

        AuthSession reread = AuthSession.fromBytes(old.withNickname("Ana").toBytes());
        assertEquals("Ana", reread.nickname);
        assertTrue(AuthSession.fromBytes(old.withNickname(null).toBytes()).nicknameKnown);
    }
}
