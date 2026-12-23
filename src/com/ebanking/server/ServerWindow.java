package com.ebanking.server;

import com.ebanking.ui.*;
import com.ebanking.ui.Button;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

/** Fenêtre de supervision du serveur : état, statistiques et journal des requêtes (avec le thread qui les traite). */
final class ServerWindow {
    private ServerWindow() {}

    private static JTextArea log;
    private static JLabel status, accounts, threads, subscribers;
    private static UI.Page page;
    private static final java.util.prefs.Preferences PREFS = java.util.prefs.Preferences.userRoot().node("ustopay/server");

    static void open(int port) {
        Theme.install("UstoPay Serveur");
        try {
            SwingUtilities.invokeAndWait(() -> build(port));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        Log.addListener(line -> SwingUtilities.invokeLater(() -> {
            log.append(line + "\n");
            log.setCaretPosition(log.getDocument().getLength());
        }));
    }

    private static void build(int port) {
        JFrame f = new JFrame("UstoPay — Serveur");
        int top = Theme.prepareFrame(f);
        f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        page = new UI.Page(18);
        page.setBorder(new EmptyBorder(top + 18, 28, 28, 28));
        page.add(Stack.h(12, Brand.logo(52),
                Stack.v(2, UI.label("Serveur UstoPay", 24, Theme.BOLD, Theme.LABEL),
                        UI.caption("Middleware Java RMI · port " + port + " · un thread par requête · notifications par rappel RMI"))));

        status = UI.label("Démarrage…", 22, Theme.BOLD, Theme.ORANGE_TEXT);
        accounts = UI.label("–", 22, Theme.BOLD, Theme.LABEL);
        threads = UI.label("–", 22, Theme.BOLD, Theme.LABEL);
        subscribers = UI.label("–", 22, Theme.BOLD, Theme.LABEL);
        page.add(Stack.cols(4, 14, stat("État", status), stat("Comptes", accounts), stat("Threads actifs", threads),
                stat("Abonnés temps réel", subscribers)));

        log = new JTextArea();
        log.setEditable(false);
        log.setFocusable(false);
        log.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        log.setForeground(Theme.LABEL);
        log.setOpaque(false);
        log.setBorder(new EmptyBorder(4, 4, 4, 4));
        JScrollPane sp = UI.scroll(log);
        sp.setPreferredSize(new Dimension(600, 360));
        UI.Card card = new UI.Card(16, 10);
        card.add(UI.heading("Journal"));
        card.add(sp);
        page.add(card);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Theme.BG);
        root.add(page);
        f.setContentPane(root);
        log.applyComponentOrientation(ComponentOrientation.LEFT_TO_RIGHT); // le journal reste en français, de gauche à droite
        f.setSize(900, 640);
        f.setLocationRelativeTo(null);
        f.setVisible(true);
    }

    /**
     * Version web : adresse sur le Wi-Fi, et lien public (tunnel Cloudflare) activable d'un interrupteur.
     * Le choix est retenu pour les prochains démarrages.
     */
    private static JComponent webCard(com.ebanking.web.WebGateway web, com.ebanking.web.PublicTunnel tunnel, boolean startTunnel,
                                      com.ebanking.web.FixedAddress fixed, boolean startFixed) {
        UI.Card card = new UI.Card(16, 10);
        card.add(UI.heading("Version web (téléphone)"));

        String lan = web.urls().get(0);
        card.add(row("Même Wi-Fi", UI.label(lan, 13, Theme.SEMIBOLD, Theme.LABEL), copy(lan)));

        JLabel pub = UI.label("Désactivé", 13, Theme.SEMIBOLD, Theme.SECONDARY);
        Button copyPub = new Button("Copier", Icons.COPY, Button.Style.SECONDARY, true);
        copyPub.setVisible(false);
        String[] current = {null};
        copyPub.onClick(() -> { if (current[0] != null) toClipboard(current[0], copyPub); });
        Switch sw = new Switch(false);
        boolean installed = com.ebanking.web.PublicTunnel.find() != null;
        Runnable on = () -> {
            pub.setText("Connexion à Cloudflare…");
            pub.setForeground(Theme.ORANGE_TEXT);
            tunnel.start(web.port(), web.https(), u -> SwingUtilities.invokeLater(() -> {
                current[0] = u;
                pub.setText(u);
                pub.setForeground(Theme.GREEN_TEXT);
                copyPub.setVisible(true);
                Log.info("Version web, lien public : " + u);
            }), m -> SwingUtilities.invokeLater(() -> {
                current[0] = null;
                pub.setText(m);
                pub.setForeground(Theme.RED_TEXT);
                copyPub.setVisible(false);
                sw.setOn(false);
                Log.error("Lien public : " + m);
            }));
        };
        sw.onChange(v -> {
            PREFS.putBoolean("tunnel", v);
            if (v) on.run();
            else {
                tunnel.stop();
                current[0] = null;
                pub.setText("Désactivé");
                pub.setForeground(Theme.SECONDARY);
                copyPub.setVisible(false);
                Log.info("Lien public désactivé");
            }
        });
        if (!installed) {
            sw.setEnabled(false);
            pub.setText("Installez cloudflared : brew install cloudflared");
        } else if (startTunnel) {
            sw.setOn(true);
            on.run();
        }
        card.add(fixedRow(web, fixed, startFixed));
        card.add(row("Lien temporaire", Stack.h(10, sw, Stack.flex(pub)), copyPub));
        card.add(new UI.TextBlock("L'adresse fixe (Tailscale Funnel, gratuit) ne change jamais : ajoutez-la une fois à l'écran "
                + "d'accueil du téléphone. Le lien temporaire (Cloudflare, sans compte) change à chaque démarrage : c'est la "
                + "solution de secours. Si le téléphone ne trouve pas l'adresse, patientez une minute.", 12, Theme.REGULAR, Theme.SECONDARY));
        return card;
    }

