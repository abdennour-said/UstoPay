package com.ebanking.server;

import com.ebanking.common.BankService;
import com.ebanking.common.Connection;
import com.ebanking.common.Tls;

import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.RMIClientSocketFactory;
import java.rmi.server.RMIServerSocketFactory;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Point d'entrée du serveur.
 *
 *   java -cp out com.ebanking.server.BankServer [--port 1099] [--data data/bank.dat]
 *                                               [--banker-password admin] [--nogui]
 *                                               [--web-port 8443 | --no-web] [--web-http] [--tunnel] [--fixed]
 *
 * Pour accepter des clients d'autres machines, lancer avec
 *   -Djava.rmi.server.hostname=<adresse IP du serveur>
 */
public class BankServer {

    public static void main(String[] args) throws Exception {
        int port = BankService.DEFAULT_PORT;
        Path data = defaultDataPath();
        String bankerPassword = "admin";
        boolean gui = !GraphicsEnvironment.isHeadless();
        int webPort = com.ebanking.web.WebGateway.DEFAULT_PORT;
        boolean webHttps = true;
        boolean tunnel = false, fixed = false;

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--port": port = Integer.parseInt(args[++i]); break;
                case "--data": data = Paths.get(args[++i]); break;
                case "--banker-password": bankerPassword = args[++i]; break;
                case "--nogui": gui = false; break;
                case "--web-port": webPort = Integer.parseInt(args[++i]); break;
                case "--no-web": webPort = 0; break;
                case "--web-http": webHttps = false; break;
                case "--tunnel": tunnel = true; break;
                case "--fixed": fixed = true; break;
                default:
                    System.err.println("Option inconnue : " + args[i]);
                    System.exit(2);
            }
        }

        // Les rappels (callbacks) vers les clients ne doivent jamais bloquer longtemps un thread du serveur.
        System.setProperty("sun.rmi.transport.tcp.responseTimeout", "5000");
        System.setProperty("sun.rmi.transport.proxy.connectTimeout", "3000");

        if (gui) ServerWindow.open(port);

        Database db = Database.load(data);   // déchiffré avec la clé AES bank.key (voir Vault)

        // [RMI/SSL] Clé privée du serveur, rangée à côté des données (data/server.p12).
        Tls.initServer(data.toAbsolutePath().resolveSibling("server.p12"));
        RMIClientSocketFactory csf = Tls.clientSockets();
        RMIServerSocketFactory ssf = Tls.serverSockets();

        // [RMI] 1. Création de l'objet distant : son constructeur l'exporte (UnicastRemoteObject),
        //          il écoute désormais les appels réseau (en SSL) et RMI génère son stub.
        BankServiceImpl service = new BankServiceImpl(db, bankerPassword, csf, ssf);

        // [RMI] 2. Création de l'annuaire (registry) dans ce processus, sur le port 1099, lui aussi en SSL.
        Registry registry = LocateRegistry.createRegistry(port, csf, ssf);
        // [RMI] 3. Publication : le nom "EBankingService" pointe vers le stub du service.
        //          rebind remplace l'entrée si le nom existe déjà (bind lèverait AlreadyBoundException).
        registry.rebind(BankService.SERVICE_NAME, service);

        Log.info("Serveur UstoPay prêt (RMI, port " + port + ", service \"" + BankService.SERVICE_NAME + "\")");
        Log.info("Données : " + data.toAbsolutePath() + " (chiffrées AES-256-GCM)");
        Log.info("Connexions RMI chiffrées (TLS)");
        Log.info("Mot de passe banquier : " + bankerPassword);

        // Tâches planifiées : virements permanents et mensualités de crédit, vérifiés toutes les 30 s.
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "Planificateur");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(() -> {
            try { service.runScheduledTasks(); } catch (RuntimeException e) { Log.error("Planificateur : " + e); }
        }, 2, 30, TimeUnit.SECONDS);

        // Version web (téléphone) : une passerelle HTTPS qui est elle-même un client RMI de ce serveur.
        com.ebanking.web.WebGateway web = null;
        if (webPort > 0) {
            try {
                Connection.configure(new String[] {"--host", "localhost", "--port", String.valueOf(port)});
                web = com.ebanking.web.WebGateway.start(webPort, webHttps, data.toAbsolutePath().getParent());
                for (String url : web.urls()) Log.info("Version web (téléphone sur le même Wi-Fi) : " + url);
            } catch (Exception e) {
                Log.error("Version web indisponible : " + e.getMessage());
            }
        }

        // Lien public (n'importe quel réseau) : tunnel Cloudflare, sur demande (--tunnel ou interrupteur de la fenêtre).
        com.ebanking.web.PublicTunnel publicTunnel = new com.ebanking.web.PublicTunnel();
        if (web != null && tunnel && !gui) {
            publicTunnel.start(web.port(), web.https(), u -> Log.info("Version web, lien public : " + u),
                    m -> Log.error("Lien public : " + m));
        }

        // Adresse fixe (Tailscale Funnel) : même principe, mais l'adresse ne change jamais.
        com.ebanking.web.FixedAddress fixedAddress = new com.ebanking.web.FixedAddress(data.toAbsolutePath().getParent());
        if (web != null && fixed && !gui) {
            com.ebanking.web.WebGateway w = web;
            fixedAddress.start(w.port(), w.https(), new com.ebanking.web.FixedAddress.Listener() {
                @Override public void status(String text) { Log.info("Adresse fixe : " + text); }
                @Override public void action(String text, String link) { Log.info(text + " : " + link); }
                @Override public void ready(String url) { Log.info("Version web, adresse fixe : " + url); }
                @Override public void failed(String text) { Log.error("Adresse fixe : " + text); }
            });
        }

        if (gui) ServerWindow.ready(db, service, web, publicTunnel, tunnel, fixedAddress, fixed);

        // Garde la JVM en vie même sans fenêtre (les threads RMI ne sont pas tous non-démons).
        Thread.currentThread().join();
    }

    /**
     * data/bank.dat dans le dossier courant (scripts, NetBeans). Lancé comme application installée
     * (-Dustopay.installed=true), le dossier courant n'est pas fiable : les données vont dans le
     * dossier de l'utilisateur (Application Support sur macOS, %APPDATA% sous Windows).
     */
    private static Path defaultDataPath() {
        if (!Boolean.getBoolean("ustopay.installed")) return Paths.get("data", "bank.dat");
        String home = System.getProperty("user.home");
        String os = System.getProperty("os.name", "").toLowerCase();
        Path dir;
        if (os.contains("mac")) dir = Paths.get(home, "Library", "Application Support", "UstoPay");
        else if (os.contains("win") && System.getenv("APPDATA") != null) dir = Paths.get(System.getenv("APPDATA"), "UstoPay");
        else dir = Paths.get(home, ".ustopay");
        return dir.resolve("bank.dat");
    }
}
