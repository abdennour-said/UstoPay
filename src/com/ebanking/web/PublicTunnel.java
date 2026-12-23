package com.ebanking.web;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lien public vers la version web, utilisable depuis n'importe où (données mobiles, autre Wi-Fi).
 *
 * Lance « cloudflared » (tunnel gratuit de Cloudflare, sans compte) : il ouvre une connexion sortante vers
 * Cloudflare, qui attribue une adresse https://….trycloudflare.com et renvoie ses visiteurs vers la passerelle
 * de cet ordinateur. Aucun port n'est ouvert sur la box ; le certificat public est celui de Cloudflare, donc le
 * téléphone n'affiche plus d'avertissement. L'adresse change à chaque démarrage du tunnel.
 */
public final class PublicTunnel {

    private static final Pattern URL = Pattern.compile("https://[a-z0-9-]+\\.trycloudflare\\.com");

    private Process process;
    private volatile String url;

    /** Emplacement de cloudflared (Homebrew, /usr/local, PATH), ou null s'il n'est pas installé. */
    public static Path find() {
        List<Path> candidates = new ArrayList<>();
        candidates.add(Paths.get("/opt/homebrew/bin/cloudflared"));
        candidates.add(Paths.get("/usr/local/bin/cloudflared"));
        String path = System.getenv("PATH");
        if (path != null)
            for (String dir : path.split(java.io.File.pathSeparator)) {
                candidates.add(Paths.get(dir, "cloudflared"));
                candidates.add(Paths.get(dir, "cloudflared.exe"));
            }
        for (Path p : candidates) if (Files.isExecutable(p)) return p;
        return null;
    }

    public boolean running() { return process != null && process.isAlive(); }

    public String url() { return url; }

    /**
     * Démarre le tunnel vers la passerelle locale. {@code onUrl} reçoit l'adresse publique dès que Cloudflare
     * l'a attribuée ; {@code onError} est appelé si cloudflared manque ou s'arrête avant.
     */
    public synchronized void start(int webPort, boolean https, Consumer<String> onUrl, Consumer<String> onError) {
        if (running()) { if (url != null) onUrl.accept(url); return; }
        Path bin = find();
        if (bin == null) { onError.accept("cloudflared n'est pas installé (brew install cloudflared)."); return; }
        url = null;
        List<String> cmd = new ArrayList<>(List.of(bin.toString(), "tunnel", "--no-autoupdate",
                "--url", (https ? "https" : "http") + "://localhost:" + webPort));
        if (https) cmd.add("--no-tls-verify");   // le certificat local est auto-signé ; le lien public a celui de Cloudflare
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            process = p;
            Thread reader = new Thread(() -> {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        Matcher m = URL.matcher(line);
                        if (url == null && m.find()) { url = m.group(); onUrl.accept(url); }
                    }
                } catch (Exception ignored) { }
                if (url == null && process == p) onError.accept("Le tunnel n'a pas pu démarrer (connexion Internet ?).");
                if (process == p) { process = null; url = null; }
            }, "Tunnel");
            reader.setDaemon(true);
            reader.start();
        } catch (Exception e) {
            process = null;
            onError.accept("Impossible de lancer cloudflared : " + e.getMessage());
        }
    }

    public synchronized void stop() {
        Process p = process;
        process = null;
        url = null;
        if (p != null) p.destroy();
    }

    // le tunnel ne survit pas au serveur
    { Runtime.getRuntime().addShutdownHook(new Thread(this::stop, "Tunnel-arrêt")); }
}
