package com.ebanking.client;

import com.ebanking.ui.*;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

/** Messagerie avec le banquier (fonctionnalité supplémentaire). Les nouveaux messages arrivent en temps réel. */
class MessagesPage extends JPanel {

    private final Timer poll;

    MessagesPage(ClientShell shell) {
        super(new BorderLayout(0, 18));
        setOpaque(false);
        setBorder(new EmptyBorder(28, 36, 28, 36));
        Session s = shell.session;

        Widgets.ChatView[] chat = new Widgets.ChatView[1];
        // Envoi puis rechargement immédiat du fil : le message apparaît sans attendre l'actualisation.
        chat[0] = new Widgets.ChatView(false, text ->
                UI.async(() -> { s.bank().sendMessage(s.token, text); return s.bank().getMessages(s.token); },
                        list -> chat[0].setMessages(list), shell::fail));
        Runnable load = () -> UI.async(() -> s.bank().getMessages(s.token), list -> chat[0].setMessages(list), shell::fail);

        add(ClientShell.header("Messagerie", "Échangez avec votre conseiller bancaire.", null), BorderLayout.NORTH);
        UI.Card card = new UI.Card(new BorderLayout(), 16);
        card.add(chat[0]);
        add(card, BorderLayout.CENTER);

        load.run();
        // Avec le rappel RMI, le serveur prévient dès qu'un message arrive ; l'actualisation périodique reste un filet de sécurité.
        s.onEvent(n -> { if (n.kind == com.ebanking.common.Notification.Kind.MESSAGE) load.run(); });
        poll = new Timer(s.live ? 15000 : 3000, e -> { if (isShowing()) load.run(); });
        poll.start();
        SwingUtilities.invokeLater(chat[0]::focusInput);
    }

    @Override public void removeNotify() {
        super.removeNotify();
        poll.stop();
    }
}
