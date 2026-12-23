package com.ebanking.common;

import java.rmi.Remote;
import java.rmi.RemoteException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Interface distante (middleware RMI) exposée par le serveur UstoPay.
 *
 * Chaque appel RMI est exécuté par le serveur dans un thread distinct :
 * l'implémentation est donc thread-safe (voir Database).
 *
 * Les opérations client sont protégées par un jeton de session obtenu à la connexion ;
 * les opérations banquier par un jeton banquier.
 */
// [RMI] Interface distante = le CONTRAT entre client et serveur (partagée dans common/).
//       - extends Remote : ses méthodes peuvent être appelées depuis une autre JVM ;
//       - chaque méthode déclare RemoteException : un appel réseau peut toujours échouer ;
//       - paramètres et résultats doivent être Serializable (ils voyagent par copie).
//       Le serveur l'implémente (BankServiceImpl) ; le client ne connaît que cette interface (via le stub).
public interface BankService extends Remote {

    // [RMI] Nom sous lequel le service est publié (rebind) puis recherché (lookup).
    String SERVICE_NAME = "EBankingService";
    int DEFAULT_PORT = 1099;
    /** Au-delà de ce montant, un retrait doit être validé par le banquier. */
    double LARGE_WITHDRAWAL = 100_000;

    // ---------- 1. Ouverture de compte ----------
    /** Crée un compte et renvoie son numéro unique de 14 chiffres. */
    String openAccount(RegistrationData data) throws RemoteException, BankException;

    // ---------- Authentification client ----------
    String login(String accountNumber, String password) throws RemoteException, BankException;
    void logout(String token) throws RemoteException;
    void changePassword(String token, String oldPassword, String newPassword) throws RemoteException, BankException;

    // ---------- 2. Consultation ----------
    AccountInfo getAccount(String token) throws RemoteException, BankException;
    List<Transaction> getStatement(String token) throws RemoteException, BankException;
    void updateProfile(String token, String email, String phone, String address, double salary)
            throws RemoteException, BankException;

    // Opérations d'argent du client (versement, retrait, virement, change, crédit, virement permanent,
    // retrait important) : {@code password} est le mot de passe du client, vérifié par le serveur à chaque
    // opération (5 erreurs → compte bloqué 60 s, comme à la connexion).

    // ---------- 3. Versement / Retrait ----------
    /**
     * Versement : crée une demande en attente. Le compte n'est crédité que lorsque le banquier a reçu l'argent au guichet
     * et valide la demande (decideWithdrawal) ; le client est prévenu par rappel RMI.
     */
    WithdrawalRequest deposit(String token, String password, double amount, String label) throws RemoteException, BankException;
    Transaction withdraw(String token, String password, double amount, String label) throws RemoteException, BankException;

    // ---------- 4. Virement ----------
    /** Renvoie le nom du titulaire d'un compte (pour confirmer le bénéficiaire avant un virement). */
    String lookupHolder(String token, String accountNumber) throws RemoteException, BankException;
    Transaction transfer(String token, String password, String toAccount, double amount, String label)
            throws RemoteException, BankException;

    // ---------- 5. Taux de change ----------
    ExchangeRates getExchangeRates() throws RemoteException;

    // ---------- 6. Crédit ----------
    /** Simule un crédit sans l'enregistrer (statut PREVIEW). */
    CreditRequest simulateCredit(String token, double amount, int months) throws RemoteException, BankException;
    /** Dépose une demande : elle est évaluée (âge, 30 % du salaire) et, si acceptée, le montant est versé. */
    CreditRequest requestCredit(String token, String password, double amount, int months) throws RemoteException, BankException;
    List<CreditRequest> getMyCredits(String token) throws RemoteException, BankException;

    // ---------- Messagerie client ↔ banquier ----------
    List<Message> getMessages(String token) throws RemoteException, BankException;
    void sendMessage(String token, String text) throws RemoteException, BankException;
    /** Nombre de messages du banquier non encore lus par le client. */
    int unreadMessages(String token) throws RemoteException, BankException;

