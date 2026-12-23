package com.ebanking.ui;

import com.ebanking.common.AssistantAction;
import com.ebanking.common.AssistantReply;
import com.ebanking.common.I18n;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.List;

/**
 * Conversation avec l'assistant IA (client ou banquier) : bulles, actions à confirmer, zone de saisie.
 * Toutes les demandes partent au serveur par RMI ; c'est le serveur qui appelle le modèle d'IA (gpt-oss-120b via Groq).
 */
public class AssistantPanel extends JPanel {

    /** Appels RMI utilisés par le panneau (le jeton est fourni par l'application). */
    public interface Backend {
        AssistantReply ask(String text) throws Exception;
        /** password : mot de passe du client pour une opération d'argent (sinon null). */
        String answer(long actionId, boolean confirm, String password) throws Exception;
        void reset() throws Exception;
    }

    private final Backend backend;
    private final String greeting;
    private final String[] suggestions;
    private final Runnable onChanged;
    private final UI.Page thread = new UI.Page(10);
    private final JScrollPane scroll;
    private final Field input = new Field(null, "Posez votre question à Mizan…");
    private final Button send = new Button(null, Icons.SEND, Button.Style.PRIMARY, true);
    private boolean busy;

    /**
     * @param onChanged appelé après une action confirmée (pour rafraîchir soldes, listes, badges…)
     */
    public AssistantPanel(Backend backend, String greeting, String[] suggestions, Runnable onChanged) {
        super(new BorderLayout());
        this.backend = backend;
        this.greeting = greeting;
        this.suggestions = suggestions;
        this.onChanged = onChanged;
        setOpaque(false);
        thread.setBorder(new EmptyBorder(14, 4, 12, 4));
        scroll = UI.scroll(thread);
        add(scroll, BorderLayout.CENTER);

        send.setPreferredSize(new Dimension(44, 44));
        JPanel composer = Stack.h(10, Stack.flex(input), send);
        composer.setBorder(new EmptyBorder(10, 0, 0, 0));
        add(composer, BorderLayout.SOUTH);
        Runnable doSend = () -> submit(input.text());
        send.onClick(doSend);
        input.onEnter(doSend);
        welcome();
    }

    public void focusInput() { input.focus(); }

    /** Nouvelle conversation : efface l'historique côté serveur et à l'écran. */
    public void reset() {
        if (busy) return;
        UI.async(() -> { backend.reset(); return null; }, x -> { thread.removeAll(); welcome(); refresh(); }, this::error);
    }

    private void welcome() {
        thread.add(new ChatBubble(I18n.tr(greeting), false));
        if (suggestions.length > 0) {
            JPanel chips = new JPanel(new FlowLayout(FlowLayout.LEADING, 8, 4));
            chips.setOpaque(false);
            for (String s : suggestions) {
                Button b = new Button(s, null, Button.Style.SECONDARY, true);
                b.onClick(() -> submit(I18n.tr(s)));
                chips.add(b);
            }
            thread.add(chips);
        }
        refresh();
    }

    private void submit(String text) {
        text = text == null ? "" : text.trim();
        if (text.isEmpty() || busy) return;
        input.setText("");
        thread.add(new ChatBubble(text, true));
        ChatBubble typing = new ChatBubble("…", false);
        thread.add(typing);
        setBusy(true);
        refresh();
        final String q = text;
        UI.async(() -> backend.ask(q), r -> {
            thread.remove(typing);
            thread.add(new ChatBubble(clean(r.text), false));
            for (AssistantAction a : r.actions) thread.add(new ActionCard(a));
            setBusy(false);
            refresh();
            input.focus();
        }, msg -> {
            thread.remove(typing);
            error(msg);
            setBusy(false);
            input.focus();
        });
    }

    private void setBusy(boolean b) {
        busy = b;
        send.setBusy(b);
        input.setEditable(!b);
    }

    private void error(String msg) {
        JLabel l = UI.label(msg, 13, Theme.MEDIUM, Theme.RED_TEXT);
        l.setBorder(new EmptyBorder(2, 6, 2, 6));
        thread.add(l);
        refresh();
    }

    private void refresh() {
        thread.revalidate();
        thread.repaint();
        SwingUtilities.invokeLater(() -> {
            thread.validate();
            JScrollBar bar = scroll.getVerticalScrollBar();
            bar.setValue(bar.getMaximum());
        });
    }

