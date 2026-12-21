package com.xyron.game.launcher.auth;

import java.io.IOException;

/** Guarda um bloco de bytes (já criptografado). */
public interface SessionStorage {

    /** @return os bytes salvos, ou null se não houver nada. */
    byte[] read() throws IOException;

    /** @return true só se a gravação foi concluída. */
    boolean write(byte[] data);

    /** @return true se não sobrou nada gravado. */
    boolean clear();
}
