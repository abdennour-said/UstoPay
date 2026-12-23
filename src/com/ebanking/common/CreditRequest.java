package com.ebanking.common;

import java.io.Serializable;
import java.time.LocalDateTime;

/** Demande de crédit bancaire et résultat de son évaluation. */
public class CreditRequest implements Serializable {
    private static final long serialVersionUID = 1L;

    public enum Status { PREVIEW, ACCEPTED, REFUSED }

    public long id;
    public String accountNumber;
    public String clientName;
    public LocalDateTime date;

    public double amount;
    public int months;
    /** Taux annuel (ex. 0.065 = 6,5 %). */
    public double annualRate;
    public double monthlyPayment;
    public double totalCost;

    /** Âge du client au moment de la demande. */
    public int ageAtRequest;
    public double salary;
    /** Mensualités des crédits déjà en cours. */
    public double existingPayments;
    /** Plafond : 30 % du salaire. */
    public double maxMonthlyPayment;
    /** Montant maximal empruntable sur cette durée. */
    public double maxAmount;

    public Status status;
    /** Motif d'acceptation ou de refus. */
    public String reason;

    // ---------- suivi du remboursement (crédits acceptés) ----------
    /** Nombre d'échéances mensuelles déjà prélevées. */
    public int paidInstallments;
    /** Crédit entièrement remboursé (échéances ou remboursement anticipé). */
    public boolean closed;
    public LocalDateTime closedAt;
    /** Capital restant dû (renseigné par le serveur). */
    public double remainingPrincipal;
    /** Dernière échéance impayée déjà signalée au client. */
    public int lateNotified;

    public boolean isRunning() { return status == Status.ACCEPTED && !closed; }

    /** Part du salaire consommée par toutes les mensualités (0..1+). */
    public double debtRatio() {
        return salary <= 0 ? 1 : (existingPayments + monthlyPayment) / salary;
    }
}
