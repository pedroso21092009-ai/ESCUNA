package com.xyron.game.launcher.auth;

/** Retorno assíncrono simples (sem depender de Android). */
public interface Callback<T> {
    void onResult(T result);
}
