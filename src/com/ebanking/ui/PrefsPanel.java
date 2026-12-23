package com.ebanking.ui;

import com.ebanking.common.I18n;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * Réglages de l'interface : langue, apparence et couleur d'accent.
 * Après un changement, {@code rebuild} reconstruit l'interface de l'application (sans déconnexion).
 */
public final class PrefsPanel {
    private PrefsPanel() {}

    private static final I18n.Lang[] LANGS = I18n.Lang.values();
    private static final Settings.Appearance[] MODES = Settings.Appearance.values();

    /** Contenu complet : à placer dans une carte de la page Profil ou dans une feuille. */
    public static JComponent full(Runnable rebuild) {
        String[] langNames = new String[LANGS.length];
        for (int i = 0; i < LANGS.length; i++) langNames[i] = LANGS[i].nativeName;
        Segmented lang = new NoTranslate(Settings.lang().ordinal(), langNames);
        String[] modeNames = new String[MODES.length];
        for (int i = 0; i < MODES.length; i++) modeNames[i] = MODES[i].label;
        Segmented mode = new Segmented(Settings.appearance().ordinal(), modeNames);
        Swatches accent = new Swatches(Settings.accent());

        Runnable apply = () -> later(() -> {
            Settings.set(LANGS[lang.getSelected()], MODES[mode.getSelected()], accent.selected);
            rebuild.run();
        });
        lang.onChange(i -> apply.run());
        mode.onChange(i -> apply.run());
        accent.onChange = apply;

        return Stack.v(14,
                row(Icons.GLOBE, "Langue", lang),
                row(Settings.isDark() ? Icons.MOON : Icons.SUN, "Apparence", mode),
                row(Icons.STAR, "Couleur d'accent", accent),
                UI.caption("Vos choix sont enregistrés sur cet ordinateur et s'appliquent aussi à l'espace banquier."));
    }

    /** Version compacte pour les écrans de connexion : langue + bouton clair / sombre. */
    public static JComponent quick(Runnable rebuild) {
        Segmented lang = new NoTranslate(Settings.lang().ordinal(), "FR", "EN", "ع");
        lang.setPreferredSize(new Dimension(150, 32));
        boolean dark = Settings.isDark();
        Button mode = new Button(null, dark ? Icons.SUN : Icons.MOON, Button.Style.GHOST, true);
        mode.setToolTipText(dark ? "Thème clair" : "Thème sombre");
        lang.onChange(i -> later(() -> {
            Settings.set(LANGS[i], Settings.appearance(), Settings.accent());
            rebuild.run();
        }));
        mode.onClick(() -> {
            Settings.set(Settings.lang(), dark ? Settings.Appearance.LIGHT : Settings.Appearance.DARK, Settings.accent());
            rebuild.run();
        });
        return Stack.h(6, lang, mode);
    }

    /** Laisse l'animation du contrôle se terminer avant de reconstruire l'interface. */
    private static void later(Runnable r) {
        Timer t = new Timer(200, e -> r.run());
        t.setRepeats(false);
        t.start();
    }

    private static JComponent row(Icons icon, String title, JComponent control) {
        JPanel left = Stack.h(10, new UI.IconBadge(icon, Theme.ACCENT, 30), UI.label(title, 14, Theme.MEDIUM, Theme.LABEL));
        JPanel r = Stack.h(12, left, Stack.spacer(), control);
        return r;
    }

    /** Contrôle segmenté dont les options s'affichent telles quelles (noms des langues). */
    private static class NoTranslate extends Segmented {
        NoTranslate(int selected, String... options) { super(selected, true, options); }
    }

    /** Pastilles de couleur d'accent. */
    private static class Swatches extends JComponent {
        private static final Theme.Accent[] ALL = Theme.Accent.values();
        private static final int D = 26, GAP = 10;
        Theme.Accent selected;
        Runnable onChange = () -> { };
        private int hover = -1;

        Swatches(Theme.Accent current) {
            selected = current;
            setPreferredSize(new Dimension(ALL.length * (D + GAP) - GAP + 8, D + 8));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            MouseAdapter m = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    int i = at(e.getX());
                    if (i >= 0 && ALL[i] != selected) { selected = ALL[i]; repaint(); onChange.run(); }
                }
                @Override public void mouseMoved(MouseEvent e) {
                    int i = at(e.getX());
                    if (i != hover) {
                        hover = i;
                        setToolTipText(i < 0 ? null : ALL[i].label);
                        repaint();
                    }
                }
                @Override public void mouseExited(MouseEvent e) { hover = -1; repaint(); }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
        }

        private int left(int i) {
            int x = 4 + i * (D + GAP);
            return I18n.rtl() ? getWidth() - x - D : x;
        }

        private int at(int x) {
            for (int i = 0; i < ALL.length; i++) if (x >= left(i) - GAP / 2 && x < left(i) + D + GAP / 2) return i;
            return -1;
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            for (int i = 0; i < ALL.length; i++) {
                int x = left(i), y = 4;
                Color c = ALL[i].color(Theme.dark);
                if (ALL[i] == selected) {
                    g.setColor(c);
                    g.setStroke(new BasicStroke(2f));
                    g.drawOval(x - 3, y - 3, D + 5, D + 5);
                }
                g.setColor(i == hover ? Theme.mix(c, Theme.OVERLAY, 0.15) : c);
                g.fillOval(x, y, D, D);
                if (ALL[i] == selected) Icons.CHECK.paint(g, x + 5, y + 5, D - 10, Color.WHITE);
            }
            g.dispose();
        }
    }
}
