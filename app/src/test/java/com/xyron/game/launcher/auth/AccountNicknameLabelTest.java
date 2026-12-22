package com.xyron.game.launcher.auth;

import static org.junit.Assert.assertEquals;

import com.xyron.game.launcher.auth.NicknameService.AccountNicknameStatus;

import org.junit.Test;

public class AccountNicknameLabelTest {

    @Test
    public void mostraOValorConfirmadoPeloBackend() {
        assertEquals("Ana_1",
                AccountNicknameLabel.after(AccountNicknameStatus.EXISTING, "Ana_1", "Antigo"));
    }

    @Test
    public void semConexaoMantemOSalvoOuAvisa() {
        assertEquals("Ana_1",
                AccountNicknameLabel.after(AccountNicknameStatus.NO_CONNECTION, null, "Ana_1"));
        assertEquals("Sem conexão. Toque para tentar",
                AccountNicknameLabel.after(AccountNicknameStatus.NO_CONNECTION, null, null));
    }

    @Test
    public void semValorNaoInventaNickname() {
        assertEquals("Carregando…", AccountNicknameLabel.loading(null));
        assertEquals("Toque para atualizar",
                AccountNicknameLabel.after(AccountNicknameStatus.BUSY, null, null));
        assertEquals("Sem nome de conta",
                AccountNicknameLabel.after(AccountNicknameStatus.NEEDS_NICKNAME, null, null));
        assertEquals("Erro ao carregar. Toque para tentar",
                AccountNicknameLabel.after(AccountNicknameStatus.SERVER_ERROR, null, null));
    }

    @Test
    public void sessaoExpiradaNaoMostraValorSalvo() {
        assertEquals("Sessão expirada. Entre novamente.",
                AccountNicknameLabel.after(AccountNicknameStatus.SESSION_EXPIRED, null, "Ana_1"));
    }
}