    /** Ligne « Adresse fixe » : interrupteur, état ou lien à ouvrir (connexion / activation), bouton Copier. */
    private static JComponent fixedRow(com.ebanking.web.WebGateway web, com.ebanking.web.FixedAddress fixed, boolean start) {
        JLabel state = UI.label("Désactivée", 13, Theme.SEMIBOLD, Theme.SECONDARY);
        Button copyBtn = new Button("Copier", Icons.COPY, Button.Style.SECONDARY, true);
        Button open = new Button("Ouvrir le lien", Icons.GLOBE, Button.Style.SECONDARY, true);
        copyBtn.setVisible(false);
        open.setVisible(false);
        String[] current = {null}, link = {null};
        copyBtn.onClick(() -> { if (current[0] != null) toClipboard(current[0], copyBtn); });
        open.onClick(() -> { if (link[0] != null) browse(link[0]); });
        Switch sw = new Switch(false);
        com.ebanking.web.FixedAddress.Listener l = new com.ebanking.web.FixedAddress.Listener() {
            void show(String text, Color c, boolean showCopy, String l2) {
                SwingUtilities.invokeLater(() -> {
                    state.setText(text);
                    state.setForeground(c);
                    copyBtn.setVisible(showCopy);
                    link[0] = l2;
                    open.setVisible(l2 != null);
                });
            }
            @Override public void status(String text) { show(text, Theme.ORANGE_TEXT, false, null); }
            @Override public void action(String text, String l2) {
                show(text, Theme.ORANGE_TEXT, false, l2);
                Log.info(text + " : " + l2);
            }
            @Override public void ready(String url) {
                current[0] = url;
                show(url, Theme.GREEN_TEXT, true, null);
                Log.info("Version web, adresse fixe : " + url);
            }
            @Override public void failed(String text) {
                current[0] = null;
                show(text, Theme.RED_TEXT, false, null);
                SwingUtilities.invokeLater(() -> sw.setOn(false));
                Log.error("Adresse fixe : " + text);
            }
        };
        sw.onChange(v -> {
            PREFS.putBoolean("fixed", v);
            if (v) fixed.start(web.port(), web.https(), l);
            else {
                fixed.stop();
                current[0] = null;
                l.status("Désactivée");
                SwingUtilities.invokeLater(() -> state.setForeground(Theme.SECONDARY));
                Log.info("Adresse fixe désactivée");
            }
        });
        if (!com.ebanking.web.FixedAddress.installed()) {
            sw.setEnabled(false);
            state.setText("Installez Tailscale : brew install tailscale");
        } else if (start) {
            PREFS.putBoolean("fixed", true);   // retenu aussi quand l'adresse est demandée par --fixed
            sw.setOn(true);
            fixed.start(web.port(), web.https(), l);
        }
        return row("Adresse fixe", Stack.h(10, sw, Stack.flex(state)), Stack.h(8, open, copyBtn));
    }

    private static void browse(String url) {
        try { Desktop.getDesktop().browse(java.net.URI.create(url)); }
        catch (Exception e) { toClipboard(url, page); }
    }

    private static JComponent row(String title, JComponent value, JComponent action) {
        JLabel t = UI.label(title, 14, Theme.MEDIUM, Theme.SECONDARY);
        t.setPreferredSize(new Dimension(140, t.getPreferredSize().height));
        return Stack.h(12, t, Stack.flex(value), action);
    }

    private static Button copy(String text) {
        Button b = new Button("Copier", Icons.COPY, Button.Style.SECONDARY, true);
        b.onClick(() -> toClipboard(text, b));
        return b;
    }

    private static void toClipboard(String text, JComponent from) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(text), null);
        Toast.info(from, "Adresse copiée");
    }

    private static JComponent stat(String title, JLabel value) {
        UI.Card c = new UI.Card(14, 4);
        c.add(UI.caption(title));
        c.add(value);
        return c;
    }

    static void ready(Database db, BankServiceImpl service, com.ebanking.web.WebGateway web,
                      com.ebanking.web.PublicTunnel tunnel, boolean tunnelNow,
                      com.ebanking.web.FixedAddress fixed, boolean fixedNow) {
        SwingUtilities.invokeLater(() -> {
            if (web != null) {
                page.add(webCard(web, tunnel, tunnelNow || PREFS.getBoolean("tunnel", false),
                        fixed, fixedNow || PREFS.getBoolean("fixed", false)), 2);
                page.revalidate();
            }
            status.setText("En ligne");
            status.setForeground(Theme.GREEN_TEXT);
            Timer t = new Timer(1500, e -> {
                int n;
                synchronized (db.lock) { n = db.accounts.size(); }
                accounts.setText(String.valueOf(n));
                threads.setText(String.valueOf(Thread.activeCount()));
                subscribers.setText(String.valueOf(service.notifier.count()));
            });
            t.setInitialDelay(0);
            t.start();
        });
    }
}