    // ---------- Notifications en temps réel (rappels RMI) ----------
    /**
     * Abonne l'objet distant du client (ou du banquier) aux événements de sa session.
     * Le serveur appellera {@link BankListener#onEvent} dès qu'un événement le concerne.
     */
    void subscribe(String token, BankListener listener) throws RemoteException, BankException;
    void unsubscribe(String token) throws RemoteException;

    // ---------- Comptes en devises ----------
    /** Change un montant entre les comptes DZD / EUR / USD du client, au cours de la banque. */
    Transaction exchange(String token, String password, Currency from, Currency to, double amount) throws RemoteException, BankException;

    // ---------- Bénéficiaires et virements permanents ----------
    List<Beneficiary> getBeneficiaries(String token) throws RemoteException, BankException;
    Beneficiary addBeneficiary(String token, String accountNumber, String nickname) throws RemoteException, BankException;
    void removeBeneficiary(String token, long id) throws RemoteException, BankException;
    List<StandingOrder> getStandingOrders(String token) throws RemoteException, BankException;
    /** @param occurrences nombre de mois (0 = sans limite) ; la 1re exécution a lieu à {@code firstDate}. */
    StandingOrder createStandingOrder(String token, String password, String toAccount, double amount, String label,
                                      LocalDate firstDate, int occurrences) throws RemoteException, BankException;
    void cancelStandingOrder(String token, long id) throws RemoteException, BankException;

    // ---------- Échéancier de crédit ----------
    List<Installment> getSchedule(String token, long creditId) throws RemoteException, BankException;
    /** Rembourse tout le capital restant dû d'un crédit en cours. */
    CreditRequest repayEarly(String token, String password, long creditId) throws RemoteException, BankException;

    // ---------- Retraits importants ----------
    WithdrawalRequest requestWithdrawal(String token, String password, double amount, String label) throws RemoteException, BankException;
    List<WithdrawalRequest> getMyWithdrawalRequests(String token) throws RemoteException, BankException;

    // ---------- Cartes bancaires ----------
    List<Card> getMyCards(String token) throws RemoteException, BankException;
    /** Demande une carte de la gamme choisie : le banquier l'accepte ou la refuse. */
    Card requestCard(String token, Card.Tier tier) throws RemoteException, BankException;
    /** Blocage temporaire (ou déblocage) par le client. */
    void setCardBlocked(String token, long cardId, boolean blocked) throws RemoteException, BankException;
    /** Opposition définitive (perte, vol) : la carte est annulée. */
    void reportCardLost(String token, long cardId) throws RemoteException, BankException;
    /** Plafonds mensuels et options de paiement (en ligne, sans contact). */
    void setCardSettings(String token, long cardId, double paymentLimit, double withdrawalLimit,
                         boolean onlinePayments, boolean contactless) throws RemoteException, BankException;

    // ---------- Espace banquier ----------
    String bankerLogin(String password) throws RemoteException, BankException;
    List<AccountInfo> listAccounts(String bankerToken) throws RemoteException, BankException;
    List<Transaction> getStatementOf(String bankerToken, String accountNumber) throws RemoteException, BankException;
    List<Message> getConversation(String bankerToken, String accountNumber) throws RemoteException, BankException;
    void replyMessage(String bankerToken, String accountNumber, String text) throws RemoteException, BankException;
    /** Nombre de messages client non lus, par numéro de compte. */
    Map<String, Integer> unreadByAccount(String bankerToken) throws RemoteException, BankException;
    List<CreditRequest> listCreditRequests(String bankerToken) throws RemoteException, BankException;
    void setExchangeRate(String bankerToken, Currency currency, double buy, double sell)
            throws RemoteException, BankException;

