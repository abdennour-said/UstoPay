package com.ebanking.ui;

import com.ebanking.common.I18n;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Area;
import java.awt.geom.RoundRectangle2D;
import java.util.List;
import java.util.function.Supplier;

/**
 * Guide de découverte pas à pas : la fenêtre s'assombrit, sauf l'élément présenté (mis en lumière),
 * et une carte explique à quoi il sert. Suivant / Précédent / Passer ; flèches, Entrée et Échap au clavier.
 * Une étape sans cible affiche la carte au centre (accueil, conclusion).
 */
public class Guide extends JComponent {

    /** Une étape : titre, explication, élément à mettre en lumière (ou null) et action à l'arrivée. */
    public static final class Step {
        final Icons icon;
        final String title, text;
        final Supplier<JComponent> target;
        final Runnable onEnter;

        public Step(Icons icon, String title, String text, Supplier<JComponent> target, Runnable onEnter) {
            this.icon = icon;
            this.title = title;
            this.text = text;
            this.target = target;
            this.onEnter = onEnter;
        }
    }

    private static final int CARD_W = 380, PAD = 6, GAP = 18;

    private final JRootPane root;
    private final Component previousGlass;
    private final List<Step> steps;
    private final Runnable onFinish;
    private final JPanel card = new JPanel(new BorderLayout()) {
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            Theme.shadow(g, 0, 0, getWidth(), getHeight(), 24, 18, 0.25);
            g.setColor(Theme.CARD);
            g.fillRoundRect(0, 0, getWidth(), getHeight(), 24, 24);
            g.dispose();
        }
    };
    // projecteur (x, y, largeur, hauteur) et opacité générale, animés
    private final Spring sx, sy, sw, sh;
    private final Spring fade = new Spring(0, 0.3, 1.0, this::repaint);
    private int index = -1;
    private boolean closing;

    private Guide(Component owner, List<Step> steps, Runnable onFinish) {
        root = SwingUtilities.getRootPane(owner);
        previousGlass = root.getGlassPane();
        this.steps = steps;
        this.onFinish = onFinish;
        Runnable moved = () -> { placeCard(); repaint(); };
        sx = Spring.ui(0, moved);
        sy = Spring.ui(0, moved);
        sw = Spring.ui(0, moved);
        sh = Spring.ui(0, moved);
        setLayout(null);
        setOpaque(false);
        card.setOpaque(false);
        card.setBorder(new EmptyBorder(22, 22, 18, 22));
        add(card);

        // le voile bloque la souris et le clavier vers l'application en dessous
        addMouseListener(new MouseAdapter() { });
        addMouseMotionListener(new MouseMotionAdapter() { });
        setFocusTraversalKeysEnabled(false);
        key(KeyEvent.VK_ESCAPE, "skip", () -> finish());
        key(KeyEvent.VK_RIGHT, "next", () -> go(index + 1));
        key(KeyEvent.VK_ENTER, "enter", () -> go(index + 1));
        key(KeyEvent.VK_LEFT, "prev", () -> go(index - 1));
        addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) { aim(false); }
        });
    }

    private void key(int code, String name, Runnable r) {
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(code, 0), name);
        getActionMap().put(name, new AbstractAction() {
            public void actionPerformed(ActionEvent e) { if (!closing) r.run(); }
        });
    }

    /** Lance le guide sur la fenêtre de {@code owner}. {@code onFinish} est appelé à la fin ou si on le passe. */
    public static Guide start(Component owner, List<Step> steps, Runnable onFinish) {
        Guide g = new Guide(owner, steps, onFinish);
        g.root.setGlassPane(g);
        g.setVisible(true);
        g.fade.setTarget(1);
        g.go(0);
        SwingUtilities.invokeLater(g::requestFocusInWindow);
        return g;
    }

    private void go(int i) {
        if (i < 0) return;
        if (i >= steps.size()) { finish(); return; }
        boolean first = index < 0;
        index = i;
        Step s = steps.get(i);
        if (s.onEnter != null) s.onEnter.run();
        buildCard(s);
        aim(first);
        // la page change sous le voile : on recadre une fois la mise en page terminée
        SwingUtilities.invokeLater(() -> aim(false));
    }

    /** Déplace le projecteur sur la cible de l'étape (ou le replie au centre s'il n'y en a pas). */
    private void aim(boolean snap) {
        if (index < 0 || getWidth() == 0) return;
        Step s = steps.get(index);
        JComponent t = s.target == null ? null : s.target.get();
        Rectangle r;
        if (t != null && t.isShowing()) {
            r = SwingUtilities.convertRectangle(t.getParent(), t.getBounds(), this);
            r.grow(PAD, PAD);
        } else {
            r = new Rectangle(getWidth() / 2, getHeight() / 2, 0, 0);
        }
        if (snap) { sx.snap(r.x); sy.snap(r.y); sw.snap(r.width); sh.snap(r.height); }
        else { sx.setTarget(r.x); sy.setTarget(r.y); sw.setTarget(r.width); sh.setTarget(r.height); }
        placeCard();
        repaint();
    }

    private boolean spotlight() { return sw.target > 1; }

    /** La carte se place à côté du projecteur (à droite, ou à gauche en arabe), sinon au centre. */
    private void placeCard() {
        Dimension d = card.getPreferredSize();
        int w = CARD_W, h = d.height, x, y;
        if (!spotlight()) {
            x = (getWidth() - w) / 2;
            y = (getHeight() - h) / 2;
        } else {
            boolean rtl = I18n.rtl();
            x = rtl ? (int) (sx.value - GAP - w) : (int) (sx.value + sw.value + GAP);
            y = (int) (sy.value + sh.value / 2 - h / 2);
            x = Math.max(16, Math.min(x, getWidth() - w - 16));
            y = Math.max(16, Math.min(y, getHeight() - h - 16));
        }
        if (!card.getBounds().equals(new Rectangle(x, y, w, h)) || !card.isValid()) {
            card.setBounds(x, y, w, h);
            card.validate(); // le voile n'a pas de gestionnaire de mise en page : on dispose la carte nous-mêmes
            card.repaint();
        }
    }

    private void buildCard(Step s) {
        card.removeAll();
        JPanel body = Stack.v(10);
        boolean last = index == steps.size() - 1;
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(UI.label(I18n.f("Étape {0} sur {1}", index + 1, steps.size()), 12, Theme.SEMIBOLD, Theme.ACCENT), BorderLayout.LINE_START);
        if (!last) {
            JLabel skip = UI.label("Passer le guide", 12, Theme.MEDIUM, Theme.SECONDARY);
            skip.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            skip.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) { finish(); }
                @Override public void mouseEntered(MouseEvent e) { skip.setForeground(Theme.LABEL); }
                @Override public void mouseExited(MouseEvent e) { skip.setForeground(Theme.SECONDARY); }
            });
            top.add(skip, BorderLayout.LINE_END);
        }
        body.add(top);
        body.add(Stack.h(12, new UI.IconBadge(s.icon, Theme.ACCENT, 36), Stack.flex(UI.label(s.title, 18, Theme.BOLD, Theme.LABEL))));
        body.add(new UI.TextBlock(s.text, 14, Theme.REGULAR, Theme.SECONDARY).maxWidth(CARD_W - 44));
        body.add(Stack.gap(2));
        body.add(new Dots(steps.size(), index));

        Button prev = Button.secondary("Précédent");
        Button next = Button.primary(last ? "Terminer" : index == 0 ? "Commencer" : "Suivant");
        prev.onClick(() -> go(index - 1));
        next.onClick(() -> go(index + 1));
        JPanel buttons = new JPanel(new BorderLayout());
        buttons.setOpaque(false);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.TRAILING, 8, 0));
        right.setOpaque(false);
        if (index > 0) right.add(prev);
        right.add(next);
        buttons.add(right, BorderLayout.LINE_END);
        body.add(buttons);
        card.add(body);
        card.invalidate();
        placeCard();
        SwingUtilities.invokeLater(next::requestFocusInWindow);
    }

    private void finish() {
        if (closing) return;
        closing = true;
        card.setVisible(false);
        fade.onSettle(() -> {
            setVisible(false);
            root.setGlassPane(previousGlass);
            previousGlass.setVisible(false);
            if (onFinish != null) onFinish.run();
        });
        fade.setTarget(0);
    }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = Theme.hq(g0);
        double a = Math.max(0, Math.min(1, fade.value));
        Area veil = new Area(new Rectangle(0, 0, getWidth(), getHeight()));
        RoundRectangle2D hole = null;
        if (sw.value > 1 && sh.value > 1) {
            hole = new RoundRectangle2D.Double(sx.value, sy.value, sw.value, sh.value, 16, 16);
            veil.subtract(new Area(hole));
        }
        g.setColor(new Color(0, 0, 0, (int) Math.round(140 * a)));
        g.fill(veil);
        if (hole != null) {
            g.setStroke(new BasicStroke(2.5f));
            g.setColor(Theme.alpha(Theme.ACCENT, 0.9 * a));
            g.draw(hole);
        }
        g.dispose();
    }

    /** Points de progression. */
    private static final class Dots extends JComponent {
        final int count, current;
        Dots(int count, int current) { this.count = count; this.current = current; setPreferredSize(new Dimension(10, 8)); }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            int x = I18n.rtl() ? getWidth() : 0;
            for (int i = 0; i < count; i++) {
                int w = i == current ? 18 : 6;
                if (I18n.rtl()) x -= w;
                g.setColor(i == current ? Theme.ACCENT : i < current ? Theme.alpha(Theme.ACCENT, 0.4) : Theme.FILL_STRONG);
                g.fillRoundRect(x, 1, w, 6, 6, 6);
                if (!I18n.rtl()) x += w + 5; else x -= 5;
            }
            g.dispose();
        }
    }
}