    /** Retire la mise en forme Markdown (**gras**, titres, puces) : les bulles affichent du texte simple. */
    static String clean(String t) {
        if (t == null) return "";
        StringBuilder b = new StringBuilder();
        for (String line : t.replace("\r", "").split("\n", -1)) {
            String l = line.replace("**", "").replace("__", "").replace("`", "");
            String trimmed = l.trim();
            if (trimmed.startsWith("#")) l = trimmed.replaceFirst("^#+\\s*", "");
            else if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) l = "• " + trimmed.substring(2);
            b.append(l).append('\n');
        }
        return b.toString().replaceAll("\n{3,}", "\n\n").trim();
    }

    // ------------------------------------------------------------------ bulle

    /** Bulle de discussion (texte affiché tel quel, sans traduction). */
    private static final class ChatBubble extends JComponent {
        private final boolean mine;
        private final UI.TextBlock measure;

        ChatBubble(String text, boolean mine) {
            this.mine = mine;
            measure = new UI.TextBlock("", 14, Theme.REGULAR, Theme.LABEL).raw(text);
        }

        private int maxText() { return Math.max(140, (int) ((getWidth() > 0 ? getWidth() : 640) * 0.72) - 28); }

        @Override public Dimension getPreferredSize() {
            return new Dimension(200, measure.lines(maxText()).size() * 20 + 18);
        }

        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            g.setFont(Theme.font(14, Theme.REGULAR));
            FontMetrics fm = g.getFontMetrics();
            List<String> lines = measure.lines(maxText());
            int tw = 0;
            for (String l : lines) tw = Math.max(tw, fm.stringWidth(l));
            int bw = tw + 28, bh = lines.size() * 20 + 18;
            boolean right = mine != I18n.rtl();
            int x = right ? getWidth() - bw : 0;
            g.setColor(mine ? Theme.ACCENT : Theme.BUBBLE);
            g.fillRoundRect(x, 0, bw, bh, 34, 34);
            g.setColor(mine ? Color.WHITE : Theme.LABEL);
            int y = 9 + (20 - fm.getHeight()) / 2 + fm.getAscent();
            for (String l : lines) {
                int lx = I18n.rtl() ? x + bw - 14 - fm.stringWidth(l) : x + 14;
                g.drawString(l, lx, y);
                y += 20;
            }
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ action à confirmer

    /** Carte d'une action préparée par l'assistant : rien n'est fait avant « Confirmer ». */
    private final class ActionCard extends JPanel {
        ActionCard(AssistantAction a) {
            super(new BorderLayout());
            setOpaque(false);
            setBorder(new EmptyBorder(14, 16, 14, 16));
            JPanel body = Stack.v(8);
            body.add(Stack.h(10, new UI.IconBadge(a.sensitive ? Icons.ALERT : Icons.CHECK, a.sensitive ? Theme.ORANGE : Theme.ACCENT, 28),
                    Stack.flex(Stack.v(2, UI.label(a.title, 15, Theme.BOLD, Theme.LABEL),
                            UI.caption("Action préparée par Mizan : rien n'est fait sans votre confirmation.")))));
            body.add(new UI.TextBlock("", 14, Theme.REGULAR, Theme.LABEL).raw(a.details).maxWidth(560));
            // Opération d'argent : le mot de passe est saisi ici, envoyé au serveur par RMI, jamais à l'IA.
            Field pwd = null;
            if (a.needsPassword) {
                pwd = new Field("Mot de passe", "Votre mot de passe", true)
                        .helper("Saisissez votre mot de passe pour confirmer. Il n'est jamais envoyé à Mizan.");
                body.add(pwd);
            }
            Button cancel = new Button("Annuler", Button.Style.GHOST);
            Button ok = Button.primary("Confirmer");
            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 8, 0));
            buttons.setOpaque(false);
            buttons.add(cancel);
            buttons.add(ok);
            body.add(buttons);
            add(body);

            Field password = pwd;
            cancel.onClick(() -> answer(a, false, buttons, cancel, ok, password));
            ok.onClick(() -> answer(a, true, buttons, cancel, ok, password));
            if (password != null) ((JTextField) password.input()).addActionListener(e -> { if (ok.isEnabled()) ok.doClick(); });
        }

        private void answer(AssistantAction a, boolean confirm, JPanel buttons, Button cancel, Button ok, Field password) {
            String pw = confirm && password != null ? password.text() : null;
            if (confirm && password != null && pw.isEmpty()) {
                password.setError("Saisissez votre mot de passe.");
                password.input().requestFocusInWindow();
                return;
            }
            (confirm ? ok : cancel).setBusy(true);
            cancel.setEnabled(false);
            ok.setEnabled(false);
            UI.async(() -> backend.answer(a.id, confirm, pw), result -> {
                if (password != null) password.setVisible(false);
                buttons.removeAll();
                JLabel l = UI.label((confirm ? "✓ " : "") + result, 13, Theme.SEMIBOLD, confirm ? Theme.GREEN_TEXT : Theme.SECONDARY);
                buttons.add(l);
                buttons.revalidate();
                buttons.repaint();
                if (confirm) {
                    Toast.success(this, "Action effectuée");
                    if (onChanged != null) onChanged.run();
                }
            }, msg -> {
                // mot de passe faux : on laisse la carte ouverte pour réessayer
                if (password != null && msg != null && (msg.startsWith("Mot de passe") || msg.startsWith("Trop de tentatives"))) {
                    ok.setBusy(false);
                    cancel.setBusy(false);
                    ok.setEnabled(true);
                    cancel.setEnabled(true);
                    password.setText("");
                    password.setError(msg);
                    password.input().requestFocusInWindow();
                    return;
                }
                if (password != null) password.setVisible(false);
                buttons.removeAll();
                buttons.add(UI.label(msg, 13, Theme.MEDIUM, Theme.RED_TEXT));
                buttons.revalidate();
                buttons.repaint();
            });
        }

        @Override public Dimension getMaximumSize() { return new Dimension(640, getPreferredSize().height); }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            g.setColor(Theme.CARD);
            g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 22, 22);
            g.setColor(Theme.SEPARATOR);
            g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 22, 22);
            g.dispose();
        }
    }
}
