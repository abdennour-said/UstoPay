package com.ebanking.ui;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;

/**
 * Feuille modale : le fond s'assombrit (focus sur la tâche) et la carte monte depuis le bas.
 * Elle repart par le même chemin. Échap annule. Réservée aux actions importantes ou irréversibles.
 */
public class Sheet extends JComponent {

    private final JRootPane root;
    private final JPanel card;
    private final Component previousGlass;
    private final Spring appear = new Spring(0, 0.36, 1.0, this::relayout).onSettle(this::settled);
    private boolean closing;
    private Runnable onCancel;

    private Sheet(Component owner, JComponent content, int width) {
        root = SwingUtilities.getRootPane(owner);
        // Une feuille qui finit de se fermer n'est pas « ce qu'il y avait avant » : on remonte à ce qu'elle cachait.
        Component glass = root.getGlassPane();
        previousGlass = glass instanceof Sheet ? ((Sheet) glass).previousGlass : glass;
        setLayout(null);
        setOpaque(false);

        card = new JPanel(new BorderLayout()) {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = Theme.hq(g0);
                g.setColor(Theme.CARD);
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 28, 28);
                g.dispose();
            }
        };
        card.setOpaque(false);
        card.setBorder(new EmptyBorder(26, 26, 22, 26));
        card.add(content);
        add(card);
        card.setSize(width, 10);
        card.setSize(width, card.getPreferredSize().height);

        // Le voile intercepte les clics et le clavier vers la fenêtre en dessous.
        addMouseListener(new MouseAdapter() { });
        addMouseMotionListener(new MouseMotionAdapter() { });
        addKeyListener(new KeyAdapter() { });
        setFocusTraversalKeysEnabled(false);
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "cancel");
        getActionMap().put("cancel", new AbstractAction() {
            public void actionPerformed(ActionEvent e) { if (onCancel != null) onCancel.run(); close(); }
        });
        addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) { relayout(); }
        });
    }

    /** Ouvre une feuille avec un contenu libre. */
    public static Sheet open(Component owner, JComponent content, int width) {
        Sheet s = new Sheet(owner, content, width);
        s.root.setGlassPane(s);
        s.setVisible(true);
        s.relayout();
        s.appear.setTarget(1);
        SwingUtilities.invokeLater(() -> {
            Component f = firstFocusable(s.card);
            if (f != null) f.requestFocusInWindow(); else s.requestFocusInWindow();
        });
        return s;
    }

    private static Component firstFocusable(Container c) {
        for (Component ch : c.getComponents()) {
            if (ch instanceof JTextField) return ch;
            if (ch instanceof Container) { Component f = firstFocusable((Container) ch); if (f != null) return f; }
        }
        return null;
    }

    public Sheet onCancel(Runnable r) { onCancel = r; return this; }

    public void close() {
        if (closing) return;
        closing = true;
        appear.setTarget(0);
    }

    private void settled() {
        if (closing && appear.value <= 0) {
            setVisible(false);
            // Si une autre feuille s'est ouverte pendant la fermeture (ex. : le résultat du serveur arrive avant la
            // fin de l'animation), elle reste à l'écran : on ne remet l'ancien plan que si c'est encore nous.
            if (root.getGlassPane() == this) {
                root.setGlassPane(previousGlass);
                previousGlass.setVisible(false);
            }
        }
    }

    private void relayout() {
        int w = card.getWidth();
        // Deux passes : la première donne leur vraie largeur aux textes, la seconde mesure leur hauteur une fois
        // les retours à la ligne connus (l'anglais ou l'arabe peuvent prendre plus de lignes que le français).
        for (int pass = 0; pass < 2; pass++) {
            forget(card); // oublie les tailles mesurées avant que les textes connaissent leur largeur
            card.setSize(w, card.getPreferredSize().height);
            card.validate();
        }
        int h = card.getHeight();
        double p = appear.value;
        int x = (getWidth() - w) / 2;
        int y = (int) Math.round((getHeight() - h) / 2.0 + (1 - p) * 60);
        card.setLocation(x, y);
        card.validate();
        repaint();
    }

    private static void forget(Component c) {
        c.invalidate();
        if (c instanceof Container) for (Component ch : ((Container) c).getComponents()) forget(ch);
    }

    @Override protected void paintComponent(Graphics g) {
        double p = Math.max(0, Math.min(1, appear.value));
        g.setColor(new Color(0, 0, 0, (int) (95 * p)));
        g.fillRect(0, 0, getWidth(), getHeight());
    }

    @Override protected void paintChildren(Graphics g0) {
        double p = Math.max(0, Math.min(1, appear.value));
        Graphics2D g = Theme.hq(g0);
        g.setComposite(AlphaComposite.SrcOver.derive((float) p));
        Rectangle r = card.getBounds();
        Theme.shadow(g, r.x, r.y, r.width, r.height, 28, 14, 0.25);
        double s = 0.96 + 0.04 * p;
        g.translate(r.getCenterX(), r.getCenterY());
        g.scale(s, s);
        g.translate(-r.getCenterX(), -r.getCenterY());
        super.paintChildren(g);
        g.dispose();
    }

    // ------------------------------------------------------------------ confirmation prête à l'emploi

    /** Feuille de confirmation : titre, message, bouton d'action et "Annuler". */
    public static Sheet confirm(Component owner, Icons icon, Color tint, String title, String message,
                                String confirmLabel, boolean destructive, Runnable onConfirm) {
        JPanel content = Stack.v(14);
        JPanel head = Stack.h(14, new UI.IconBadge(icon, tint, 44), UI.label(title, 19, Theme.BOLD, Theme.LABEL));
        content.add(head);
        content.add(new UI.TextBlock(message, 14, Theme.REGULAR, Theme.SECONDARY).maxWidth(380));
        content.add(Stack.gap(4));
        Button cancel = new Button("Annuler", Button.Style.GHOST);
        Button ok = new Button(confirmLabel, destructive ? Button.Style.DESTRUCTIVE : Button.Style.PRIMARY);
        content.add(Stack.cols(2, 10, cancel, ok));
        Sheet[] s = new Sheet[1];
        cancel.onClick(() -> s[0].close());
        ok.onClick(() -> { s[0].close(); onConfirm.run(); });
        s[0] = open(owner, content, 440);
        SwingUtilities.invokeLater(ok::requestFocusInWindow);
        return s[0];
    }

    /** Opération d'argent : reçoit le mot de passe saisi et appelle le serveur (dans un thread de fond). */
    public interface SecuredCall<T> { T run(String password) throws Exception; }

    /**
     * Confirmation d'une opération d'argent AVEC le mot de passe du client.
     * Le mot de passe est envoyé au serveur (RMI sur TLS), qui le vérifie : s'il est faux, la feuille reste
     * ouverte pour réessayer ; toute autre erreur ferme la feuille et part dans {@code onError}.
     */
    public static <T> Sheet confirmWithPassword(Component owner, Icons icon, Color tint, String title, String message,
                                                String confirmLabel, boolean destructive, SecuredCall<T> call,
                                                java.util.function.Consumer<T> onDone, java.util.function.Consumer<String> onError) {
        JPanel content = Stack.v(14);
        content.add(Stack.h(14, new UI.IconBadge(icon, tint, 44), UI.label(title, 19, Theme.BOLD, Theme.LABEL)));
        content.add(new UI.TextBlock(message, 14, Theme.REGULAR, Theme.SECONDARY).maxWidth(380));
        Field pwd = new Field("Mot de passe", "Votre mot de passe", true)
                .helper("Saisissez votre mot de passe pour confirmer l'opération.");
        content.add(pwd);
        Button cancel = new Button("Annuler", Button.Style.GHOST);
        Button ok = new Button(confirmLabel, destructive ? Button.Style.DESTRUCTIVE : Button.Style.PRIMARY);
        content.add(Stack.cols(2, 10, cancel, ok));
        Sheet[] s = new Sheet[1];
        cancel.onClick(() -> s[0].close());
        ok.onClick(() -> {
            String pw = pwd.text();
            if (pw.isEmpty()) { pwd.setError("Saisissez votre mot de passe."); pwd.focus(); return; }
            ok.setBusy(true);
            cancel.setEnabled(false);
            UI.async(() -> call.run(pw), r -> {
                s[0].close();
                onDone.accept(r);
            }, msg -> {
                ok.setBusy(false);
                cancel.setEnabled(true);
                if (msg != null && (msg.startsWith("Mot de passe") || msg.startsWith("Trop de tentatives"))) {
                    pwd.setText("");
                    pwd.setError(msg);
                    pwd.focus();
                } else {
                    s[0].close();
                    onError.accept(msg);
                }
            });
        });
        ((JTextField) pwd.input()).addActionListener(e -> ok.doClick());
        s[0] = open(owner, content, 440);
        SwingUtilities.invokeLater(pwd::focus);
        return s[0];
    }
}
