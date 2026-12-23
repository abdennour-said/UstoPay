package com.ebanking.common;

/** Erreur métier (solde insuffisant, compte inconnu, ...) transmise au client par RMI. */
public class BankException extends Exception {
    private static final long serialVersionUID = 1L;
    public BankException(String message) { super(message); }
}
