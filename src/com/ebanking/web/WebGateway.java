package com.ebanking.web;

import com.ebanking.common.*;
import com.sun.net.httpserver.*;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.*;
import java.lang.reflect.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.rmi.RemoteException;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

/**
 * Passerelle web de UstoPay : rend l'espace client utilisable depuis un téléphone, dans le navigateur.
 *
 * Un navigateur ne sait pas parler RMI. La passerelle est donc un CLIENT RMI de plus (comme les
 * applications client et banquier) qui traduit des requêtes HTTPS/JSON en appels distants :
 *
 * <pre>
 *   téléphone ──HTTPS / JSON──▶ WebGateway ──RMI (SSL)──▶ BankServer
 *   POST /api/transfer           bank.transfer(token, motDePasse, compte, montant, libellé)
 * </pre>
 *
 * Toute la logique (soldes, mots de passe, plafonds, assistant Mizan) reste sur le serveur : la passerelle
 * ne fait qu'aiguiller. Elle ne transmet que les méthodes de l'espace client listées dans {@link #CLIENT}.
 * Le jeton RMI de la session ne va jamais dans le navigateur : celui-ci reçoit un cookie HttpOnly
 * (illisible par JavaScript) qui désigne le jeton gardé ici.
 *
 * Lancement autonome : {@code java -cp out com.ebanking.web.WebGateway [--host h] [--port 1099] [--web-port 8443] [--http]}.
 * Le serveur UstoPay la démarre aussi tout seul (option --web-port, --no-web pour la désactiver).
 */
public final class WebGateway {

    public static final int DEFAULT_PORT = 8443;

    /** Méthodes accessibles sans session. */
    private static final Set<String> PUBLIC = Set.of("login", "openAccount", "getExchangeRates",
            "passkeyLoginChallenge", "loginWithPasskey");
    /** Méthodes de l'espace client : le jeton de la session est ajouté en premier paramètre. */
    private static final Set<String> CLIENT = Set.of(
            "logout", "changePassword", "getAccount", "getStatement", "updateProfile",
            "deposit", "withdraw", "lookupHolder", "transfer", "exchange", "requestWithdrawal", "getMyWithdrawalRequests",
            "simulateCredit", "requestCredit", "getMyCredits", "getSchedule", "repayEarly",
            "getMessages", "sendMessage", "unreadMessages",
            "getBeneficiaries", "addBeneficiary", "removeBeneficiary",
            "getStandingOrders", "createStandingOrder", "cancelStandingOrder",
            "getMyCards", "requestCard", "setCardBlocked", "reportCardLost", "setCardSettings", "revealCard",
            "markGuideSeen", "askAssistant", "answerAssistantAction", "resetAssistant",
            "passkeyRegistrationChallenge", "registerPasskey", "removePasskeys");
    /**
     * Paramètre « origin » des méthodes Face ID : rempli ici avec l'adresse vue par le navigateur (en-tête Origin),
     * jamais avec une valeur envoyée par la page. Le serveur la compare à celle que le téléphone a signée.
     */
    private static final Map<String, Integer> ORIGIN_ARG = Map.of("registerPasskey", 3, "loginWithPasskey", 5);

    private static final Map<String, Method> METHODS = new HashMap<>();
    static {
        for (Method m : BankService.class.getMethods())
            if (PUBLIC.contains(m.getName()) || CLIENT.contains(m.getName())) METHODS.put(m.getName(), m);
    }

    private static final long IDLE_MS = 30 * 60_000L;
    private static final int MAX_BODY = 64 * 1024;
    private static final SecureRandom RANDOM = new SecureRandom();

    /** Sessions web : identifiant du cookie → jeton RMI. */
    private final Map<String, WebSession> sessions = new ConcurrentHashMap<>();
    private final boolean https;
    private final HttpServer server;
    private final List<String> addresses;

    private static final class WebSession {
        final String token;
        volatile long seen = System.currentTimeMillis();
        WebSession(String token) { this.token = token; }
    }

    // ------------------------------------------------------------------ démarrage

