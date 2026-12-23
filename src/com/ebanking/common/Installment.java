package com.ebanking.common;

import java.io.Serializable;
import java.time.LocalDate;

/** Ligne du tableau d'amortissement d'un crédit. */
public class Installment implements Serializable {
    private static final long serialVersionUID = 1L;

    public enum Status {
        PAID("Payée"), LATE("En retard"), UPCOMING("À venir"), CANCELLED("Soldée");
        public final String label;
        Status(String label) { this.label = label; }
    }

    public int number;
    public LocalDate dueDate;
    public double payment;
    public double interest;
    public double principal;
    /** Capital restant dû après cette échéance. */
    public double remaining;
    public Status status;
}
