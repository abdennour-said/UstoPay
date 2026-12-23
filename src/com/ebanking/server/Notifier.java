package com.ebanking.server;

import com.ebanking.common.BankListener;
import com.ebanking.common.Notification;

import java.rmi.RemoteException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Envoi des notifications en temps réel par rappel RMI (callback).
 *
 * Chaque client connecté a exporté un objet {@link BankListener} ; le serveur en garde le stub
 * et l'appelle quand un événement le concerne. Les appels partent d'un pool de threads dédié :
 * une méthode métier ne reste jamais bloquée (ni le verrou de la base) parce qu'un client est lent
 * ou injoignable. Un abonné qui ne répond plus est retiré.
 */
final class Notifier {

    private static final class Sub {
        final BankListener listener;
        final String account; // null = banquier
        Sub(BankListener l, String account) { this.listener = l; this.account = account; }
        String who() { return account == null ? "banquier" : "client " + account; }
    }

    private final Map<String, Sub> subs = new ConcurrentHashMap<>(); // jeton de session → abonné
    private final AtomicInteger threads = new AtomicInteger();
    private final ExecutorService pool = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "Notifier-" + threads.incrementAndGet());
        t.setDaemon(true);
        return t;
    });

    void subscribe(String token, String account, BankListener l) {
        subs.put(token, new Sub(l, account));
        Log.info("Abonnement aux notifications : " + (account == null ? "banquier" : "client " + account));
    }

    void unsubscribe(String token) { subs.remove(token); }

    int count() { return subs.size(); }

    /** Notifie toutes les sessions ouvertes sur ce compte. */
    void toClient(String account, Notification n) {
        n.account = account;
        for (Map.Entry<String, Sub> e : subs.entrySet())
            if (account.equals(e.getValue().account)) send(e.getKey(), e.getValue(), n);
    }

    /** Notifie tous les banquiers connectés. */
    void toBankers(Notification n) {
        for (Map.Entry<String, Sub> e : subs.entrySet())
            if (e.getValue().account == null) send(e.getKey(), e.getValue(), n);
    }

    /** Notifie tout le monde (ex. nouveaux taux de change). */
    void toAll(Notification n) {
        for (Map.Entry<String, Sub> e : subs.entrySet()) send(e.getKey(), e.getValue(), n);
    }

    private void send(String token, Sub s, Notification n) {
        pool.submit(() -> {
            try {
                s.listener.onEvent(n); // [RMI] appel distant vers le client (le serveur utilise le stub du client)
                Log.info("Notification " + n.kind + " → " + s.who());
            } catch (RemoteException e) {
                // [RMI] client fermé ou réseau coupé : on oublie cet abonné
                subs.remove(token, s);
                Log.info("Abonné injoignable retiré (" + s.who() + ")");
            } catch (RuntimeException e) {
                Log.error("Notification impossible : " + e);
            }
        });
    }
}
