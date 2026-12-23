package com.ebanking.ui;

import com.ebanking.common.I18n;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ContainerEvent;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;
import java.util.prefs.Preferences;

/**
 * Réglages de l'utilisateur : langue, apparence (claire / sombre / système) et couleur d'accent.
 * Enregistrés dans les préférences Java de l'utilisateur (communs au client, au banquier et au serveur).
 */
public final class Settings {
    private Settings() {}

    public enum Appearance {
        LIGHT("Clair"), DARK("Sombre"), SYSTEM("Automatique");
        public final String label;
        Appearance(String label) { this.label = label; }
    }

    private static final Preferences PREFS = Preferences.userRoot().node("ustopay");

    private static I18n.Lang lang = I18n.Lang.FR;
    private static Appearance appearance = Appearance.LIGHT;
    private static Theme.Accent accent = Theme.Accent.BLUE;
    private static Boolean systemDark;

    public static I18n.Lang lang() { return lang; }
    public static Appearance appearance() { return appearance; }
    public static Theme.Accent accent() { return accent; }

    /** Lit les réglages enregistrés (les options -Dlang=en, -Dtheme=dark les remplacent, pratique pour les tests). */
    static void load() {
        lang = I18n.Lang.of(System.getProperty("lang", PREFS.get("lang", "fr")));
        appearance = parse(Appearance.class, System.getProperty("theme", PREFS.get("appearance", "LIGHT")), Appearance.LIGHT);
        accent = parse(Theme.Accent.class, System.getProperty("accent", PREFS.get("accent", "BLUE")), Theme.Accent.BLUE);
        applyNow();
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String name, E def) {
        try { return Enum.valueOf(type, name.toUpperCase()); } catch (Exception e) { return def; }
    }

    /** Modifie et enregistre les réglages, puis applique la langue et la palette. */
    public static void set(I18n.Lang l, Appearance a, Theme.Accent c) {
        lang = l;
        appearance = a;
        accent = c;
        PREFS.put("lang", l.code);
        PREFS.put("appearance", a.name());
        PREFS.put("accent", c.name());
        try { PREFS.flush(); } catch (Exception ignored) { }
        applyNow();
    }

    private static void applyNow() {
        I18n.set(lang);
        JComponent.setDefaultLocale(I18n.locale());
        Theme.apply(isDark(), accent);
    }

    public static boolean isDark() {
        if (appearance == Appearance.DARK) return true;
        if (appearance == Appearance.LIGHT) return false;
        if (systemDark == null) systemDark = detectSystemDark();
        return systemDark;
    }

    /** Lit le réglage d'apparence du système (macOS, Windows). */
    private static boolean detectSystemDark() {
        String os = System.getProperty("os.name", "").toLowerCase();
        try {
            if (os.contains("mac")) return run("defaults", "read", "-g", "AppleInterfaceStyle").trim().equalsIgnoreCase("Dark");
            if (os.contains("win")) return run("reg", "query", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
                    "/v", "AppsUseLightTheme").contains("0x0");
        } catch (Exception ignored) { }
        return false;
    }

    private static String run(String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        StringBuilder b = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String line;
            while ((line = r.readLine()) != null) b.append(line).append('\n');
        }
        p.waitFor(2, TimeUnit.SECONDS);
        return b.toString();
    }

    // ------------------------------------------------------------------ sens de lecture

    public static ComponentOrientation orientation() {
        return I18n.rtl() ? ComponentOrientation.RIGHT_TO_LEFT : ComponentOrientation.LEFT_TO_RIGHT;
    }

    private static boolean hooked;

    /**
     * Chaque composant ajouté à l'interface prend le sens de lecture de la langue (de droite à gauche en arabe) :
     * alignement des textes, champs de saisie, mises en page standard.
     */
    static void installOrientationHook() {
        if (hooked) return;
        hooked = true;
        Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
            if (e.getID() != ContainerEvent.COMPONENT_ADDED) return;
            Component child = ((ContainerEvent) e).getChild();
            ComponentOrientation o = orientation();
            if (!child.getComponentOrientation().equals(o) || child instanceof Container) child.applyComponentOrientation(o);
        }, AWTEvent.CONTAINER_EVENT_MASK);
    }

    /** x en tenant compte du sens de lecture : en arabe, la position est symétrique dans la largeur disponible. */
    public static int x(int x, int width, int containerWidth) {
        return I18n.rtl() ? containerWidth - x - width : x;
    }

    public static double x(double x, double width, double containerWidth) {
        return I18n.rtl() ? containerWidth - x - width : x;
    }

    /** Raccourci pour reconstruire une fenêtre après un changement de réglages. */
    public static void restyle(JFrame f) { Theme.style(f); SwingUtilities.updateComponentTreeUI(f); }
}
