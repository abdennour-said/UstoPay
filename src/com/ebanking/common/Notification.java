package com.ebanking.common;

import java.io.Serializable;
import java.time.LocalDateTime;

/** Événement poussé par le serveur vers un client ou le banquier (rappel RMI). */
public class Notification implements Serializable {
    private static final long serialVersionUID = 1L;

    public enum Kind {
        TRANSFER_IN, MESSAGE, ACCOUNT_STATUS, CREDIT, INSTALLMENT, STANDING_ORDER, WITHDRAWAL, COUNTER, RATES, CARD,
        /** Côté banquier */
        CLIENT_MESSAGE, WITHDRAWAL_REQUEST, NEW_ACCOUNT, CARD_REQUEST
    }

    public Kind kind;
    public String title;
    public String text;
    public String account;
    public LocalDateTime date = LocalDateTime.now();
    /** true = une erreur (affichée en rouge). */
    public boolean warning;

    public Notification() { }

    public Notification(Kind kind, String account, String title, String text) {
        this.kind = kind;
        this.account = account;
        this.title = title;
        this.text = text;
    }

    public Notification warn() { warning = true; return this; }
}
