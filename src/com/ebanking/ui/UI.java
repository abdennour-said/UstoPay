package com.ebanking.ui;

import com.ebanking.common.BankException;
import com.ebanking.common.I18n;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicScrollBarUI;
import java.awt.*;
import java.rmi.RemoteException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/** Petits composants et utilitaires partagés. */
public final class UI {
    private UI() {}

    // ------------------------------------------------------------------ texte

    /** Étiquette dont le texte est traduit dans la langue de l'interface (y compris les mises à jour). */
    public static class TLabel extends JLabel {
        public TLabel(String text) { super(text); }
        @Override public void setText(String text) { super.setText(I18n.tr(text)); }
    }

    public static JLabel label(String text, float size, int weight, Color color) {
        JLabel l = new TLabel(text);
        l.setFont(Theme.font(size, weight));
        l.setForeground(color);
        return l;
    }

    public static JLabel title(String text) { return label(text, 30, Theme.BOLD, Theme.LABEL); }
    public static JLabel heading(String text) { return label(text, 17, Theme.SEMIBOLD, Theme.LABEL); }
    public static JLabel caption(String text) { return label(text, 13, Theme.REGULAR, Theme.SECONDARY); }

    /** Texte multiligne qui se replie selon la largeur disponible. */
    public static class TextBlock extends JComponent {
        private String text;
        private final float lineHeight;
        private int maxWidth = 520;

        public TextBlock(String text, float size, int weight, Color color) {
            this.text = text == null ? "" : I18n.tr(text);
            setFont(Theme.font(size, weight));
            setForeground(color);
            this.lineHeight = 1.4f;
        }

        public void setText(String t) { text = t == null ? "" : I18n.tr(t); revalidate(); repaint(); }
        /** Texte affiché tel quel, sans traduction (messages saisis par l'utilisateur, réponses de l'IA). */
        public TextBlock raw(String t) { text = t == null ? "" : t; revalidate(); repaint(); return this; }
        public String getText() { return text; }
        public TextBlock maxWidth(int w) { maxWidth = w; return this; }

        public List<String> lines(int width) {
            FontMetrics fm = getFontMetrics(getFont());
            List<String> out = new ArrayList<>();
            for (String para : text.split("\n", -1)) {
                StringBuilder line = new StringBuilder();
                for (String word : para.split(" ")) {
                    String trial = line.length() == 0 ? word : line + " " + word;
                    if (fm.stringWidth(trial) <= width || line.length() == 0) {
                        line.setLength(0);
                        line.append(trial);
                        // mot plus long que la ligne : coupe dure
                        while (fm.stringWidth(line.toString()) > width && line.length() > 1) {
                            int cut = line.length() - 1;
                            while (cut > 1 && fm.stringWidth(line.substring(0, cut)) > width) cut--;
                            out.add(line.substring(0, cut));
                            line.delete(0, cut);
                        }
                    } else {
                        out.add(line.toString());
                        line.setLength(0);
                        line.append(word);
                    }
                }
                out.add(line.toString());
            }
            return out;
        }

        public int naturalWidth() {
            FontMetrics fm = getFontMetrics(getFont());
            int w = 0;
            for (String l : text.split("\n")) w = Math.max(w, fm.stringWidth(l));
            return w + 1;
        }

        private int lineH() { return Math.round(getFont().getSize2D() * lineHeight); }

        @Override public Dimension getPreferredSize() {
            int w = getWidth() > 0 ? getWidth() : Math.min(maxWidth, naturalWidth());
            return new Dimension(Math.min(naturalWidth(), w), lines(Math.max(20, w)).size() * lineH());
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            g.setFont(getFont());
            g.setColor(getForeground());
            FontMetrics fm = g.getFontMetrics();
            int lh = lineH();
            int y = (lh - fm.getHeight()) / 2 + fm.getAscent();
            for (String l : lines(getWidth())) {
                g.drawString(l, Settings.x(0, fm.stringWidth(l), getWidth()), y); // à droite en arabe
                y += lh;
            }
            g.dispose();
        }
    }

    public static TextBlock paragraph(String text) { return new TextBlock(text, 14, Theme.REGULAR, Theme.SECONDARY); }

    // ------------------------------------------------------------------ surfaces

