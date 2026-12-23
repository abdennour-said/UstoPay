package com.ebanking.ui;

import javax.swing.Timer;
import java.util.ArrayList;
import java.util.List;

/**
 * Ressort physique paramétré comme chez Apple : "response" (secondes, ≈ rapidité)
 * et "damping" (1.0 = amorti critique sans rebond, &lt; 1 = rebond).
 *
 * Un ressort part toujours de sa valeur et de sa vitesse actuelles : changer la cible
 * en plein mouvement redirige l'animation sans saut (interruptible), en conservant la vitesse.
 */
public final class Spring {

    /** Désactive les animations (-Debanking.reducedMotion=true). */
    public static final boolean REDUCED_MOTION = Boolean.getBoolean("ebanking.reducedMotion");

    public double value, velocity, target;
    private final double response, damping;
    private final Runnable onUpdate;
    private Runnable onSettle;

    public Spring(double initial, double response, double damping, Runnable onUpdate) {
        this.value = this.target = initial;
        this.response = response;
        this.damping = damping;
        this.onUpdate = onUpdate;
    }

    /** Défaut UI : amorti critique, 0,35 s. */
    public static Spring ui(double initial, Runnable onUpdate) { return new Spring(initial, 0.35, 1.0, onUpdate); }

    public Spring onSettle(Runnable r) { this.onSettle = r; return this; }

    public void setTarget(double t) {
        target = t;
        if (REDUCED_MOTION) { snap(t); return; }
        Animator.add(this);
    }

    /** Cible + vitesse initiale (transmission de la vitesse du geste). */
    public void setTarget(double t, double initialVelocity) {
        velocity = initialVelocity;
        setTarget(t);
    }

    public void snap(double v) {
        Animator.remove(this);
        value = target = v;
        velocity = 0;
        onUpdate.run();
        if (onSettle != null) onSettle.run();
    }

    public boolean isMoving() { return Animator.contains(this); }

    /** Intègre le ressort ; renvoie false quand il est au repos. */
    boolean step(double dt) {
        double k = Math.pow(2 * Math.PI / response, 2);
        double c = 4 * Math.PI * damping / response;
        int n = Math.max(1, (int) Math.ceil(dt / (1.0 / 480)));
        double h = dt / n;
        for (int i = 0; i < n; i++) {
            double a = -k * (value - target) - c * velocity;
            velocity += a * h;
            value += velocity * h;
        }
        double scale = Math.max(1e-3, Math.abs(target) * 1e-4);
        if (Math.abs(velocity) < scale * 10 && Math.abs(value - target) < scale) {
            value = target;
            velocity = 0;
            onUpdate.run();
            if (onSettle != null) onSettle.run();
            return false;
        }
        onUpdate.run();
        return true;
    }

    /** Horloge unique (≈ 120 Hz) qui fait avancer tous les ressorts actifs sur le thread Swing. */
    static final class Animator {
        private static final List<Spring> active = new ArrayList<>();
        private static long last;
        private static final Timer timer = new Timer(8, e -> tick());

        static void add(Spring s) {
            if (!active.contains(s)) active.add(s);
            if (!timer.isRunning()) { last = System.nanoTime(); timer.start(); }
        }

        static void remove(Spring s) { active.remove(s); }

        static boolean contains(Spring s) { return active.contains(s); }

        private static void tick() {
            long now = System.nanoTime();
            double dt = Math.min((now - last) / 1e9, 1.0 / 30);
            last = now;
            for (Spring s : new ArrayList<>(active)) {
                if (!active.contains(s)) continue;
                // un callback peut avoir relancé le ressort vers une nouvelle cible : on le garde alors actif
                if (!s.step(dt) && s.value == s.target) active.remove(s);
            }
            if (active.isEmpty()) timer.stop();
        }
    }
}
