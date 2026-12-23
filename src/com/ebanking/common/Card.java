package com.ebanking.common;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Carte bancaire d'un client. Elle est d'abord demandée en ligne (PENDING),
 * puis acceptée ou refusée par le banquier. Le numéro complet ne quitte jamais le serveur :
 * les clients et le banquier reçoivent un numéro masqué (•••• 4242).
 */
// [RMI] Serializable : l'objet est copié en octets pour voyager entre serveur et client (passage par valeur).
public class Card implements Serializable {
    private static final long serialVersionUID = 1L; // [RMI] version de la classe, identique côté client et serveur

    public enum Tier {
        //            nom       cotisation  salaire min  plafond paiement  plafond retrait
        CLASSIC("Classic",      1_500,        0,          100_000,          30_000),
        GOLD("Gold",            4_000,       80_000,      300_000,          60_000),
        PLATINUM("Platinum",    9_000,      150_000,      600_000,         100_000),
        BLACK("Black",         20_000,      300_000,    1_500_000,         200_000);

        public final String label;
        /** Cotisation annuelle, débitée quand la carte est accordée. */
        public final double annualFee;
        /** Salaire mensuel net minimum pour demander la carte. */
        public final double minSalary;
        /** Plafonds maximum (mensuels) autorisés pour cette gamme. */
        public final double maxPayment, maxWithdrawal;

        Tier(String label, double annualFee, double minSalary, double maxPayment, double maxWithdrawal) {
            this.label = label;
            this.annualFee = annualFee;
            this.minSalary = minSalary;
            this.maxPayment = maxPayment;
            this.maxWithdrawal = maxWithdrawal;
        }
    }

    public enum Status {
        PENDING("En attente"), ACTIVE("Active"), BLOCKED("Bloquée"), REJECTED("Refusée"), CANCELLED("Opposée");
        public final String label;
        Status(String label) { this.label = label; }
    }

    public long id;
    public String accountNumber;
    public String clientName;
    public Tier tier;
    public Status status = Status.PENDING;
    /** Numéro masqué pour l'affichage (le numéro complet reste sur le serveur). */
    public String maskedNumber;
    public LocalDate expiry;
    public LocalDateTime requestedAt, decidedAt;
    /** Motif du banquier (refus, blocage). */
    public String note;
    /** true si la carte a été bloquée par la banque (le client ne peut pas la débloquer lui-même). */
    public boolean blockedByBank;

    /** Plafonds mensuels choisis par le client et options d'utilisation. */
    public double paymentLimit, withdrawalLimit;
    public boolean onlinePayments = true, contactless = true;

    /** Montant déjà payé avec la carte pendant le mois en cours (comparé au plafond de paiement). */
    public double paidThisMonth;
    /** Mois auquel se rapporte paidThisMonth (« 2026-12 ») : remis à zéro au changement de mois. */
    public String usageMonth;

    /** Informations renseignées pour le banquier lors de l'examen d'une demande. */
    public double clientSalary, clientBalance;

    public boolean usable() { return status == Status.ACTIVE; }

    /** Carte encore détenue par le client (active ou bloquée). */
    public boolean held() { return status == Status.ACTIVE || status == Status.BLOCKED; }

    public String expiryText() {
        return expiry == null ? "" : String.format("%02d/%02d", expiry.getMonthValue(), expiry.getYear() % 100);
    }

    public Card copy() {
        Card c = new Card();
        c.id = id; c.accountNumber = accountNumber; c.clientName = clientName; c.tier = tier; c.status = status;
        c.maskedNumber = maskedNumber; c.expiry = expiry; c.requestedAt = requestedAt; c.decidedAt = decidedAt;
        c.note = note; c.blockedByBank = blockedByBank; c.paymentLimit = paymentLimit; c.withdrawalLimit = withdrawalLimit;
        c.onlinePayments = onlinePayments; c.contactless = contactless;
        c.paidThisMonth = paidThisMonth; c.usageMonth = usageMonth;
        return c;
    }
}