    BankStats getStats(String bankerToken) throws RemoteException, BankException;
    /** Valide ou refuse une demande d'ouverture de compte (le motif du refus est communiqué au client). */
    String decideAccount(String bankerToken, String accountNumber, boolean approve, String note)
            throws RemoteException, BankException;
    /**
     * Nouveau mot de passe provisoire pour un client (mot de passe oublié, ou provisoire perdu). Renvoyé une seule fois
     * au banquier ; le client devra le changer à sa prochaine connexion. Ses sessions et ses clés Face ID sont retirées.
     */
    String resetPassword(String bankerToken, String accountNumber) throws RemoteException, BankException;
    /** Bloque, débloque ou clôture un compte (la clôture exige des soldes nuls). */
    void setAccountStatus(String bankerToken, String accountNumber, AccountStatus status, String reason)
            throws RemoteException, BankException;
    /** Versement ou retrait au guichet, dans n'importe quelle devise. */
    Transaction counterOperation(String bankerToken, String accountNumber, Currency currency, double amount,
                                 boolean deposit, String label) throws RemoteException, BankException;
    List<WithdrawalRequest> listWithdrawalRequests(String bankerToken) throws RemoteException, BankException;
    void decideWithdrawal(String bankerToken, long id, boolean approve, String note) throws RemoteException, BankException;
    List<CreditRequest> getCreditsOf(String bankerToken, String accountNumber) throws RemoteException, BankException;
    List<Installment> getScheduleOf(String bankerToken, long creditId) throws RemoteException, BankException;

    /** Toutes les cartes et demandes de cartes (les plus récentes d'abord). */
    List<Card> listCards(String bankerToken) throws RemoteException, BankException;
    /** Accepte (la cotisation est débitée, la carte est émise) ou refuse une demande de carte. */
    void decideCard(String bankerToken, long cardId, boolean approve, String note) throws RemoteException, BankException;
    /** Blocage ou déblocage d'une carte par la banque. */
    void bankerSetCardBlocked(String bankerToken, long cardId, boolean blocked, String reason) throws RemoteException, BankException;

    // ---------- Cartes : détails et paiement ----------
    /**
     * Numéro complet, date de validité et CVV d'une carte du client, après vérification de son mot de passe.
     * Le numéro complet ne quitte le serveur que par cet appel.
     */
    CardDetails revealCard(String token, String password, long cardId) throws RemoteException, BankException;

    // ---------- Guide de découverte ----------
    /** Le client a terminé ou passé le guide pas à pas : il ne s'affichera plus à la connexion. */
    void markGuideSeen(String token) throws RemoteException, BankException;

    // ---------- Connexion avec Face ID (clés d'accès WebAuthn, version web) ----------
    // Les données binaires voyagent en base64url. La clé privée ne quitte jamais le téléphone :
    // le serveur garde la clé publique et vérifie la signature d'un défi aléatoire à usage unique.
    /** 1re étape de l'activation : vérifie le mot de passe et renvoie un défi (valable 2 min). */
    String passkeyRegistrationChallenge(String token, String password) throws RemoteException, BankException;
    /** 2e étape : enregistre la clé publique créée par le téléphone. @param origin adresse du site (https://…) */
    void registerPasskey(String token, String clientDataJSON, String attestationObject, String origin, String device)
            throws RemoteException, BankException;
    /** Défi de connexion pour ce compte (valable 2 min, à usage unique). */
    String passkeyLoginChallenge(String accountNumber) throws RemoteException, BankException;
    /** Connexion sans mot de passe : vérifie la signature Face ID et renvoie un jeton de session. */
    String loginWithPasskey(String accountNumber, String credentialId, String clientDataJSON, String authenticatorData,
                            String signature, String origin) throws RemoteException, BankException;
    /** Désactive Face ID sur tous les téléphones du client. */
    void removePasskeys(String token) throws RemoteException, BankException;

    // ---------- Assistant IA (gpt-oss-120b via Groq, appelé par le serveur) ----------
    /**
     * Envoie un message à l'assistant du client ou du banquier (selon le jeton). L'assistant consulte
     * les données avec les droits de cette session ; les opérations sont renvoyées comme actions à confirmer.
     */
    AssistantReply askAssistant(String token, String message) throws RemoteException, BankException;
    /**
     * Confirme (exécute) ou annule une action préparée par l'assistant ; renvoie le résultat à afficher.
     * Pour une opération d'argent du client ({@link AssistantAction#needsPassword}), {@code password} est son
     * mot de passe : il est vérifié par le serveur et n'est jamais transmis au modèle d'IA. Sinon : null.
     */
    String answerAssistantAction(String token, long actionId, boolean confirm, String password) throws RemoteException, BankException;
    /** Efface la conversation avec l'assistant (nouvelle conversation). */
    void resetAssistant(String token) throws RemoteException, BankException;
}
