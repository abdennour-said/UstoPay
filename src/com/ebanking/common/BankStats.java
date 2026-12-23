package com.ebanking.common;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Indicateurs du tableau de bord banquier, calculés par le serveur. */
public class BankStats implements Serializable {
    private static final long serialVersionUID = 1L;

    public LocalDateTime computedAt = LocalDateTime.now();
    public int accounts, active, frozen, closed;
    /** Somme des soldes en dinars, euros et dollars. */
    public double depositsDzd, depositsEur, depositsUsd;
    /** Encours total converti en dinars (taux moyen). */
    public double totalInDzd;

    /** Volume journalier sur les derniers jours (index 0 = le plus ancien). */
    public LocalDate[] days;
    public double[] inflows, outflows;
    public int[] operations;
    public int operationsTotal;

    public int creditsAccepted, creditsRefused, creditsRunning;
    public double creditAmountAccepted, creditOutstanding;

    public int pendingWithdrawals, unreadMessages, standingOrders;

    public final List<String[]> topClients = new ArrayList<>(); // {nom, numéro}
    public final List<Double> topBalances = new ArrayList<>();
}
