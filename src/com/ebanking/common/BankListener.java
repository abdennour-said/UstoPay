package com.ebanking.common;

import java.rmi.Remote;
import java.rmi.RemoteException;

/**
 * Rappel RMI (callback) : objet distant exporté par le CLIENT et appelé par le SERVEUR.
 *
 * Le client s'abonne avec {@link BankService#subscribe} ; le serveur lui pousse alors
 * les événements (virement reçu, message du banquier, compte bloqué…) dès qu'ils se produisent,
 * sans que le client ait à interroger le serveur. Les rôles client/serveur s'inversent le temps de l'appel.
 */
public interface BankListener extends Remote {
    void onEvent(Notification n) throws RemoteException;
}
