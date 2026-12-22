package com.xyron.game.launcher.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

import java.util.TimeZone;

public class ProfileInfoTest {

    private static final TimeZone BRASIL = TimeZone.getTimeZone("America/Sao_Paulo");

    private static JSONObject json(String text) throws Exception {
        return new JSONObject(text);
    }

    @Test
    public void leContaEFormataDataNoFusoDoBrasil() throws Exception {
        ProfileInfo.Account account = ProfileInfo.parseAccount(json(
                "{\"id\":\"abc\",\"createdAt\":\"2026-03-01T01:00:00.000Z\"}"), BRASIL);
        assertEquals("abc", account.id);
        assertEquals("28/02/2026", account.createdAt);
    }

    @Test
    public void respostaVaziaOuDataInvalidaNaoInventaDados() throws Exception {
        assertNull(ProfileInfo.parseAccount(json("{}"), BRASIL));
        assertNull(ProfileInfo.parseAccount(null, BRASIL));
        assertNull(ProfileInfo.parseDiscord(json("{}")));
        assertNull(ProfileInfo.formatDate("abc", BRASIL));
    }

    @Test
    public void leNomeEmailEVerificacaoDaIdentidadeDiscord() throws Exception {
        ProfileInfo.Discord discord = ProfileInfo.parseDiscord(json(
                "{\"identities\":[{\"provider\":\"discord\","
                + "\"displayName\":\"Ana Maria\",\"email\":\"ana@b.com\","
                + "\"emailVerified\":true,\"linkedAt\":\"2026-03-01T00:00:00.000Z\"}]}"));

        assertTrue(discord.linked);
        assertEquals("Ana Maria", discord.username);
        assertEquals("ana@b.com", discord.email);
        assertTrue(discord.emailVerified);
    }

    @Test
    public void naoConsideraEmailNaoVerificadoComoVerificado() throws Exception {
        ProfileInfo.Discord discord = ProfileInfo.parseDiscord(json(
                "{\"identities\":[{\"provider\":\"discord\","
                + "\"displayName\":\"Ana\",\"email\":\"ana@b.com\","
                + "\"emailVerified\":false}]}"));

        assertEquals("ana@b.com", discord.email);
        assertFalse(discord.emailVerified);
    }

    @Test
    public void identidadeSemEmailPermaneceSemEmail() throws Exception {
        ProfileInfo.Discord discord = ProfileInfo.parseDiscord(json(
                "{\"identities\":[{\"provider\":\"discord\","
                + "\"displayName\":\"Ana\",\"email\":null,\"emailVerified\":false}]}"));

        assertTrue(discord.linked);
        assertNull(discord.email);
        assertEquals("Ana", discord.username);
    }

    @Test
    public void outroProvedorNaoContaComoDiscord() throws Exception {
        assertFalse(ProfileInfo.parseDiscord(json(
                "{\"identities\":[{\"provider\":\"google\"}]}")).linked);
        assertFalse(ProfileInfo.parseDiscord(json(
                "{\"identities\":[]}")).linked);
    }
}