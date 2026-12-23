package com.ebanking.server;

import com.ebanking.common.*;
import com.ebanking.common.Currency;

import java.io.*;
import java.nio.file.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Stockage des données de la banque, persisté dans un fichier par sérialisation.
 *
 * Le serveur RMI traite chaque requête dans son propre thread : tous les accès
 * passent par {@link #lock} afin qu'un virement (débit + crédit) soit atomique
 * et qu'aucune mise à jour concurrente ne soit perdue.
 */
public class Database implements Serializable {
    private static final long serialVersionUID = 1L;

    /** Compte tel qu'il est stocké sur le serveur. */
    /** Clé d'accès d'un téléphone (WebAuthn) : la clé privée reste dans le téléphone, protégée par Face ID. */
    public static class Passkey implements Serializable {
        private static final long serialVersionUID = 1L;
        byte[] credentialId;
        byte[] publicKey;      // X.509 (ECDSA P-256)
        String rpId;           // adresse pour laquelle la clé a été créée
        long signCount;
        String device;
        LocalDateTime createdAt, lastUsed;
    }

    public static class Account implements Serializable {
        private static final long serialVersionUID = 1L;
        String number;
        String firstName, lastName, email, phone, address;
        LocalDate birthDate;
        double salary;
        double balance;
        LocalDateTime createdAt;
        byte[] passwordSalt;
        byte[] passwordHash;
        int failedLogins;
        long lockedUntil;
        final List<Transaction> transactions = new ArrayList<>();

        // Champs ajoutés dans la version 2 (null dans un ancien fichier : voir migrate()).
        double balanceEur, balanceUsd;
        AccountStatus status;
        String statusReason;
        List<Beneficiary> beneficiaries;
        /** Mot de passe provisoire donné par le banquier : le client doit le changer à sa première connexion. */
        boolean mustChangePassword;
        /** Le client a vu (ou passé) le guide de découverte de l'application. */
        boolean guideSeen;
        /** Clés d'accès « Face ID » (une par téléphone) : seulement des clés PUBLIQUES. */
        List<Passkey> passkeys = new ArrayList<>();

        double get(Currency c) {
            switch (c) {
                case EUR: return balanceEur;
                case USD: return balanceUsd;
                default: return balance;
            }
        }

        void set(Currency c, double v) {
            v = Math.round(v * 100) / 100.0;
            switch (c) {
                case EUR: balanceEur = v; break;
                case USD: balanceUsd = v; break;
                default: balance = v;
            }
        }

        AccountStatus status() { return status == null ? AccountStatus.ACTIVE : status; }
        String name() { return firstName + " " + lastName; }
    }

    final Map<String, Account> accounts = new LinkedHashMap<>();
    final List<Message> messages = new ArrayList<>();
    final List<CreditRequest> credits = new ArrayList<>();
    ExchangeRates rates = defaultRates();
    long nextId = 1;
    List<StandingOrder> standingOrders = new ArrayList<>();
    List<WithdrawalRequest> withdrawals = new ArrayList<>();
    /** Cartes bancaires (version 3) et leurs numéros complets, qui ne quittent jamais le serveur. */
    List<Card> cards = new ArrayList<>();
    Map<Long, String> cardNumbers = new HashMap<>();
    /** Cryptogrammes (CVV) des cartes : comme les numéros, ils ne sortent du serveur qu'après le mot de passe. */
    Map<Long, String> cardCvvs = new HashMap<>();

    transient Object lock = new Object();
    transient Path file;
    /** Clé AES du fichier (bank.key). */
    transient Vault vault;

    static ExchangeRates defaultRates() {
        ExchangeRates r = new ExchangeRates();
        // Taux indicatifs (DZD pour 1 unité). Modifiables depuis l'espace banquier.
        r.rates.put(Currency.EUR, new double[] {150.10, 152.90});
        r.rates.put(Currency.USD, new double[] {129.20, 131.80});
        return r;
    }

    long newId() { return nextId++; }

    // ------------------------------------------------------------------ persistance

    /**
     * Charge bank.dat en le déchiffrant (AES). Un ancien fichier en clair est lu puis réenregistré chiffré.
     * Un fichier chiffré illisible (clé absente ou fichier modifié) arrête le serveur : on ne l'écrase jamais.
     */
    public static Database load(Path file) {
        Database db = null;
        Vault vault;
        boolean plainFile = false;
        try {
            byte[] bytes = Files.exists(file) ? Files.readAllBytes(file) : null;
            if (bytes != null && Vault.isEncrypted(bytes)) {
                vault = Vault.forData(file, false);
                db = read(vault.decrypt(bytes));
                Log.info("Base déchiffrée : " + db.accounts.size() + " compte(s) depuis " + file);
            } else {
                vault = Vault.forData(file, true);
                if (bytes != null) {
                    plainFile = true;
                    try {
                        db = read(bytes);
                        Log.info("Base en clair chargée : " + db.accounts.size() + " compte(s), elle va être chiffrée");
                    } catch (Exception e) {
                        Log.error("Lecture de " + file + " impossible (" + e.getMessage() + "), nouvelle base créée.");
                    }
                }
            }
        } catch (IOException | ClassNotFoundException e) {
            throw new IllegalStateException("Données illisibles (" + file + ") : " + e.getMessage(), e);
        }
        if (db == null) db = new Database();
        db.migrate();
        db.lock = new Object();
        db.file = file;
        db.vault = vault;
        if (plainFile) db.save(); // conversion immédiate : plus aucune donnée en clair sur le disque
        return db;
    }

    private static Database read(byte[] plain) throws IOException, ClassNotFoundException {
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(plain))) {
            return (Database) in.readObject();
        }
    }

    /** Initialise les champs absents d'un fichier enregistré par une version précédente. */
    private void migrate() {
        for (Account a : accounts.values()) if (a.passkeys == null) a.passkeys = new ArrayList<>();
        if (standingOrders == null) standingOrders = new ArrayList<>();
        if (withdrawals == null) withdrawals = new ArrayList<>();
        if (cards == null) cards = new ArrayList<>();
        if (cardNumbers == null) cardNumbers = new HashMap<>();
        if (cardCvvs == null) cardCvvs = new HashMap<>();
        for (Account a : accounts.values()) {
            if (a.beneficiaries == null) a.beneficiaries = new ArrayList<>();
            if (a.status == null) a.status = AccountStatus.ACTIVE;
        }
    }

    /** Chiffre, écrit dans un fichier temporaire puis le renomme : jamais de fichier à moitié écrit. Appeler sous lock. */
    void save() {
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            ByteArrayOutputStream plain = new ByteArrayOutputStream();
            try (ObjectOutputStream out = new ObjectOutputStream(plain)) {
                out.writeObject(this);
            }
            Files.write(tmp, vault.encrypt(plain.toByteArray())); // AES-256-GCM, IV neuf à chaque fois
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Log.error("Sauvegarde impossible : " + e.getMessage());
        }
    }
}
