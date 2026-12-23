package com.ebanking.common;

import java.io.Serializable;
import java.time.LocalDate;

/** Virement permanent : exécuté automatiquement par le serveur chaque mois. */
public class StandingOrder implements Serializable {
    private static final long serialVersionUID = 1L;

    public long id;
    public String fromAccount;
    public String toAccount;
    public String toName;
    public double amount;
    public String label;
    public LocalDate createdAt;
    /** Date de la prochaine exécution. */
    public LocalDate nextDate;
    /** Nombre total d'exécutions prévues (0 = sans limite). */
    public int occurrences;
    public int executed;
    public boolean active = true;
    /** Résultat de la dernière exécution (ou motif d'échec). */
    public String lastResult;

    public String lastResultOr(String def) { return lastResult == null ? def : lastResult; }

    public String remainingText() {
        if (!active) return "Terminé";
        return occurrences == 0 ? "Sans limite" : (occurrences - executed) + " restant(s) sur " + occurrences;
    }
}
