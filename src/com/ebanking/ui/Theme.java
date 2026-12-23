package com.ebanking.ui;

import javax.swing.*;
import java.awt.*;
import java.awt.font.TextAttribute;
import java.util.HashMap;
import java.util.Map;

/** Couleurs, typographie et réglages de rendu communs (palette inspirée d'iOS / macOS). */
public final class Theme {
    private Theme() {}

    // ---- Couleurs (réaffectées par apply() : thème clair / sombre et couleur d'accent)
    public static Color BG, SIDEBAR, CARD, FILL, FILL_STRONG, SEPARATOR, LABEL, SECONDARY, TERTIARY;
    public static Color ACCENT, ACCENT_PRESSED, INDIGO, GREEN, GREEN_TEXT, RED, RED_TEXT, ORANGE, ORANGE_TEXT;
    /** Pastille de sélection (barre latérale, contrôle segmenté). */
    public static Color THUMB;
    /** Fond d'un champ hors carte, et d'un champ actif. */
    public static Color FIELD;
    /** Voile de survol / d'appui, et filet discret. */
    public static Color OVERLAY, HAIRLINE;
    /** Fond des notifications éphémères, des bulles reçues, piste du contrôle segmenté. */
    public static Color TOAST, BUBBLE, TRACK;
    /** Dégradé des cartes « bancaires » (accueil, connexion). */
    public static Color GRADIENT_A, GRADIENT_B;
    public static boolean dark;

    /** Couleurs d'accent proposées : nom, variante claire, variante sombre. */
    public enum Accent {
        BLUE("Bleu", 0x007AFF, 0x0A84FF),
        NAVY("Marine USTOMB", 0x1D4FA8, 0x5B8CFF),
        INDIGO("Indigo", 0x5856D6, 0x7D7AFF),
        GREEN("Vert", 0x1F8A3E, 0x30D158),
        PINK("Rose", 0xD3164C, 0xFF4F7B);
        public final String label;
        public final int light, darkRgb;
        Accent(String label, int light, int darkRgb) { this.label = label; this.light = light; this.darkRgb = darkRgb; }
        public Color color(boolean dark) { return new Color(dark ? darkRgb : light); }
    }

    static { apply(false, Accent.BLUE); }

    /** Applique une palette. Les composants créés ensuite l'utilisent ; l'application reconstruit son interface. */
    public static void apply(boolean darkMode, Accent accent) {
        dark = darkMode;
        if (!darkMode) {
            BG = new Color(0xF2F2F7);
            SIDEBAR = new Color(0xEBEBF0);
            CARD = Color.WHITE;
            FILL = new Color(0xF2F2F7);
            FILL_STRONG = new Color(0xE5E5EA);
            SEPARATOR = new Color(0xE5E5EA);
            LABEL = new Color(0x1C1C1E);
            SECONDARY = new Color(0x6C6C70);   // contraste ≥ 4.5:1 sur blanc
            TERTIARY = new Color(0x8E8E93);
            INDIGO = new Color(0x5856D6);
            GREEN = new Color(0x34C759);
            GREEN_TEXT = new Color(0x248A3D);
            RED = new Color(0xFF3B30);
            RED_TEXT = new Color(0xD70015);
            ORANGE = new Color(0xFF9500);
            ORANGE_TEXT = new Color(0xC93400);
            THUMB = Color.WHITE;
            FIELD = Color.WHITE;
            OVERLAY = Color.BLACK;
            HAIRLINE = new Color(0, 0, 0, 24);
            TOAST = new Color(0x1C1C1E);
            BUBBLE = new Color(0xE9E9EB);
            TRACK = new Color(0x76, 0x76, 0x80, 30);
        } else {
            BG = new Color(0x161618);
            SIDEBAR = new Color(0x202022);
            CARD = new Color(0x2A2A2D);
            FILL = new Color(0x38383B);
            FILL_STRONG = new Color(0x48484A);
            SEPARATOR = new Color(0x3A3A3C);
            LABEL = new Color(0xF2F2F7);
            SECONDARY = new Color(0xAEAEB2);   // contraste ≥ 4.5:1 sur les cartes sombres
            TERTIARY = new Color(0x8E8E93);
            INDIGO = new Color(0x7D7AFF);
            GREEN = new Color(0x30D158);
            GREEN_TEXT = new Color(0x32D74B);
            RED = new Color(0xFF453A);
            RED_TEXT = new Color(0xFF6961);
            ORANGE = new Color(0xFF9F0A);
            ORANGE_TEXT = new Color(0xFFB340);
            THUMB = new Color(0x5A5A5E);
            FIELD = new Color(0x38383B);
            OVERLAY = Color.WHITE;
            HAIRLINE = new Color(255, 255, 255, 26);
            TOAST = new Color(0x3A3A3C);
            BUBBLE = new Color(0x3A3A3C);
            TRACK = new Color(0x76, 0x76, 0x80, 70);
        }
        ACCENT = accent.color(darkMode);
        ACCENT_PRESSED = mix(ACCENT, Color.BLACK, 0.18);
        GRADIENT_A = darkMode ? mix(ACCENT, Color.BLACK, 0.15) : ACCENT;
        GRADIENT_B = mix(ACCENT, darkMode ? new Color(0x2C1F7A) : new Color(0x4B2FC8), 0.6);
        if (installed) installDefaults();
    }

