package com.ebanking.common;

import java.rmi.NoSuchObjectException;
import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.util.function.Consumer;

/**
 * Objet distant exporté par l'application client (ou banquier) pour recevoir les notifications.
 *
 * {@code super(0)} exporte l'objet sur un port libre choisi par le système : le client devient
 * lui-même un petit serveur RMI que le serveur bancaire peut appeler. Le stub de cet objet est
 * envoyé au serveur par {@link BankService#subscribe}.
 */
public class LiveListener extends UnicastRemoteObject implements BankListener {
    private static final long serialVersionUID = 1L;

    private final transient Consumer<Notification> handler;

    public LiveListener(Consumer<Notification> handler) throws RemoteException {
        // [RMI] exporte cet objet côté client (port libre) : le serveur pourra l'appeler.
        // [RMI/SSL] en SSL aussi : les notifications envoyées par le serveur sont chiffrées.
        super(0, Tls.clientSockets(), serverSockets());
        this.handler = handler;
    }

    private static java.rmi.server.RMIServerSocketFactory serverSockets() throws RemoteException {
        try { Tls.initClient(); } catch (Exception e) { throw new RemoteException("TLS", e); }
        return Tls.serverSockets();
    }

    /** Appelé par le serveur, dans un thread RMI du client. */
    @Override
    public void onEvent(Notification n) {
        handler.accept(n);
    }

    /** Retire l'objet du runtime RMI (déconnexion) : le serveur ne pourra plus l'appeler. */
    public void close() {
        // [RMI] désexporte l'objet : le stub détenu par le serveur ne fonctionne plus
        try { UnicastRemoteObject.unexportObject(this, true); } catch (NoSuchObjectException ignored) { }
    }
}
