package com.ebanking.common;

import java.io.Serializable;
import java.time.LocalDateTime;

/** Ligne du relevé de compte. */
public class Transaction implements Serializable {
    private static final long serialVersionUID = 1L;

    public enum Type {
        OPENING("Ouverture du compte"),
        DEPOSIT("Versement"),
        WITHDRAWAL("Retrait"),
        TRANSFER_IN("Virement reçu"),
        TRANSFER_OUT("Virement émis"),
        CREDIT("Crédit accordé"),
        EXCHANGE("Change de devises"),
        INSTALLMENT("Échéance de crédit"),
        EARLY_REPAYMENT("Remboursement anticipé"),
        COUNTER_DEPOSIT("Versement au guichet"),
        COUNTER_WITHDRAWAL("Retrait au guichet"),
        CARD_FEE("Cotisation carte"),
        CARD_PAYMENT("Paiement par carte");

        public final String label;
        Type(String label) { this.label = label; }
    }

    public long id;
    public LocalDateTime date;
    public Type type;
    /** Montant signé : positif = entrée, négatif = sortie. */
    public double amount;
    public double balanceAfter;
    public String label;
    /** Compte de la contrepartie (virements), sinon null. */
    public String counterparty;
    public String counterpartyName;
    /** Devise du compte concerné (null dans les anciennes données = dinar). */
    public Currency currency;

    public Currency cur() { return currency == null ? Currency.DZD : currency; }

    public boolean isCredit() { return amount >= 0; }
}
