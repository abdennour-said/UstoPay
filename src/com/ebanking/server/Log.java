package com.ebanking.server;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Journal du serveur : console + fenêtre de supervision. Indique le thread qui traite chaque requête. */
public final class Log {
    private Log() {}

    private static final DateTimeFormatter F = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final List<Consumer<String>> listeners = new CopyOnWriteArrayList<>();

    public static void addListener(Consumer<String> l) { listeners.add(l); }

    public static void info(String msg) { emit("INFO ", msg); }
    public static void error(String msg) { emit("ERREUR", msg); }

    private static void emit(String level, String msg) {
        String line = LocalTime.now().format(F) + "  " + level + "  [" + Thread.currentThread().getName() + "]  " + msg;
        System.out.println(line);
        for (Consumer<String> l : listeners) l.accept(line);
    }
}
