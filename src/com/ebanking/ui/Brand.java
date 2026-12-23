package com.ebanking.ui;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Logo UstoPay (sceau USTOMB) : icône de fenêtre et du Dock, et dessin net à toute taille. */
public final class Brand {
    private Brand() {}

    public static final String NAME = "UstoPay";
    private static final int[] SIZES = {512, 256, 128, 64, 32};
    private static final Map<Integer, BufferedImage> FILES = new HashMap<>();
    private static final Map<Integer, BufferedImage> SCALED = new HashMap<>();

    private static synchronized BufferedImage file(int size) {
        return FILES.computeIfAbsent(size, s -> {
            try (InputStream in = Brand.class.getResourceAsStream("brand/seal_" + s + ".png")) {
                return in == null ? null : ImageIO.read(in);
            } catch (Exception e) {
                return null;
            }
        });
    }

    /** Images pour {@link Window#setIconImages}. */
    public static List<Image> icons() {
        List<Image> l = new ArrayList<>();
        for (int s : SIZES) { Image i = file(s); if (i != null) l.add(i); }
        return l;
    }

    /** Icône de la fenêtre et, sur macOS, du Dock. */
    public static void apply(Window w) {
        List<Image> icons = icons();
        if (icons.isEmpty()) return;
        w.setIconImages(icons);
        try {
            if (Taskbar.isTaskbarSupported() && Taskbar.getTaskbar().isSupported(Taskbar.Feature.ICON_IMAGE))
                Taskbar.getTaskbar().setIconImage(icons.get(0));
        } catch (Exception ignored) { }
    }

    /** Version réduite en plusieurs étapes (bien plus nette qu'une seule mise à l'échelle). */
    private static synchronized BufferedImage scaled(int px) {
        return SCALED.computeIfAbsent(px, p -> {
            int base = SIZES[0];
            for (int s : SIZES) if (s >= p) base = s;
            BufferedImage cur = file(base);
            if (cur == null) return null;
            int w = cur.getWidth();
            while (w / 2 >= p) {
                w /= 2;
                cur = draw(cur, w);
            }
            return w == p ? cur : draw(cur, p);
        });
    }

    private static BufferedImage draw(BufferedImage src, int size) {
        BufferedImage n = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = n.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 0, 0, size, size, null);
        g.dispose();
        return n;
    }

    /** Dessine le sceau dans un carré de {@code size} points (tient compte des écrans Retina). */
    public static boolean paint(Graphics2D g, int x, int y, int size) {
        AffineTransform t = g.getTransform();
        int px = (int) Math.ceil(size * Math.max(1, t.getScaleX()));
        BufferedImage img = scaled(px);
        if (img == null) return false;
        Graphics2D c = (Graphics2D) g.create();
        c.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        c.drawImage(img, x, y, size, size, null);
        c.dispose();
        return true;
    }

    /** Composant affichant le logo. */
    public static JComponent logo(int size) {
        JComponent c = new JComponent() {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = Theme.hq(g0);
                Brand.paint(g, 0, 0, size);
                g.dispose();
            }
        };
        Dimension d = new Dimension(size, size);
        c.setPreferredSize(d);
        c.setMinimumSize(d);
        c.setMaximumSize(d);
        return c;
    }
}
