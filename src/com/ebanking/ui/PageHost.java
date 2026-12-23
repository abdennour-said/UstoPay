package com.ebanking.ui;

import javax.swing.*;
import java.awt.*;

/**
 * Conteneur qui change de page : la nouvelle page apparaît tout de suite et se révèle par un
 * fondu depuis le fond, avec un léger glissement dans la direction de navigation.
 *
 * La page est dessinée en direct à chaque image (pas de capture en image au moment du clic) :
 * le clic répond immédiatement, et les données chargées pendant l'animation s'affichent sans saut.
 */
public class PageHost extends JPanel {

    private JComponent current;
    private int direction = 1;
    private final Spring progress = new Spring(1, 0.22, 1.0, this::repaint).onSettle(this::repaint);

    public PageHost() {
        super(new BorderLayout());
        setOpaque(false);
    }

    public JComponent current() { return current; }

    /** @param direction 1 = vers le bas de la liste (contenu monte), -1 = vers le haut, 0 = fondu seul */
    public void show(JComponent page, int direction) {
        if (page == current) return;
        boolean animate = current != null && isShowing() && getWidth() > 0 && !Spring.REDUCED_MOTION;

        removeAll();
        add(page, BorderLayout.CENTER);
        current = page;
        validate();
        repaint();

        if (!animate) return;
        this.direction = direction;
        progress.velocity = 0;
        progress.value = 0;
        progress.setTarget(1);
    }

    private boolean animating() { return progress.value < 0.995; }

    /**
     * Pendant l'animation, tout repaint d'un composant de la page passe par paint() ci-dessous
     * (sinon un champ ou une liste qui se met à jour s'afficherait sans le fondu).
     */
    @Override protected boolean isPaintingOrigin() { return animating(); }

    @Override public void paint(Graphics g0) {
        if (!animating()) { super.paint(g0); return; }
        double p = Math.max(0, Math.min(1, progress.value));
        int w = getWidth(), h = getHeight();

        Graphics2D g = (Graphics2D) g0.create();
        g.translate(0, Math.round(14 * direction * (1 - p)));
        super.paint(g);
        g.dispose();

        // Voile de la couleur du fond, de plus en plus transparent : la page « apparaît ».
        Graphics2D o = (Graphics2D) g0.create();
        o.setColor(Theme.alpha(Theme.BG, 1 - p));
        o.fillRect(0, 0, w, h);
        o.dispose();
    }
}