    /** Carte blanche arrondie avec ombre douce. */
    public static class Card extends JPanel {
        private final int radius;
        /** Marge autour de la carte, pour que l'ombre ne soit jamais rognée. */
        static final int M = 8;
        public Card(LayoutManager lm, int padding) {
            super(lm);
            this.radius = 18;
            setOpaque(false);
            setBorder(new EmptyBorder(padding + M, padding + M, padding + M + 4, padding + M));
        }
        public Card(int padding, int gap) { this(Stack.vertical(gap), padding); }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            int x = M, y = M - 2, w = getWidth() - 2 * M, h = getHeight() - 2 * M - 2;
            Theme.shadow(g, x, y, w, h, radius, 6, 0.10);
            g.setColor(Theme.CARD);
            g.fillRoundRect(x, y, w, h, radius * 2, radius * 2);
            g.dispose();
        }
    }

    /** Contenu de page défilant verticalement qui suit la largeur de la fenêtre. */
    public static class Page extends JPanel implements Scrollable {
        public Page(int gap) {
            super(Stack.vertical(gap));
            setOpaque(false);
            setBorder(new EmptyBorder(28, 36, 36, 36));
        }
        public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 18; }
        public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height - 40; }
        public boolean getScrollableTracksViewportWidth() { return true; }
        public boolean getScrollableTracksViewportHeight() {
            return getParent() instanceof JViewport && getParent().getHeight() > getPreferredSize().height;
        }
    }

    public static JScrollPane scroll(JComponent content) {
        JScrollPane sp = new JScrollPane(content, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(null);
        sp.setViewportBorder(null);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.getVerticalScrollBar().setUI(new ThinScrollBar());
        sp.getVerticalScrollBar().setOpaque(false);
        sp.getVerticalScrollBar().setPreferredSize(new Dimension(10, 0));
        sp.getVerticalScrollBar().setUnitIncrement(18);
        return sp;
    }

    /** Barre de défilement fine et discrète. */
    static class ThinScrollBar extends BasicScrollBarUI {
        @Override protected void paintTrack(Graphics g, JComponent c, Rectangle r) { }
        @Override protected void paintThumb(Graphics g0, JComponent c, Rectangle r) {
            if (r.isEmpty()) return;
            Graphics2D g = Theme.hq(g0);
            g.setColor(Theme.alpha(Theme.OVERLAY, isDragging || isThumbRollover() ? 0.35 : 0.2));
            g.fillRoundRect(r.x + 2, r.y + 2, r.width - 4, r.height - 4, 8, 8);
            g.dispose();
        }
        @Override protected JButton createDecreaseButton(int o) { return zero(); }
        @Override protected JButton createIncreaseButton(int o) { return zero(); }
        private static JButton zero() {
            JButton b = new JButton();
            b.setPreferredSize(new Dimension(0, 0));
            return b;
        }
    }

    /** Pastille ronde colorée contenant une icône. */
    public static class IconBadge extends JComponent {
        private Icons icon;
        private Color tint;
        private final int size;
        public IconBadge(Icons icon, Color tint, int size) {
            this.icon = icon; this.tint = tint; this.size = size;
            setPreferredSize(new Dimension(size, size));
        }
        public void set(Icons icon, Color tint) { this.icon = icon; this.tint = tint; repaint(); }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            g.setColor(Theme.alpha(tint, 0.14));
            g.fillOval(0, 0, size, size);
            double s = size * 0.52;
            icon.paint(g, (size - s) / 2, (size - s) / 2, s, tint);
            g.dispose();
        }
    }

    /** Ligne "libellé ……… valeur" pour les fiches d'information. */
    public static JComponent infoRow(String key, String value) {
        JLabel k = label(key, 14, Theme.REGULAR, Theme.SECONDARY);
        JLabel v = label(value, 14, Theme.MEDIUM, Theme.LABEL);
        JPanel row = Stack.h(12, k, Stack.spacer(), v);
        row.setBorder(new EmptyBorder(10, 0, 10, 0));
        return row;
    }

    public static JComponent separator() {
        JComponent s = new JComponent() {
            @Override protected void paintComponent(Graphics g) {
                g.setColor(Theme.SEPARATOR);
                g.fillRect(0, 0, getWidth(), 1);
            }
        };
        s.setPreferredSize(new Dimension(1, 1));
        return s;
    }

    /** Liste verticale séparée par des filets. */
    public static JPanel separated(List<? extends JComponent> rows) {
        JPanel p = Stack.v(0);
        for (int i = 0; i < rows.size(); i++) {
            if (i > 0) p.add(separator());
            p.add(rows.get(i));
        }
        return p;
    }

    /** État vide : icône + message centrés. */
    public static JComponent empty(Icons icon, String text) {
        String message = I18n.tr(text);
        JComponent c = new JComponent() {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = Theme.hq(g0);
                int s = 34;
                icon.paint(g, (getWidth() - s) / 2.0, 18, s, Theme.TERTIARY);
                g.setFont(Theme.font(14, Theme.REGULAR));
                g.setColor(Theme.SECONDARY);
                FontMetrics fm = g.getFontMetrics();
                g.drawString(message, (getWidth() - fm.stringWidth(message)) / 2, 18 + s + 26);
                g.dispose();
            }
        };
        c.setPreferredSize(new Dimension(200, 110));
        return c;
    }

    // ------------------------------------------------------------------ appels serveur asynchrones

    /**
     * Exécute un appel distant hors du thread Swing (l'interface reste fluide),
     * puis rappelle ok / err sur le thread Swing avec un message lisible.
     */
    // [RMI] Un appel RMI est bloquant (réseau) : on l'exécute en arrière-plan (SwingWorker)
    //       pour ne pas figer la fenêtre, puis on met à jour l'interface sur le thread Swing.
    public static <T> void async(Callable<T> task, Consumer<T> ok, Consumer<String> err) {
        new SwingWorker<T, Void>() {
            @Override protected T doInBackground() throws Exception { return task.call(); }
            @Override protected void done() {
                try {
                    ok.accept(get());
                } catch (ExecutionException e) {
                    if (err != null) err.accept(message(e.getCause()));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    public static String message(Throwable t) {
        // [RMI] BankException = refus métier ; RemoteException = problème réseau (serveur arrêté, coupure).
        //       Après une erreur réseau, on oublie le stub pour refaire un lookup au prochain appel.
        if (t instanceof BankException) return t.getMessage();
        if (t instanceof RemoteException || t instanceof java.rmi.NotBoundException) com.ebanking.common.Connection.reset();
        if (t instanceof java.rmi.ConnectException || t instanceof java.rmi.ConnectIOException
                || t instanceof java.rmi.NotBoundException)
            return "Serveur injoignable. Vérifiez qu'il est démarré.";
        if (t instanceof RemoteException) return "Erreur de communication avec le serveur.";
        return t == null ? "Erreur inconnue." : String.valueOf(t.getMessage());
    }
}
