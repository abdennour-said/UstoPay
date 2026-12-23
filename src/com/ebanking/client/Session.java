package com.ebanking.client;

import com.ebanking.common.AccountInfo;
import com.ebanking.common.BankService;
import com.ebanking.common.Connection;
import com.ebanking.common.Notification;
import com.ebanking.ui.UI;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Session client : jeton serveur + dernière copie du compte, partagée par toutes les pages. */
final class Session {
    final String token;
    AccountInfo account;
    private final List<Consumer<AccountInfo>> listeners = new ArrayList<>();      // page affichée
    private final List<Consumer<AccountInfo>> permanent = new ArrayList<>();      // barre latérale
    private final List<Consumer<Notification>> events = new ArrayList<>();        // page affichée
    /** true quand le serveur pousse les événements (rappel RMI actif). */
    boolean live;
    /** Pré-remplissage de la page Virement (depuis la page Bénéficiaires). */
    String transferTo;
    Runnable onExpired = () -> { };

    Session(String token, AccountInfo account) {
        this.token = token;
        this.account = account;
    }

    // [RMI] Renvoie le stub du serveur : session.bank().transfer(...) est un appel distant.
    BankService bank() throws Exception { return Connection.get(); }

    /** Écouteur lié à la page affichée (oublié au changement de page). */
    void onAccount(Consumer<AccountInfo> l) { listeners.add(l); }
    void onAccountPermanent(Consumer<AccountInfo> l) { permanent.add(l); }
    void clearPageListeners() { listeners.clear(); events.clear(); }
    void clearAll() { clearPageListeners(); permanent.clear(); }

    /** Événement temps réel reçu du serveur, pour la page affichée. */
    void onEvent(Consumer<Notification> l) { events.add(l); }

    void fire(Notification n) { for (Consumer<Notification> l : new ArrayList<>(events)) l.accept(n); }

    /** Recharge le compte depuis le serveur et prévient les pages (solde de la barre latérale, etc.). */
    void refresh() {
        UI.async(() -> bank().getAccount(token), a -> {
            account = a;
            for (Consumer<AccountInfo> l : new ArrayList<>(permanent)) l.accept(a);
            for (Consumer<AccountInfo> l : new ArrayList<>(listeners)) l.accept(a);
        }, this::handleError);
    }

    /** Traite une erreur : si la session a expiré, retour à l'écran de connexion. */
    boolean handleError(String msg) {
        if (msg != null && msg.contains("session a expiré")) { onExpired.run(); return true; }
        return false;
    }
}