    private static boolean installed;

    private static void installDefaults() {
        installed = true;
        UIManager.put("ToolTip.font", font(12, REGULAR));
        UIManager.put("ToolTip.background", dark ? new Color(0x3A3A3C) : new Color(0xFFFFFF));
        UIManager.put("ToolTip.foreground", LABEL);
        UIManager.put("TextField.selectionBackground", alpha(ACCENT, 0.3));
        UIManager.put("PasswordField.selectionBackground", alpha(ACCENT, 0.3));
        UIManager.put("TextArea.selectionBackground", alpha(ACCENT, 0.3));
        UIManager.put("ToolTipUI", TipUI.class.getName());
    }

    public static Color alpha(Color c, double a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) Math.round(Math.max(0, Math.min(1, a)) * 255));
    }

    public static Color mix(Color a, Color b, double t) {
        t = Math.max(0, Math.min(1, t));
        return new Color(
                (int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t),
                (int) Math.round(a.getAlpha() + (b.getAlpha() - a.getAlpha()) * t));
    }

    // ---- Typographie : police système, interlettrage dépendant de la taille

    public static final int REGULAR = 0, MEDIUM = 1, SEMIBOLD = 2, BOLD = 3;

    private static String family;
    private static boolean familyArabic;
    private static final Map<String, Font> cache = new HashMap<>();

    /**
     * Police arabe fournie avec l'application (IBM Plex Sans Arabic, licence SIL OFL) :
     * même rendu sur macOS, Windows et Linux, avec ses quatre graisses.
     */
    private static Font[] plex;
    private static boolean plexTried;

    private static Font[] plex() {
        if (plexTried) return plex;
        plexTried = true;
        String[] w = {"Regular", "Medium", "SemiBold", "Bold"};
        Font[] fonts = new Font[w.length];
        try {
            for (int i = 0; i < w.length; i++) {
                try (java.io.InputStream in = Theme.class.getResourceAsStream("fonts/IBMPlexSansArabic-" + w[i] + ".ttf")) {
                    if (in == null) return null;
                    fonts[i] = Font.createFont(Font.TRUETYPE_FONT, in);
                    GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(fonts[i]);
                }
            }
            plex = fonts;
        } catch (Exception e) {
            plex = null; // police absente : on se rabat sur une police arabe du système
        }
        return plex;
    }

    /** Police système ; en arabe, une police qui contient l'alphabet arabe. */
    private static String family() {
        boolean ar = com.ebanking.common.I18n.lang() == com.ebanking.common.I18n.Lang.AR;
        if (family != null && ar == familyArabic) return family;
        if (ar && plex() != null) {
            family = plex[0].getFamily();
            familyArabic = true;
            cache.clear();
            return family;
        }
        String[] wanted = ar
                ? new String[] {"SF Arabic", "Geeza Pro", "Segoe UI", "Noto Sans Arabic", "Noto Naskh Arabic", "Tahoma", "DejaVu Sans"}
                : new String[] {".AppleSystemUIFont", "SF Pro Text", "Segoe UI Variable Text", "Segoe UI",
                        "Inter", "Helvetica Neue", "Cantarell", "Ubuntu", "Noto Sans", "DejaVu Sans"};
        java.util.Set<String> available = new java.util.HashSet<>(java.util.Arrays.asList(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        family = Font.SANS_SERIF;
        for (String w : wanted) if (available.contains(w)) { family = w; break; }
        familyArabic = ar;
        cache.clear();
        return family;
    }

    /** Grands titres : interlettrage négatif ; petits textes : légèrement positif. */
    private static float tracking(float size) {
        if (familyArabic) return 0f; // l'interlettrage séparerait les lettres liées de l'arabe
        if (size >= 28) return -0.022f;
        if (size >= 20) return -0.012f;
        if (size >= 15) return -0.004f;
        if (size <= 12) return 0.008f;
        return 0f;
    }

    public static Font font(float size, int weight) {
        String fam = family();
        String key = size + ":" + weight;
        Font f = cache.get(key);
        if (f == null && familyArabic && plex != null) {
            Map<TextAttribute, Object> attrs = new HashMap<>();
            attrs.put(TextAttribute.SIZE, size);
            f = plex[Math.max(REGULAR, Math.min(BOLD, weight))].deriveFont(attrs);
            cache.put(key, f);
        }
        if (f == null) {
            Map<TextAttribute, Object> attrs = new HashMap<>();
            attrs.put(TextAttribute.FAMILY, fam);
            attrs.put(TextAttribute.SIZE, size);
            attrs.put(TextAttribute.TRACKING, tracking(size));
            f = Font.getFont(attrs);
            // Java n'expose en pratique que régulier / gras pour les polices système :
            // semi-gras et gras utilisent la graisse grasse de la police.
            if (weight >= SEMIBOLD) f = f.deriveFont(Font.BOLD);
            cache.put(key, f);
        }
        return f;
    }

    // ---- Rendu

    public static Graphics2D hq(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        return g2;
    }

    /** Ombre douce : plusieurs contours translucides qui s'élargissent. Plus la surface est grande, plus l'ombre est profonde. */
    public static void shadow(Graphics2D g, int x, int y, int w, int h, int radius, int depth, double strength) {
        if (depth <= 0) return;
        java.awt.geom.AffineTransform tx = g.getTransform();
        int half = (radius + 1) / 2 + 2;            // fin de l'arrondi + marge d'anticrénelage
        int b = 2 * half + 1;                       // taille minimale de la forme du modèle
        boolean simple = (tx.getType() & (java.awt.geom.AffineTransform.TYPE_GENERAL_ROTATION
                | java.awt.geom.AffineTransform.TYPE_QUADRANT_ROTATION | java.awt.geom.AffineTransform.TYPE_GENERAL_TRANSFORM)) == 0;
        if (!simple || w < b || h < b) { shadowLayers(g, x, y, w, h, radius, depth, strength); return; }

        // Ombre « 9 tranches » : dessinée une seule fois dans une petite image, puis étirée.
        // Les coins sont recopiés tels quels, les bords et le centre sont étirés (ils sont uniformes).
        double sc = Math.abs(tx.getScaleX());
        int off = depth / 3;
        int L = depth + half, T = depth - off + half, B = depth + off + half; // tailles des coins (px logiques)
        java.awt.image.BufferedImage img = shadowImage(g, radius, depth, strength, sc, b);
        int[] dx = {x - depth, x - depth + L, x + w + depth - L, x + w + depth};
        int[] dy = {y - depth + off, y - depth + off + T, y + h + depth + off - B, y + h + depth + off};
        int[] sx = {0, (int) Math.round(L * sc), (int) Math.round((L + 1) * sc), img.getWidth()};
        int[] sy = {0, (int) Math.round(T * sc), (int) Math.round((T + 1) * sc), img.getHeight()};
        for (int r = 0; r < 3; r++)
            for (int c = 0; c < 3; c++)
                g.drawImage(img, dx[c], dy[r], dx[c + 1], dy[r + 1], sx[c], sy[r], sx[c + 1], sy[r + 1], null);
    }

    /** Ombre douce : plusieurs contours translucides qui s'élargissent (dessin direct, coûteux). */
    private static void shadowLayers(Graphics2D g, int x, int y, int w, int h, int radius, int depth, double strength) {
        for (int i = depth; i >= 1; i--) {
            double t = 1 - (double) i / (depth + 1);
            g.setColor(new Color(0, 0, 0, (int) Math.max(1, Math.round(strength * 255 * t * t / depth))));
            g.fillRoundRect(x - i, y - i + depth / 3, w + 2 * i, h + 2 * i, radius + 2 * i, radius + 2 * i);
        }
    }

    private static final Map<String, java.awt.image.BufferedImage> SHADOWS = new java.util.LinkedHashMap<String, java.awt.image.BufferedImage>(32, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, java.awt.image.BufferedImage> e) { return size() > 48; }
    };

    /** Modèle d'ombre (forme b×b), à la résolution de l'écran, mis en cache par style. */
    private static synchronized java.awt.image.BufferedImage shadowImage(Graphics2D g, int radius, int depth, double strength, double sc, int b) {
        String key = radius + "/" + depth + "/" + strength + "/" + sc;
        java.awt.image.BufferedImage img = SHADOWS.get(key);
        if (img != null) return img;
        int size = b + 2 * depth;
        int px = (int) Math.round(size * sc);
        GraphicsConfiguration gc = g.getDeviceConfiguration();
        img = gc != null ? gc.createCompatibleImage(px, px, Transparency.TRANSLUCENT)
                : new java.awt.image.BufferedImage(px, px, java.awt.image.BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D ig = img.createGraphics();
        ig.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        ig.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        ig.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        ig.scale(px / (double) size, px / (double) size);
        shadowLayers(ig, depth, depth - depth / 3, b, b, radius, depth, strength);
        ig.dispose();
        SHADOWS.put(key, img);
        return img;
    }

    public static boolean isMac() { return System.getProperty("os.name", "").toLowerCase().contains("mac"); }

    /** À appeler avant de créer la moindre fenêtre. */
    public static void install(String appName) {
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
        Settings.load(); // langue et thème enregistrés
        if (isMac()) {
            System.setProperty("apple.awt.application.name", appName);
            System.setProperty("apple.awt.application.appearance", dark ? "NSAppearanceNameDarkAqua" : "NSAppearanceNameAqua");
        }
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) { }
        installDefaults();
        ToolTipManager.sharedInstance().setInitialDelay(400);
        Settings.installOrientationHook();
    }

    /** Barre de titre transparente sur macOS : le contenu passe sous les boutons de fenêtre. */
    public static int prepareFrame(JFrame f) {
        Brand.apply(f);
        style(f);
        if (isMac()) {
            f.getRootPane().putClientProperty("apple.awt.fullWindowContent", true);
            f.getRootPane().putClientProperty("apple.awt.transparentTitleBar", true);
            f.getRootPane().putClientProperty("apple.awt.windowTitleVisible", false);
            return 28; // hauteur à réserver pour les boutons de fenêtre
        }
        return 0;
    }

    /** Applique le thème et le sens de lecture à une fenêtre (à rappeler après un changement de réglages). */
    public static void style(JFrame f) {
        f.getRootPane().putClientProperty("apple.awt.windowAppearance", dark ? "NSAppearanceNameDarkAqua" : "NSAppearanceNameAqua");
        f.getContentPane().setBackground(BG);
        f.getRootPane().setBackground(BG);
        f.applyComponentOrientation(Settings.orientation());
    }
}
