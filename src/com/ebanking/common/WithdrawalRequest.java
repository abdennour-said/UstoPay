package com.ebanking.common;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Opération au guichet en attente de validation par le banquier : retrait important, ou versement (le client remet
 * l'argent au guichet ; le compte n'est crédité qu'après validation). Le nom de classe est gardé pour relire bank.dat.
 */
public class WithdrawalRequest implements Serializable {
    private static final long serialVersionUID = 1L;

    public enum Status {
        PENDING("En attente"), APPROVED("Validé"), REJECTED("Refusé");
        public final String label;
        Status(String label) { this.label = label; }
    }

    public long id;
    public String accountNumber;
    public String clientName;
    /** true = versement en attente (l'argent doit être remis au guichet), false = retrait important. */
    public boolean deposit;
    public double amount;
    public String label;
    public LocalDateTime date;
    public Status status = Status.PENDING;
    public LocalDateTime decidedAt;
    /** Commentaire du banquier. */
    public String note;
    /** Solde du client au moment de la consultation (renseigné pour le banquier). */
    public double clientBalance;
}
