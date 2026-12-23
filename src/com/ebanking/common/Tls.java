package com.ebanking.common;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import javax.rmi.ssl.SslRMIServerSocketFactory;
import java.io.IOException;
import java.io.InputStream;
import java.io.Serializable;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.rmi.server.RMIClientSocketFactory;
import java.rmi.server.RMIServerSocketFactory;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;

/**
 * [RMI/SSL] RMI sur TLS : toutes les connexions RMI (annuaire, appels, rappels) sont chiffrées.
 *
 * Par défaut RMI utilise des sockets TCP en clair. On lui donne des « fabriques de sockets » SSL :
 *  - RMIServerSocketFactory : le côté qui ÉCOUTE crée des sockets SSL (avec sa clé privée) ;
 *  - RMIClientSocketFactory : voyage DANS le stub ; l'appelant crée des sockets SSL vers l'objet.
 *
 * Confiance :
 *  - les clients ne font confiance qu'au certificat du serveur (tls/server.cer, embarqué) : un faux
 *    serveur, sans la clé privée data/server.p12, est refusé ;
 *  - le serveur ne fait confiance, pour les rappels, qu'au certificat tls/callback.p12 des clients.
 */
public final class Tls {
    private static final char[] PASSWORD = "ustopay".toCharArray();
    private static final String[] PROTOCOLS = {"TLSv1.3", "TLSv1.2"};
    private static volatile SSLContext context;

    private Tls() {}

    /** Côté serveur : clé privée du serveur (fichier secret) + confiance dans le certificat des rappels. */
    public static synchronized void initServer(Path serverKeystore) throws Exception {
        if (!Files.exists(serverKeystore))
            throw new IllegalStateException("Certificat TLS introuvable : " + serverKeystore.toAbsolutePath()
                    + " (lancez tls/generer-certificats.sh)");
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(serverKeystore)) { keys.load(in, PASSWORD); }
        Certificate self;
        try (InputStream in = resource("server.cer")) { self = CertificateFactory.getInstance("X.509").generateCertificate(in); }
        // le serveur fait aussi confiance à son propre certificat : la passerelle web, lancée dans le même
        // processus, appelle le service par RMI (en SSL) comme n'importe quel client
        init(keys, resourceKeystore("callback.p12").getCertificate("callback"), self);
    }

    /** Côté client / banquier : clé des rappels + confiance dans le seul certificat du serveur. */
    public static synchronized void initClient() throws Exception {
        if (context != null) return;
        Certificate server;
        try (InputStream in = resource("server.cer")) {
            server = CertificateFactory.getInstance("X.509").generateCertificate(in);
        }
        init(resourceKeystore("callback.p12"), server);
    }

    private static void init(KeyStore keys, Certificate... trusted) throws Exception {
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keys, PASSWORD);
        KeyStore trust = KeyStore.getInstance("PKCS12");
        trust.load(null, null);
        for (int i = 0; i < trusted.length; i++) trust.setCertificateEntry("trusted" + i, trusted[i]);
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(trust);
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), tmf.getTrustManagers(), null);
        context = ctx;
    }

    /** [RMI/SSL] Sockets d'écoute chiffrées (TLS 1.3 / 1.2 uniquement). */
    public static RMIServerSocketFactory serverSockets() {
        if (context == null) throw new IllegalStateException("TLS non initialisé");
        return new SslRMIServerSocketFactory(context, null, PROTOCOLS, false);
    }

    /** [RMI/SSL] Fabrique envoyée aux appelants avec le stub : ils se connectent en SSL. */
    public static RMIClientSocketFactory clientSockets() {
        return new ClientSockets();
    }

    /**
     * [RMI/SSL] Sérialisée dans le stub : celui qui appelle l'objet ouvre une socket SSL avec le
     * contexte UstoPay (et non le contexte SSL par défaut, mis en cache par SslRMIClientSocketFactory).
     */
    static final class ClientSockets implements RMIClientSocketFactory, Serializable {
        private static final long serialVersionUID = 1L;

        @Override public Socket createSocket(String host, int port) throws IOException {
            SSLContext ctx = context;
            if (ctx == null) {
                try { initClient(); } catch (Exception e) { throw new IOException("TLS non initialisé", e); }
                ctx = context;
            }
            SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket(host, port);
            s.setEnabledProtocols(PROTOCOLS);
            return s;
        }

        // RMI réutilise les connexions ouvertes avec une fabrique « égale » : toutes les instances le sont.
        @Override public boolean equals(Object o) { return o instanceof ClientSockets; }
        @Override public int hashCode() { return ClientSockets.class.hashCode(); }
    }

    private static KeyStore resourceKeystore(String name) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = resource(name)) { ks.load(in, PASSWORD); }
        return ks;
    }

    private static InputStream resource(String name) {
        InputStream in = Tls.class.getResourceAsStream("tls/" + name);
        if (in == null) throw new IllegalStateException("Ressource TLS manquante : tls/" + name);
        return in;
    }
}
