package com.ebanking.common;

/** État d'un compte, modifiable par le banquier. */
public enum AccountStatus {
    /** Demande d'ouverture en ligne : en attente de validation par le banquier (connexion impossible). */
    PENDING("En attente de validation"),
    /** Demande d'ouverture refusée par le banquier. */
    REJECTED("Refusé"),
    ACTIVE("Actif"),
    /** Bloqué : le client peut se connecter et consulter, mais aucun mouvement d'argent n'est autorisé. */
    FROZEN("Bloqué"),
    /** Clôturé : connexion impossible, le compte ne reçoit plus de virements. */
    CLOSED("Clôturé");

    public final String label;
    AccountStatus(String label) { this.label = label; }

    /** Compte ouvert (validé par la banque et non clôturé). */
    public boolean usable() { return this == ACTIVE || this == FROZEN; }
}
