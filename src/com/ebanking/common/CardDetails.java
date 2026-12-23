package com.ebanking.common;

import java.io.Serializable;

/**
 * Données complètes d'une carte (numéro, date de validité, cryptogramme), envoyées par le serveur
 * seulement après vérification du mot de passe du client ({@link BankService#revealCard}).
 * Le client les garde en mémoire le temps de l'affichage, jamais sur le disque.
 */
// [RMI] Serializable : copié du serveur vers le client à travers la connexion chiffrée (TLS).
public class CardDetails implements Serializable {
    private static final long serialVersionUID = 1L;

    public long cardId;
    /** Numéro à 16 chiffres, groupé par 4 : « 4970 1182 5530 1024 ». */
    public String number;
    /** Fin de validité « MM/AA ». */
    public String validThru;
    /** Cryptogramme visuel (3 chiffres). */
    public String cvv;
    public String holder;
}
