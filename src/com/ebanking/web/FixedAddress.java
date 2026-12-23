package com.ebanking.web;

import com.ebanking.common.Json;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Adresse fixe pour la version web, grâce à Tailscale Funnel (gratuit) : https://ustopay.<réseau>.ts.net.
 *
 * Contrairement au lien Cloudflare temporaire, l'adresse ne change jamais : l'icône sur l'écran d'accueil du
 * téléphone reste valable d'un démarrage à l'autre. Tailscale tourne ici « en mode utilisateur »
 * (sans droits administrateur) avec ses propres fichiers (dossier UstoPay de l'utilisateur). Comme pour Cloudflare, c'est une
 * connexion sortante : aucun port n'est ouvert sur la box, et le certificat public est un vrai certificat.
 *
 * Il faut, une seule fois : un compte Tailscale (lien de connexion affiché par le serveur) et l'activation de
 * Funnel sur ce compte (second lien). Ensuite tout redémarre seul.
 */
public final class FixedAddress {

    private static final Pattern LINK = Pattern.compile("https://login\\.tailscale\\.com/\\S+");

    /** Ce que la fenêtre du serveur doit montrer. */
    public interface Listener {
        void status(String text);                 // étape en cours
        void action(String text, String link);    // l'utilisateur doit ouvrir ce lien (connexion, activation de Funnel)
        void ready(String url);                   // adresse publique en service
        void failed(String text);
    }

    private final Path dir;
    private Process daemon;      // tailscaled, s'il a été lancé par ce serveur
    private Process funnel;
    private volatile boolean running;
    private volatile String url;

    /**
     * Les fichiers de Tailscale (dont la connexion au compte) sont communs à tous les serveurs UstoPay de cet
     * utilisateur, quel que soit le dossier de données : lancé depuis NetBeans ou installé, c'est la même machine
     * « ustopay » et la même adresse, sans nouvelle connexion au compte.
     */
    public FixedAddress(Path dataDir) { this.dir = stateDir(); }

    static Path stateDir() {
        Path home = Paths.get(System.getProperty("user.home"));
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("mac")) return home.resolve("Library/Application Support/UstoPay/tailscale");
        if (os.contains("win") && System.getenv("APPDATA") != null) return Paths.get(System.getenv("APPDATA"), "UstoPay", "tailscale");
        return home.resolve(".ustopay/tailscale");
    }

    /** Emplacement d'un exécutable Tailscale (Homebrew, /usr/local, PATH), ou null. */
    public static Path find(String name) {
        List<Path> candidates = new ArrayList<>();
        candidates.add(Paths.get("/opt/homebrew/bin", name));
        candidates.add(Paths.get("/usr/local/bin", name));
        String path = System.getenv("PATH");
        if (path != null)
            for (String d : path.split(java.io.File.pathSeparator)) {
                candidates.add(Paths.get(d, name));
                candidates.add(Paths.get(d, name + ".exe"));
            }
        for (Path p : candidates) if (Files.isExecutable(p)) return p;
        return null;
    }

    public static boolean installed() { return find("tailscale") != null && find("tailscaled") != null; }

    public boolean running() { return running; }

    public String url() { return url; }

    /** Démarre (en arrière-plan) l'adresse fixe vers la passerelle locale. */
    public synchronized void start(int webPort, boolean https, Listener l) {
        if (running) { if (url != null) l.ready(url); return; }
        if (!installed()) { l.failed("Tailscale n'est pas installé (brew install tailscale)."); return; }
        running = true;
        url = null;
        Thread t = new Thread(() -> {
            try {
                run(webPort, https, l);
            } catch (Exception e) {
                if (running) { running = false; l.failed("Adresse fixe indisponible : " + e.getMessage()); }
            }
        }, "Adresse-fixe");
        t.setDaemon(true);
        t.start();
    }

    private void run(int webPort, boolean https, Listener l) throws Exception {
        Files.createDirectories(dir);

        // 1. le service Tailscale (mode utilisateur : pas de mot de passe administrateur)
        l.status("Démarrage de Tailscale…");
        if (state() == null) {
            daemon = new ProcessBuilder(find("tailscaled").toString(), "--tun=userspace-networking",
                    "--statedir=" + dir, "--socket=" + socket(), "--port=0")
                    .redirectErrorStream(true).redirectOutput(dir.resolve("tailscaled.log").toFile()).start();
            for (int i = 0; i < 40 && state() == null; i++) Thread.sleep(250);
            if (state() == null) throw new IllegalStateException("le service Tailscale ne répond pas");
        }

        for (int i = 0; i < 40 && !settled(state()); i++) Thread.sleep(250);   // laisse le service finir de démarrer

        // 2. connexion au compte (la première fois seulement)
        if (!"Running".equals(state())) {
            l.status("Connexion à Tailscale…");
            Process up = cli("up", "--hostname=ustopay");
            watchForLink(up, link -> l.action("Connectez ce serveur à votre compte Tailscale", link));
            for (int i = 0; running && !"Running".equals(state()); i++) {
                if (i > 600) throw new IllegalStateException("connexion au compte non effectuée");
                Thread.sleep(1000);
            }
            if (!running) return;
        }

        // 3. Funnel : publie la passerelle sur Internet (attend l'activation sur le compte si besoin)
        l.status("Ouverture de l'adresse fixe…");
        String target = https ? "https+insecure://localhost:" + webPort : "http://127.0.0.1:" + webPort;
        funnel = cli("funnel", "--bg", target);
        watchForLink(funnel, link -> l.action("Activez Funnel sur votre compte Tailscale (une seule fois)", link));
        if (!funnel.waitFor(15, TimeUnit.MINUTES) || funnel.exitValue() != 0) {
            if (running) throw new IllegalStateException("Funnel n'a pas été activé");
            return;
        }
        String name = dnsName();
        if (name == null) throw new IllegalStateException("nom Tailscale introuvable");
        url = "https://" + name;
        if (running) l.ready(url);
    }

    public synchronized void stop() {
        if (!running && daemon == null) return;
        running = false;
        url = null;
        if (funnel != null) funnel.destroy();
        try { cli("funnel", "reset").waitFor(5, TimeUnit.SECONDS); } catch (Exception ignored) { }
        if (daemon != null) { daemon.destroy(); daemon = null; }
    }

    // ------------------------------------------------------------------ outils

    private String socket() { return dir.resolve("tailscaled.sock").toString(); }

    private Process cli(String... args) throws Exception {
        List<String> cmd = new ArrayList<>(List.of(find("tailscale").toString(), "--socket=" + socket()));
        cmd.addAll(List.of(args));
        return new ProcessBuilder(cmd).redirectErrorStream(true).start();
    }

    /** Lit la sortie d'une commande et signale le premier lien login.tailscale.com qu'elle affiche. */
    private static void watchForLink(Process p, Consumer<String> onLink) {
        Thread t = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                boolean seen = false;
                while ((line = r.readLine()) != null) {
                    Matcher m = LINK.matcher(line);
                    if (!seen && m.find()) { seen = true; onLink.accept(m.group()); }
                }
            } catch (Exception ignored) { }
        }, "Tailscale-sortie");
        t.setDaemon(true);
        t.start();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> statusJson() {
        try {
            Process p = cli("status", "--json");
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!p.waitFor(5, TimeUnit.SECONDS) || p.exitValue() != 0 || !out.trim().startsWith("{")) return null;
            return (Map<String, Object>) Json.parse(out);
        } catch (Exception e) {
            return null;
        }
    }

    /** État du service (« Running », « NeedsLogin »…), ou null s'il ne répond pas. */
    private String state() {
        Map<String, Object> s = statusJson();
        return s == null ? null : String.valueOf(s.get("BackendState"));
    }

    private static boolean settled(String st) {
        return st != null && !st.equals("NoState") && !st.equals("Starting");
    }

    @SuppressWarnings("unchecked")
    private String dnsName() {
        Map<String, Object> s = statusJson();
        if (s == null || !(s.get("Self") instanceof Map)) return null;
        String n = String.valueOf(((Map<String, Object>) s.get("Self")).get("DNSName"));
        return n.endsWith(".") ? n.substring(0, n.length() - 1) : n;
    }

    // l'adresse ne reste pas publiée quand le serveur s'arrête
    { Runtime.getRuntime().addShutdownHook(new Thread(this::stop, "Adresse-fixe-arrêt")); }
}
