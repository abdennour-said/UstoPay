package com.ebanking.client;

import com.ebanking.ui.*;
import com.ebanking.ui.Button;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

/** Mizan, assistant IA du client : répond sur ses comptes et prépare des opérations qu'il confirme. */
class AssistantPage extends JPanel {

    AssistantPage(ClientShell shell) {
        super(new BorderLayout(0, 18));
        setOpaque(false);
        setBorder(new EmptyBorder(28, 36, 28, 36));
        Session s = shell.session;

        AssistantPanel chat = shell.mizan; // même conversation que la bulle flottante

        Button fresh = new Button("Nouvelle conversation", Icons.PLUS, Button.Style.SECONDARY, true);
        fresh.onClick(chat::reset);
        add(ClientShell.header("Mizan", "Votre conseiller virtuel, propulsé par gpt-oss-120b (Groq).", fresh), BorderLayout.NORTH);
        UI.Card card = new UI.Card(new BorderLayout(), 16);
        card.add(chat);
        add(card, BorderLayout.CENTER);
        SwingUtilities.invokeLater(chat::focusInput);
    }
}
