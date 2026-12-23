package com.ebanking.ui;

import com.ebanking.common.I18n;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;

/**
 * Bouton rond « Mizan » en bas de la fenêtre (à gauche en arabe) : un clic ouvre une petite fenêtre de
 * discussion au-dessus de la page en cours. C'est la même conversation que la page Mizan : le même
 * {@link AssistantPanel} passe de l'une à l'autre, l'historique ne se perd donc jamais.
 *
 * Le bouton et la fenêtre vivent dans le calque « palette » de la fenêtre (au-dessus des pages,
 * sous les feuilles modales) ; ils apparaissent et disparaissent avec l'écran qui les porte ({@code anchor}).
 */
public final class MizanDock {

    private static final int FAB = 58, MARGIN = 24, SHADOW = 18;

    private final JComponent anchor;
    private final AssistantPanel chat;
    private final Fab fab = new Fab();
    private final Popover popover;
    private JLayeredPane layer;
    private boolean buttonVisible = true, open;

    private final ComponentListener relayout = new ComponentAdapter() {
        @Override public void componentResized(ComponentEvent e) { place(); }
    };

    public MizanDock(JComponent anchor, AssistantPanel chat, String subtitle) {
        this.anchor = anchor;
        this.chat = chat;
        this.popover = new Popover(subtitle);
        fab.setToolTipText(I18n.tr("Parler à Mizan"));
        // attaché à la fenêtre tant que l'écran porteur est affiché (déconnexion, changement de thème…)
        anchor.addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) == 0) return;
            if (anchor.isShowing()) attach(); else detach();
        });
    }

    /** Le bouton est caché sur la page Mizan elle-même (la conversation y est déjà affichée). */
    public void setButtonVisible(boolean b) {
        buttonVisible = b;
        if (!b) close();
        fab.setVisible(b && layer != null);
    }

    public boolean isOpen() { return open; }

    public void toggle() { if (open) close(); else openChat(); }

    public void openChat() {
        if (layer == null || open) return;
        open = true;
        popover.body.removeAll();
        popover.body.add(chat);            // la conversation quitte la page Mizan si elle y était
        popover.setVisible(true);
        place();
        popover.body.revalidate();
        popover.appear.setTarget(1);
        fab.state.setTarget(1);
        SwingUtilities.invokeLater(chat::focusInput);
    }

    public void close() {
        if (!open) return;
        open = false;
        fab.state.setTarget(0);
        popover.appear.setTarget(0);
    }

    private void attach() {
        JRootPane root = SwingUtilities.getRootPane(anchor);
        if (root == null || layer == root.getLayeredPane()) return;
        detach();
        layer = root.getLayeredPane();
        layer.add(popover, JLayeredPane.PALETTE_LAYER);
        layer.add(fab, JLayeredPane.PALETTE_LAYER);
        layer.addComponentListener(relayout);
        fab.setVisible(buttonVisible);
        popover.setVisible(open);
        place();
    }

    private void detach() {
        if (layer == null) return;
        layer.removeComponentListener(relayout);
        layer.remove(fab);
        layer.remove(popover);
        layer.repaint();
        layer = null;
        open = false;
        fab.state.snap(0);
        popover.appear.snap(0);
    }

    private void place() {
        if (layer == null) return;
        int w = layer.getWidth(), h = layer.getHeight();
        boolean rtl = I18n.rtl();
        int fx = rtl ? MARGIN : w - MARGIN - FAB, fy = h - MARGIN - FAB;
        fab.setBounds(fx - SHADOW, fy - SHADOW, FAB + 2 * SHADOW, FAB + 2 * SHADOW);
        int pw = Math.min(410, w - 2 * MARGIN), ph = Math.min(600, h - FAB - 2 * MARGIN - 24);
        int px = rtl ? MARGIN : w - MARGIN - pw, py = fy - 14 - ph;
        popover.setBounds(px - SHADOW, py - SHADOW, pw + 2 * SHADOW, ph + 2 * SHADOW);
        popover.revalidate();
    }

    // ------------------------------------------------------------------ bouton rond

    private final class Fab extends JComponent {
        final Spring hover = Spring.ui(0, this::repaint);
        final Spring state = new Spring(0, 0.22, 1.0, this::repaint); // 0 = icône Mizan, 1 = croix

        Fab() {
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover.setTarget(1); }
                @Override public void mouseExited(MouseEvent e) { hover.setTarget(0); }
                @Override public void mouseClicked(MouseEvent e) { toggle(); }
            });
        }

        @Override public boolean contains(int x, int y) {
            int c = getWidth() / 2;
            return (x - c) * (x - c) + (y - c) * (y - c) <= (FAB / 2) * (FAB / 2);
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            double s = 1 + 0.06 * hover.value;
            int d = (int) Math.round(FAB * s), x = (getWidth() - d) / 2, y = (getHeight() - d) / 2;
            Theme.shadow(g, x, y + 2, d, d, d, 10, 0.30);
            g.setPaint(new GradientPaint(x, y, Theme.mix(Theme.ACCENT, Color.WHITE, 0.18), x + d, y + d, Theme.ACCENT_PRESSED));
            g.fillOval(x, y, d, d);
            double v = Math.max(0, Math.min(1, state.value));
            int icon = (int) Math.round(d * 0.5);
            Graphics2D a = (Graphics2D) g.create();
            a.setComposite(AlphaComposite.SrcOver.derive((float) (1 - v)));
            Icons.MIZAN.paint(a, x + (d - icon) / 2.0, y + (d - icon) / 2.0, icon, Color.WHITE);
            a.setComposite(AlphaComposite.SrcOver.derive((float) v));
            int c = (int) Math.round(d * 0.36);
            Icons.CLOSE.paint(a, x + (d - c) / 2.0, y + (d - c) / 2.0, c, Color.WHITE);
            a.dispose();
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ fenêtre de discussion

    private final class Popover extends JPanel {
        final JPanel body = new JPanel(new BorderLayout());
        final Spring appear = new Spring(0, 0.24, 1.0, this::repaint).onSettle(() -> { if (!open) setVisible(false); });

        Popover(String subtitle) {
            super(new BorderLayout());
            setOpaque(false);
            setVisible(false);
            setBorder(new EmptyBorder(SHADOW + 16, SHADOW + 16, SHADOW + 14, SHADOW + 16));
            body.setOpaque(false);

            Button fresh = new Button(null, Icons.PLUS, Button.Style.GHOST, true);
            fresh.setToolTipText(I18n.tr("Nouvelle conversation"));
            fresh.onClick(chat::reset);
            Button x = new Button(null, Icons.CLOSE, Button.Style.GHOST, true);
            x.setToolTipText(I18n.tr("Fermer"));
            x.onClick(MizanDock.this::close);
            JPanel head = Stack.h(10, new UI.IconBadge(Icons.MIZAN, Theme.ACCENT, 38),
                    Stack.flex(Stack.v(1, UI.label("Mizan", 16, Theme.BOLD, Theme.LABEL), UI.caption(subtitle))), fresh, x);
            head.setBorder(new EmptyBorder(0, 0, 8, 0));
            add(head, BorderLayout.NORTH);
            add(body, BorderLayout.CENTER);

            getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "close");
            getActionMap().put("close", new AbstractAction() {
                public void actionPerformed(ActionEvent e) { close(); }
            });
            // les clics dans la fenêtre ne traversent pas vers la page en dessous
            addMouseListener(new MouseAdapter() { });
        }

        @Override public boolean contains(int x, int y) {
            return x >= SHADOW && y >= SHADOW && x < getWidth() - SHADOW && y < getHeight() - SHADOW;
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            int w = getWidth() - 2 * SHADOW, h = getHeight() - 2 * SHADOW;
            Theme.shadow(g, SHADOW, SHADOW, w, h, 24, 12, 0.22);
            g.setColor(Theme.CARD);
            g.fillRoundRect(SHADOW, SHADOW, w, h, 24, 24);
            g.setColor(Theme.SEPARATOR);
            g.drawRoundRect(SHADOW, SHADOW, w - 1, h - 1, 24, 24);
            g.dispose();
        }

        /** Apparition : la fenêtre monte légèrement depuis le bouton en devenant opaque. */
        @Override public void paint(Graphics g0) {
            double v = Math.max(0, Math.min(1, appear.value));
            if (v >= 0.999) { super.paint(g0); return; }
            Graphics2D g = (Graphics2D) g0.create();
            g.setComposite(AlphaComposite.SrcOver.derive((float) v));
            double s = 0.94 + 0.06 * v;
            double ox = I18n.rtl() ? SHADOW : getWidth() - SHADOW, oy = getHeight();
            g.translate(ox, oy);
            g.scale(s, s);
            g.translate(-ox, -oy + 12 * (1 - v));
            super.paint(g);
            g.dispose();
        }
    }
}
