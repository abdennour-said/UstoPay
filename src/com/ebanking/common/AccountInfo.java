package com.ebanking.common;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;

/** Vue d'un compte renvoyée au client (sans le mot de passe). */
public class AccountInfo implements Serializable {
    private static final long serialVersionUID = 1L;

    public String accountNumber;
    public String firstName;
    public String lastName;
    public LocalDate birthDate;
    public String email;
    public String phone;
    public String address;
    public double monthlySalary;
    public double balance;
    public LocalDateTime createdAt;
    /** Soldes des comptes en devises (euro, dollar). */
    public double balanceEur, balanceUsd;
    public AccountStatus status = AccountStatus.ACTIVE;
    /** Motif du blocage / de la clôture. */
    public String statusReason;
    /** Vrai tant que le client utilise le mot de passe provisoire donné par le banquier. */
    public boolean mustChangePassword;
    /** Faux à la première connexion : l'application affiche alors le guide pas à pas. */
    public boolean guideSeen;
    /** Nombre de téléphones autorisés à se connecter avec Face ID (clés d'accès). */
    public int passkeys;

    public double balance(Currency c) {
        switch (c) {
            case EUR: return balanceEur;
            case USD: return balanceUsd;
            default: return balance;
        }
    }

    public boolean frozen() { return status == AccountStatus.FROZEN; }

    public String fullName() { return firstName + " " + lastName; }

    public int age() { return Period.between(birthDate, LocalDate.now()).getYears(); }
}