    public static void main(String[] args) throws Exception {
        Connection.configure(args);
        int webPort = DEFAULT_PORT;
        boolean https = true;
        Path dir = Paths.get("data");
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--web-port")) webPort = Integer.parseInt(args[++i]);
            else if (args[i].equals("--http")) https = false;
            else if (args[i].equals("--data")) dir = Paths.get(args[++i]).toAbsolutePath().getParent();
        }
        WebGateway g = start(webPort, https, dir);
        for (String url : g.urls()) System.out.println("UstoPay web : " + url);
        Thread.currentThread().join();
    }

    /**
     * Démarre la passerelle. {@code dataDir} reçoit le certificat HTTPS (web.p12), créé au premier
     * lancement pour les adresses de cet ordinateur.
     */
    public static WebGateway start(int webPort, boolean https, Path dataDir) throws Exception {
        return new WebGateway(webPort, https, dataDir);
    }

    private WebGateway(int webPort, boolean https, Path dataDir) throws Exception {
        this.https = https;
        this.addresses = lanAddresses();
        InetSocketAddress bind = new InetSocketAddress(webPort);
        if (https) {
            HttpsServer s = HttpsServer.create(bind, 64);
            s.setHttpsConfigurator(new HttpsConfigurator(tls(dataDir.resolve("web.p12"), addresses)));
            server = s;
        } else {
            server = HttpServer.create(bind, 64);
        }
        server.createContext("/api/", this::api);
        server.createContext("/", this::file);
        server.setExecutor(Executors.newFixedThreadPool(16, r -> {
            Thread t = new Thread(r, "Web");
            t.setDaemon(true);
            return t;
        }));
        server.start();
        ScheduledExecutorService janitor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "Web-sessions");
            t.setDaemon(true);
            return t;
        });
        janitor.scheduleWithFixedDelay(this::expire, 1, 1, TimeUnit.MINUTES);
    }

    /** Adresses à ouvrir sur le téléphone (même réseau Wi-Fi que cet ordinateur). */
    public List<String> urls() {
        List<String> l = new ArrayList<>();
        int port = server.getAddress().getPort();
        String scheme = https ? "https" : "http";
        for (String a : addresses) l.add(scheme + "://" + a + ":" + port);
        if (l.isEmpty()) l.add(scheme + "://localhost:" + port);
        return l;
    }

    public void stop() { server.stop(0); }

    public int port() { return server.getAddress().getPort(); }

    public boolean https() { return https; }

    private void expire() {
        long now = System.currentTimeMillis();
        sessions.entrySet().removeIf(e -> {
            if (now - e.getValue().seen < IDLE_MS) return false;
            try { Connection.get().logout(e.getValue().token); } catch (Exception ignored) { }
            return true;
        });
    }

    // ------------------------------------------------------------------ API : HTTP → RMI

    private void api(HttpExchange ex) throws IOException {
        try {
            String name = ex.getRequestURI().getPath().substring("/api/".length());
            if (!"POST".equals(ex.getRequestMethod())) { send(ex, 405, error("Méthode non autorisée")); return; }
            // Un formulaire d'un autre site ne peut pas ajouter cet en-tête : protection contre le CSRF.
            if (!"1".equals(ex.getRequestHeaders().getFirst("X-UstoPay"))) { send(ex, 403, error("Requête refusée")); return; }
            List<Object> args = Json.list(Json.parse(readBody(ex)));

            String sid = cookie(ex, "sid");
            WebSession session = sid == null ? null : sessions.get(sid);
            if (session != null) session.seen = System.currentTimeMillis();

            if (name.equals("session")) {   // le navigateur demande s'il est encore connecté
                send(ex, 200, result(session != null));
                return;
            }
            if (name.equals("statementPdf")) {   // relevé PDF, construit ici à partir de deux appels RMI
                if (session == null) { send(ex, 401, error("Votre session a expiré, reconnectez-vous.")); return; }
                statementPdf(ex, session, args);
                return;
            }
            Method m = METHODS.get(name);
            if (m == null) { send(ex, 404, error("Opération inconnue : " + name)); return; }
            boolean client = CLIENT.contains(name);
            if (client && session == null) { send(ex, 401, error("Votre session a expiré, reconnectez-vous.")); return; }

            // paramètres JSON → paramètres Java de la méthode distante (le jeton d'abord pour l'espace client)
            Class<?>[] types = m.getParameterTypes();
            int offset = client ? 1 : 0;
            if (args.size() != types.length - offset) { send(ex, 400, error("Paramètres incorrects pour " + name)); return; }
            Object[] call = new Object[types.length];
            if (client) call[0] = session.token;
            for (int i = offset; i < types.length; i++) call[i] = convert(args.get(i - offset), types[i]);
            if (ORIGIN_ARG.containsKey(name)) call[ORIGIN_ARG.get(name)] = origin(ex);

            BankService bank = Connection.get();
            Object out;
            try {
                out = m.invoke(bank, call);   // [RMI] l'appel distant, exactement comme dans l'application client
            } catch (InvocationTargetException ite) {
                throw ite.getCause();
            }

            if (name.equals("login") || name.equals("loginWithPasskey")) {
                String id = newId();
                sessions.put(id, new WebSession((String) out));
                ex.getResponseHeaders().add("Set-Cookie", "sid=" + id + "; Path=/; HttpOnly; SameSite=Strict" + (https ? "; Secure" : ""));
                send(ex, 200, result(true));   // le jeton reste ici
                return;
            }
            if (name.equals("logout")) {
                sessions.remove(sid);
                ex.getResponseHeaders().add("Set-Cookie", "sid=; Path=/; Max-Age=0; HttpOnly; SameSite=Strict" + (https ? "; Secure" : ""));
            }
            send(ex, 200, result(out));
        } catch (BankException e) {
            String msg = e.getMessage();
            if (msg != null && msg.contains("session a expiré")) {
                String sid = cookie(ex, "sid");
                if (sid != null) sessions.remove(sid);
                send(ex, 401, error(msg));
            } else {
                send(ex, 400, error(msg));
            }
        } catch (RemoteException e) {
            Connection.reset();   // le serveur a pu redémarrer : nouvelle recherche dans l'annuaire au prochain appel
            send(ex, 503, error("Le serveur bancaire est injoignable. Réessayez dans un instant."));
        } catch (IllegalArgumentException e) {
            send(ex, 400, error("Requête invalide : " + e.getMessage()));
        } catch (Throwable e) {
            if (e instanceof java.rmi.NotBoundException || e instanceof java.rmi.ConnectException) Connection.reset();
            send(ex, 500, error("Erreur interne de la passerelle."));
            System.err.println("Web : " + e);
        }
    }

    /**
     * Relevé PDF : [devise, période (0 = tout, 1 = ce mois, 2 = mois dernier), langue].
     * Même générateur que l'application de bureau ({@link StatementPdf}) ; texte en anglais ou en français
     * (les polices standard des PDF n'ont pas l'alphabet arabe).
     */
    private void statementPdf(HttpExchange ex, WebSession session, List<Object> args) throws Exception {
        if (args.size() != 3) { send(ex, 400, error("Paramètres incorrects pour statementPdf")); return; }
        com.ebanking.common.Currency cur = (com.ebanking.common.Currency) convert(args.get(0), com.ebanking.common.Currency.class);
        int period = (Integer) convert(args.get(1), int.class);
        boolean en = "en".equals(String.valueOf(args.get(2)));
        BankService bank = Connection.get();
        AccountInfo a = bank.getAccount(session.token);              // [RMI]
        List<Transaction> txs = bank.getStatement(session.token);    // [RMI]
        LocalDate month = LocalDate.now().withDayOfMonth(1);
        LocalDate from = period == 1 ? month : period == 2 ? month.minusMonths(1) : null;
        LocalDate to = period == 2 ? month.minusDays(1) : null;
        byte[] pdf;
        synchronized (StatementPdf.class) {   // la langue d'I18n est globale à la JVM : on la change le temps du relevé
            I18n.Lang before = I18n.lang();
            I18n.set(en ? I18n.Lang.EN : I18n.Lang.FR);
            try {
                String label = from == null ? "depuis l'ouverture"
                        : from.format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", en ? java.util.Locale.ENGLISH : java.util.Locale.FRENCH));
                pdf = StatementPdf.build(a, txs, cur, from, to, label);
            } finally {
                I18n.set(before);
            }
        }
        String file = "releve_" + a.accountNumber + "_" + cur + "_" + (from == null ? "complet" : from.toString().substring(0, 7)) + ".pdf";
        Headers h = ex.getResponseHeaders();
        h.set("Content-Type", "application/pdf");
        h.set("Content-Disposition", "attachment; filename=\"" + file + "\"");
        h.set("Cache-Control", "no-store");
        security(h);
        ex.sendResponseHeaders(200, pdf.length);
        try (OutputStream o = ex.getResponseBody()) { o.write(pdf); }
    }

    /** Adresse du site telle que le navigateur la voit (https://ustopay.….ts.net, http://localhost:8445…). */
    private String origin(HttpExchange ex) {
        String o = ex.getRequestHeaders().getFirst("Origin");
        if (o != null && !o.isEmpty() && !o.equals("null")) return o;
        String host = ex.getRequestHeaders().getFirst("Host");
        return (https ? "https://" : "http://") + host;
    }

    /** Convertit une valeur JSON vers le type Java attendu par la méthode distante. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static Object convert(Object v, Class<?> t) throws Exception {
        if (v == null) {
            if (t.isPrimitive()) throw new IllegalArgumentException("valeur manquante");
            return null;
        }
        if (t == String.class) return String.valueOf(v);
        if (t == double.class || t == Double.class) return number(v).doubleValue();
        if (t == int.class || t == Integer.class) return Math.toIntExact(number(v).longValue());
        if (t == long.class || t == Long.class) return number(v).longValue();
        if (t == boolean.class || t == Boolean.class) {
            if (v instanceof Boolean) return v;
            throw new IllegalArgumentException("booléen attendu");
        }
        if (t.isEnum()) return Enum.valueOf((Class<Enum>) t, String.valueOf(v));
        if (t == LocalDate.class) return LocalDate.parse(String.valueOf(v));
        if (t == RegistrationData.class) {   // seul objet envoyé par le navigateur : champs publics remplis un à un
            Map<String, Object> m = Json.obj(v);
            RegistrationData d = new RegistrationData();
            for (Field f : RegistrationData.class.getFields()) {
                if (Modifier.isStatic(f.getModifiers()) || !m.containsKey(f.getName())) continue;
                f.set(d, convert(m.get(f.getName()), f.getType()));
            }
            return d;
        }
        throw new IllegalArgumentException("type non pris en charge : " + t.getSimpleName());
    }

    private static Number number(Object v) {
        if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) throw new IllegalArgumentException("nombre invalide");
            return (Number) v;
        }
        try { return Double.parseDouble(String.valueOf(v).replace(',', '.').replace(" ", "")); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("nombre attendu"); }
    }

    private static String result(Object o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("result", o);
        return Json.write(m);
    }

    private static String error(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("error", msg == null ? "Erreur" : msg);
        return Json.write(m);
    }

    private static String readBody(HttpExchange ex) throws IOException {
        try (InputStream in = ex.getRequestBody()) {
            byte[] b = in.readNBytes(MAX_BODY + 1);
            if (b.length > MAX_BODY) throw new IllegalArgumentException("requête trop longue");
            String s = new String(b, StandardCharsets.UTF_8).trim();
            return s.isEmpty() ? "[]" : s;
        }
    }

    private static String cookie(HttpExchange ex, String name) {
        for (String h : ex.getRequestHeaders().getOrDefault("Cookie", List.of()))
            for (String part : h.split(";")) {
                String p = part.trim();
                if (p.startsWith(name + "=")) return p.substring(name.length() + 1);
            }
        return null;
    }

    private static String newId() {
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private void send(HttpExchange ex, int code, String json) throws IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        Headers h = ex.getResponseHeaders();
        h.set("Content-Type", "application/json; charset=utf-8");
        h.set("Cache-Control", "no-store");
        security(h);
        ex.sendResponseHeaders(code, b.length);
        try (OutputStream o = ex.getResponseBody()) { o.write(b); }
    }

    private void security(Headers h) {
        h.set("X-Content-Type-Options", "nosniff");
        h.set("X-Frame-Options", "DENY");
        h.set("Referrer-Policy", "no-referrer");
        h.set("Content-Security-Policy", "default-src 'self'; img-src 'self' data:; style-src 'self' 'unsafe-inline'; script-src 'self'; frame-ancestors 'none'");
        if (https) h.set("Strict-Transport-Security", "max-age=31536000");
    }

    // ------------------------------------------------------------------ fichiers de l'application web

    private static final Map<String, String[]> FILES = Map.of(
            "/", new String[] {"web/static/index.html", "text/html; charset=utf-8"},
            "/app.js", new String[] {"web/static/app.js", "text/javascript; charset=utf-8"},
            "/app.css", new String[] {"web/static/app.css", "text/css; charset=utf-8"},
            "/manifest.webmanifest", new String[] {"web/static/manifest.webmanifest", "application/manifest+json"},
            "/i18n.tsv", new String[] {"common/i18n.tsv", "text/plain; charset=utf-8"},
            "/icon.png", new String[] {"ui/brand/seal_512.png", "image/png"},
            "/icon-180.png", new String[] {"ui/brand/seal_256.png", "image/png"},
            // icônes pleines (sans transparence) pour l'écran d'accueil : iOS arrondit lui-même les coins
            "/apple-touch-icon.png", new String[] {"web/static/apple-touch-icon.png", "image/png"},
            "/app-icon-192.png", new String[] {"web/static/app-icon-192.png", "image/png"},
            "/app-icon-512.png", new String[] {"web/static/app-icon-512.png", "image/png"});

    private void file(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        String[] f = FILES.get(path);
        if (f == null && !path.contains(".")) f = FILES.get("/");   // pages de l'application : même document
        Headers h = ex.getResponseHeaders();
        security(h);
        if (f == null || !"GET".equals(ex.getRequestMethod())) {
            ex.sendResponseHeaders(404, -1);
            ex.close();
            return;
        }
        byte[] b;
        try (InputStream in = WebGateway.class.getResourceAsStream("/com/ebanking/" + f[0])) {
            if (in == null) { ex.sendResponseHeaders(404, -1); ex.close(); return; }
            b = in.readAllBytes();
        }
        h.set("Content-Type", f[1]);
        h.set("Cache-Control", "no-cache");
        ex.sendResponseHeaders(200, b.length);
        try (OutputStream o = ex.getResponseBody()) { o.write(b); }
    }

    // ------------------------------------------------------------------ HTTPS

    /**
     * Certificat HTTPS de la passerelle : créé par keytool au premier lancement (auto-signé), pour
     * « localhost » et les adresses Wi-Fi de cet ordinateur. Recréé si l'adresse Wi-Fi a changé.
     * Le téléphone affiche un avertissement la première fois (certificat non émis par une autorité).
     */
    private static SSLContext tls(Path p12, List<String> ips) throws Exception {
        char[] pw = "ustopay".toCharArray();
        if (!Files.exists(p12) || !covers(p12, pw, ips)) {
            Files.createDirectories(p12.toAbsolutePath().getParent());
            Files.deleteIfExists(p12);
            StringBuilder san = new StringBuilder("SAN=dns:localhost,ip:127.0.0.1");
            for (String ip : ips) san.append(",ip:").append(ip);
            String keytool = Paths.get(System.getProperty("java.home"), "bin",
                    System.getProperty("os.name", "").toLowerCase().contains("win") ? "keytool.exe" : "keytool").toString();
            Process p = new ProcessBuilder(keytool, "-genkeypair", "-alias", "web", "-keyalg", "EC", "-groupname", "secp256r1",
                    "-sigalg", "SHA256withECDSA", "-validity", "800", "-dname", "CN=UstoPay Web, O=USTO-MB",
                    "-ext", san.toString(), "-ext", "EKU=serverAuth",
                    "-keystore", p12.toString(), "-storetype", "PKCS12", "-storepass", "ustopay")
                    .redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (p.waitFor() != 0) throw new IOException("keytool : " + out.trim());
        }
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(p12)) { ks.load(in, pw); }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, pw);
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), null, null);
        return ctx;
    }

    private static boolean covers(Path p12, char[] pw, List<String> ips) {
        try (InputStream in = Files.newInputStream(p12)) {
            KeyStore ks = KeyStore.getInstance("PKCS12");
            ks.load(in, pw);
            X509Certificate c = (X509Certificate) ks.getCertificate("web");
            c.checkValidity();
            Set<String> names = new HashSet<>();
            if (c.getSubjectAlternativeNames() != null)
                for (List<?> n : c.getSubjectAlternativeNames()) names.add(String.valueOf(n.get(1)));
            return names.containsAll(ips);
        } catch (Exception e) {
            return false;
        }
    }

    /** Adresses IPv4 du réseau local (Wi-Fi, Ethernet) de cet ordinateur. */
    static List<String> lanAddresses() {
        List<String> l = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                String n = ni.getName();
                if (n.startsWith("utun") || n.startsWith("bridge") || n.startsWith("awdl") || n.startsWith("llw")) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) l.add(a.getHostAddress());
            }
        } catch (SocketException ignored) { }
        return l;
    }
}
