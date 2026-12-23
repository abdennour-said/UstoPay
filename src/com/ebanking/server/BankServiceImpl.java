package com.ebanking.server;

import com.ebanking.common.*;
import com.ebanking.server.Database.Account;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.rmi.RemoteException;
import java.rmi.server.RMIClientSocketFactory;
import java.rmi.server.RMIServerSocketFactory;
import java.rmi.server.UnicastRemoteObject;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.*;
import com.ebanking.common.Currency;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Implémentation du service bancaire.
 *
 * RMI exécute les appels de plusieurs clients en parallèle (un thread par connexion) :
 * chaque méthode qui lit ou modifie des données prend {@code db.lock}.
 */
// [RMI] implements BankService : contient le vrai code des méthodes du contrat.
//       extends UnicastRemoteObject : l'objet est exporté automatiquement (accessible par le réseau).
public class BankServiceImpl extends UnicastRemoteObject implements BankService {
    private static final long serialVersionUID = 1L;

    // Règles métier
    static final double CREDIT_SALARY_RATIO = 0.30;   // mensualités ≤ 30 % du salaire
    static final int CREDIT_MIN_AGE = 18;
    static final int CREDIT_MAX_AGE_AT_END = 70;      // le crédit doit être remboursé avant 70 ans
    static final int CREDIT_MIN_MONTHS = 6, CREDIT_MAX_MONTHS = 240;
    static final double CREDIT_MIN_AMOUNT = 10_000;
    static final double MAX_OPERATION = 50_000_000;
    static final long SESSION_TIMEOUT_MS = 30 * 60 * 1000L;
    static final int MAX_FAILED_LOGINS = 5;
    static final long LOCK_MS = 60_000;

    private final Database db;
    private final String bankerPassword;
    private final SecureRandom random = new SecureRandom();

    private static class Session {
        final String account; // null pour une session banquier
        volatile long lastSeen = System.currentTimeMillis();
        Session(String account) { this.account = account; }
    }

    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    final Notifier notifier = new Notifier();

    public BankServiceImpl(Database db, String bankerPassword) throws RemoteException {
        this(db, bankerPassword, null, null);
    }

    /** [RMI/SSL] Avec des fabriques SSL : l'objet n'accepte que des connexions TLS chiffrées. */
    public BankServiceImpl(Database db, String bankerPassword, RMIClientSocketFactory csf, RMIServerSocketFactory ssf)
            throws RemoteException {
        super(0, csf, ssf); // [RMI] exporte l'objet sur un port libre (en SSL) et prépare son stub
        this.db = db;
        this.bankerPassword = bankerPassword;
        this.assistant = new Assistant(this, new AiClient(db.file == null ? java.nio.file.Paths.get("data", "bank.dat") : db.file));
    }

    /** Assistant IA (gpt-oss-120b via Groq) : voir Assistant.java. */
    private final Assistant assistant;

    // =================================================================== ouverture

    @Override
    public String openAccount(RegistrationData d) throws BankException {
        if (d == null) throw new BankException("Données manquantes.");
        String first = clean(d.firstName), last = clean(d.lastName);
        if (first.isEmpty() || last.isEmpty()) throw new BankException("Le nom et le prénom sont obligatoires.");
        if (d.birthDate == null) throw new BankException("La date de naissance est obligatoire.");
        int age = Period.between(d.birthDate, LocalDate.now()).getYears();
        if (d.birthDate.isAfter(LocalDate.now()) || age > 120) throw new BankException("Date de naissance invalide.");
        if (age < 18) throw new BankException("Il faut avoir au moins 18 ans pour ouvrir un compte.");
        String email = clean(d.email);
        if (!email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) throw new BankException("Adresse e-mail invalide.");
        String phone = Format.digits(d.phone);
        if (phone.length() < 9 || phone.length() > 13) throw new BankException("Numéro de téléphone invalide.");
        if (d.monthlySalary < 0 || Double.isNaN(d.monthlySalary)) throw new BankException("Salaire invalide.");

        synchronized (db.lock) {
            Account a = new Account();
            a.number = newAccountNumber();
            a.firstName = capitalize(first);
            a.lastName = last.toUpperCase(Locale.FRENCH);
            a.birthDate = d.birthDate;
            a.email = email;
            a.phone = phone;
            a.address = clean(d.address);
            a.salary = d.monthlySalary;
            a.createdAt = LocalDateTime.now();
            // Pas de mot de passe à l'inscription : le banquier en donne un provisoire à la validation.
            a.passwordSalt = new byte[16];
            random.nextBytes(a.passwordSalt);
            a.passwordHash = hash(temporaryPassword(), a.passwordSalt);
            // Le compte attend la validation du banquier (decideAccount) : connexion impossible d'ici là.
            a.status = AccountStatus.PENDING;
            a.beneficiaries = new ArrayList<>();
            db.accounts.put(a.number, a);

            db.save();
            Log.info("Demande d'ouverture de compte : " + a.number + " (" + a.firstName + " " + a.lastName + ")");
            notifier.toBankers(new Notification(Notification.Kind.NEW_ACCOUNT, a.number,
                    "Nouvelle demande d'ouverture", a.name() + " demande l'ouverture d'un compte."));
            return a.number;
        }
    }

    /** 13 chiffres aléatoires + 1 chiffre de contrôle (Luhn) = 14 chiffres, unique. Appeler sous lock. */
    private String newAccountNumber() {
        while (true) {
            StringBuilder b = new StringBuilder();
            b.append(1 + random.nextInt(9));
            for (int i = 0; i < 12; i++) b.append(random.nextInt(10));
            b.append(luhnDigit(b.toString()));
            String n = b.toString();
            if (!db.accounts.containsKey(n)) return n;
        }
    }

    static int luhnDigit(String body) {
        int sum = 0;
        boolean dbl = true;
        for (int i = body.length() - 1; i >= 0; i--) {
            int d = body.charAt(i) - '0';
            if (dbl) { d *= 2; if (d > 9) d -= 9; }
            sum += d;
            dbl = !dbl;
        }
        return (10 - sum % 10) % 10;
    }

    // =================================================================== authentification

    @Override
    public String login(String accountNumber, String password) throws BankException {
        String n = Format.digits(accountNumber);
        // [RMI] Plusieurs clients appellent en même temps (un thread RMI par appel) :
        //       le verrou garantit qu'une seule opération modifie les données à la fois.
        synchronized (db.lock) {
            Account a = db.accounts.get(n);
            // [RMI] BankException est sérialisable : RMI la renvoie au client, qui affiche le message.
            if (a == null) throw new BankException("Numéro de compte ou mot de passe incorrect.");
            if (a.status() == AccountStatus.PENDING)
                throw new BankException("Votre demande d'ouverture de compte est en cours d'examen par la banque. "
                        + "Vous pourrez vous connecter dès qu'elle sera validée.");
            if (a.status() == AccountStatus.REJECTED)
                throw new BankException("Votre demande d'ouverture de compte a été refusée par la banque" + reasonSuffix(a) + ".");
            if (a.status() == AccountStatus.CLOSED)
                throw new BankException("Ce compte a été clôturé par la banque" + reasonSuffix(a) + ".");
            long now = System.currentTimeMillis();
            if (a.lockedUntil > now) {
                long s = (a.lockedUntil - now + 999) / 1000;
                throw new BankException("Trop de tentatives. Réessayez dans " + s + " s.");
            }
            if (password == null || !MessageDigest.isEqual(hash(password, a.passwordSalt), a.passwordHash)) {
                a.failedLogins++;
                if (a.failedLogins >= MAX_FAILED_LOGINS) {
                    a.failedLogins = 0;
                    a.lockedUntil = now + LOCK_MS;
                    Log.info("Compte " + n + " verrouillé 60 s après " + MAX_FAILED_LOGINS + " échecs");
                }
                throw new BankException("Numéro de compte ou mot de passe incorrect.");
            }
            a.failedLogins = 0;
            String token = newToken();
            sessions.put(token, new Session(n));
            Log.info("Connexion du client " + n);
            return token;
        }
    }

    @Override
    public void logout(String token) {
        Session s = token == null ? null : sessions.remove(token);
        if (token != null) notifier.unsubscribe(token);
        assistant.forget(token);
        if (s != null) Log.info("Déconnexion " + (s.account == null ? "banquier" : s.account));
    }

    @Override
    public void changePassword(String token, String oldPassword, String newPassword) throws BankException {
        synchronized (db.lock) {
            Account a = account(token, false);
            if (oldPassword == null || !MessageDigest.isEqual(hash(oldPassword, a.passwordSalt), a.passwordHash))
                throw new BankException("Le mot de passe actuel est incorrect.");
            checkPassword(newPassword);
            if (newPassword.equals(oldPassword))
                throw new BankException("Choisissez un mot de passe différent de l'actuel.");
            random.nextBytes(a.passwordSalt);
            a.passwordHash = hash(newPassword, a.passwordSalt);
            a.mustChangePassword = false;
            db.save();
            Log.info("Mot de passe modifié pour " + a.number);
        }
    }

    // =================================================================== consultation

    @Override
    public AccountInfo getAccount(String token) throws BankException {
        synchronized (db.lock) { return info(account(token, false)); }
    }

    @Override
    public List<Transaction> getStatement(String token) throws BankException {
        synchronized (db.lock) {
            List<Transaction> l = new ArrayList<>(account(token).transactions);
            Collections.reverse(l); // plus récentes en premier
            return l;
        }
    }

    @Override
    public void updateProfile(String token, String email, String phone, String address, double salary)
            throws BankException {
        String e = clean(email);
        if (!e.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) throw new BankException("Adresse e-mail invalide.");
        String p = Format.digits(phone);
        if (p.length() < 9 || p.length() > 13) throw new BankException("Numéro de téléphone invalide.");
        if (salary < 0 || Double.isNaN(salary)) throw new BankException("Salaire invalide.");
        synchronized (db.lock) {
            Account a = account(token);
            a.email = e;
            a.phone = p;
            a.address = clean(address);
            a.salary = salary;
            db.save();
            Log.info("Profil mis à jour : " + a.number);
        }
    }

    // =================================================================== versement / retrait

    @Override
    public WithdrawalRequest deposit(String token, String password, double amount, String label) throws BankException {
        verifyPassword(token, password); // mot de passe exigé pour toute opération d'argent
        checkAmount(amount);
        synchronized (db.lock) {
            Account a = account(token);
            requireActive(a);
            // L'argent ne peut pas apparaître d'un clic : la demande attend que le banquier reçoive l'argent au guichet.
            for (WithdrawalRequest w : db.withdrawals)
                if (w.deposit && w.accountNumber.equals(a.number) && w.status == WithdrawalRequest.Status.PENDING)
                    throw new BankException("Un versement est déjà en attente : remettez d'abord l'argent au guichet.");
            WithdrawalRequest w = new WithdrawalRequest();
            w.id = db.newId();
            w.deposit = true;
            w.accountNumber = a.number;
            w.clientName = a.name();
            w.amount = amount;
            w.label = orDefault(label, "Versement");
            w.date = LocalDateTime.now();
            db.withdrawals.add(w);
            db.save();
            Log.info("Demande de versement " + w.id + " de " + Format.money(amount) + " par " + a.number);
            notifier.toBankers(new Notification(Notification.Kind.WITHDRAWAL_REQUEST, a.number,
                    "Versement à valider", a.name() + " va déposer " + Format.money(amount) + " au guichet."));
            return w;
        }
    }

    @Override
    public Transaction withdraw(String token, String password, double amount, String label) throws BankException {
        verifyPassword(token, password); // mot de passe exigé pour toute opération d'argent
        checkAmount(amount);
        if (amount > LARGE_WITHDRAWAL)
            throw new BankException("Un retrait de plus de " + Format.money(LARGE_WITHDRAWAL) + " doit être validé par le banquier.");
        synchronized (db.lock) {
            Account a = account(token);
            requireActive(a);
            if (amount > a.balance + 1e-9)
                throw new BankException("Solde insuffisant. Disponible : " + Format.money(a.balance) + ".");
            Transaction t = addTransaction(a, Transaction.Type.WITHDRAWAL, -amount, orDefault(label, "Retrait"), null, null);
            db.save();
            Log.info("Retrait de " + Format.money(amount) + " sur " + a.number);
            return t;
        }
    }

    // =================================================================== virement

    @Override
    public String lookupHolder(String token, String accountNumber) throws BankException {
        synchronized (db.lock) {
            account(token);
            Account b = opened(Format.digits(accountNumber));
            if (b == null) throw new BankException("Aucun compte ne porte ce numéro.");
            if (b.status() == AccountStatus.CLOSED) throw new BankException("Ce compte est clôturé.");
            return b.firstName + " " + b.lastName.charAt(0) + ".";
        }
    }

    @Override
    public Transaction transfer(String token, String password, String toAccount, double amount, String label) throws BankException {
        verifyPassword(token, password); // mot de passe exigé pour toute opération d'argent
        checkAmount(amount);
        String to = Format.digits(toAccount);
        synchronized (db.lock) { // débit et crédit dans la même section critique : virement atomique
            Account from = account(token);
            requireActive(from);
            Transaction out = doTransfer(from, to, amount, orDefault(label, "Virement"));
            db.save();
            return out;
        }
    }

    /** Débit + crédit (appeler sous lock). Utilisé par les virements et les virements permanents. */
    private Transaction doTransfer(Account from, String to, double amount, String motif) throws BankException {
        Account dest = opened(to);
        if (dest == null) throw new BankException("Le compte bénéficiaire " + Format.account(to) + " n'existe pas.");
        if (dest == from) throw new BankException("Vous ne pouvez pas faire un virement vers votre propre compte.");
        if (dest.status() == AccountStatus.CLOSED) throw new BankException("Le compte bénéficiaire est clôturé.");
        if (amount > from.balance + 1e-9)
            throw new BankException("Solde insuffisant. Disponible : " + Format.money(from.balance) + ".");
        Transaction out = addTransaction(from, Transaction.Type.TRANSFER_OUT, -amount, motif, dest.number, dest.name());
        addTransaction(dest, Transaction.Type.TRANSFER_IN, amount, motif, from.number, from.name());
        Log.info("Virement de " + Format.money(amount) + " : " + from.number + " → " + dest.number);
        // [RMI] Rappel (callback) : le serveur appelle le client destinataire pour l'avertir en temps réel.
        notifier.toClient(dest.number, new Notification(Notification.Kind.TRANSFER_IN, dest.number,
                "Virement reçu", Format.money(amount) + " de " + from.name() + " · " + motif));
        return out;
    }

    // =================================================================== change

    @Override
    public ExchangeRates getExchangeRates() {
        synchronized (db.lock) { return db.rates.copy(); }
    }

    // =================================================================== crédit

    /*
     * Financement islamique « Qard Hassan » (prêt bienveillant) : aucun intérêt (riba).
     * Le client rembourse exactement le montant emprunté, réparti en mensualités égales.
     */
    static double annualRateFor(int months) { return 0; }

    static double monthlyPayment(double amount, int months, double annualRate) {
        return amount / months;
    }

    static double maxAmount(double payment, int months, double annualRate) {
        return payment <= 0 ? 0 : payment * months;
    }

    /** Évalue une demande selon l'âge du client à la date de la demande et son salaire. Appeler sous lock. */
    private CreditRequest evaluate(Account a, double amount, int months) throws BankException {
        if (Double.isNaN(amount) || amount <= 0) throw new BankException("Montant invalide.");
        if (months < CREDIT_MIN_MONTHS || months > CREDIT_MAX_MONTHS)
            throw new BankException("La durée doit être comprise entre " + CREDIT_MIN_MONTHS + " et " + CREDIT_MAX_MONTHS + " mois.");

        CreditRequest c = new CreditRequest();
        c.accountNumber = a.number;
        c.clientName = a.firstName + " " + a.lastName;
        c.date = LocalDateTime.now();
        c.amount = amount;
        c.months = months;
        c.annualRate = annualRateFor(months);
        c.monthlyPayment = monthlyPayment(amount, months, c.annualRate);
        c.totalCost = 0; // Qard Hassan : aucun intérêt
        c.ageAtRequest = Period.between(a.birthDate, LocalDate.now()).getYears();
        c.salary = a.salary;
        c.existingPayments = runningPayments(a.number);
        c.maxMonthlyPayment = CREDIT_SALARY_RATIO * a.salary;
        c.maxAmount = maxAmount(Math.max(0, c.maxMonthlyPayment - c.existingPayments), months, c.annualRate);

        double ageAtEnd = c.ageAtRequest + months / 12.0;
        if (c.ageAtRequest < CREDIT_MIN_AGE) {
            refuse(c, "Vous devez avoir au moins " + CREDIT_MIN_AGE + " ans.");
        } else if (ageAtEnd > CREDIT_MAX_AGE_AT_END) {
            int maxMonths = (CREDIT_MAX_AGE_AT_END - c.ageAtRequest) * 12;
            refuse(c, "À " + c.ageAtRequest + " ans, le crédit doit être remboursé avant " + CREDIT_MAX_AGE_AT_END
                    + " ans" + (maxMonths >= CREDIT_MIN_MONTHS ? " : durée maximale " + maxMonths + " mois." : "."));
        } else if (a.salary <= 0) {
            refuse(c, "Un salaire mensuel est nécessaire pour obtenir un crédit.");
        } else if (amount < CREDIT_MIN_AMOUNT) {
            refuse(c, "Le montant minimum est de " + Format.money(CREDIT_MIN_AMOUNT) + ".");
        } else if (c.existingPayments + c.monthlyPayment > c.maxMonthlyPayment + 0.005) {
            refuse(c, "La mensualité (" + Format.money(c.monthlyPayment) + ") dépasse 30 % de votre salaire"
                    + (c.existingPayments > 0 ? " avec vos crédits en cours" : "")
                    + ". Montant maximum sur " + months + " mois : " + Format.money(Math.floor(c.maxAmount)) + ".");
        } else {
            c.status = CreditRequest.Status.PREVIEW;
            c.reason = "Mensualité de " + Format.money(c.monthlyPayment) + ", soit "
                    + String.format("%.1f", c.debtRatio() * 100).replace('.', ',') + " % de votre salaire.";
        }
        return c;
    }

    private static void refuse(CreditRequest c, String reason) {
        c.status = CreditRequest.Status.REFUSED;
        c.reason = reason;
    }

    /** Mensualités des crédits acceptés encore en cours de remboursement. */
    private double runningPayments(String account) {
        double sum = 0;
        LocalDateTime now = LocalDateTime.now();
        for (CreditRequest c : db.credits)
            if (c.accountNumber.equals(account) && c.isRunning() && c.date.plusMonths(c.months).isAfter(now))
                sum += c.monthlyPayment;
        return sum;
    }

    @Override
    public CreditRequest simulateCredit(String token, double amount, int months) throws BankException {
        synchronized (db.lock) { return evaluate(account(token), amount, months); }
    }

    @Override
    public CreditRequest requestCredit(String token, String password, double amount, int months) throws BankException {
        verifyPassword(token, password); // mot de passe exigé pour toute opération d'argent
        synchronized (db.lock) {
            Account a = account(token);
            requireActive(a);
            CreditRequest c = evaluate(a, amount, months);
            c.id = db.newId();
            if (c.status == CreditRequest.Status.PREVIEW) {
                c.status = CreditRequest.Status.ACCEPTED;
                c.reason = "Crédit accordé. " + c.reason;
                addTransaction(a, Transaction.Type.CREDIT, amount,
                        "Crédit n°" + c.id + " – " + months + " mois, sans intérêts",
                        null, null);
            }
            db.credits.add(c);
            db.save();
            Log.info("Demande de crédit " + c.id + " de " + a.number + " : " + Format.money(amount)
                    + " / " + months + " mois → " + c.status);
            return c;
        }
    }

    @Override
    public List<CreditRequest> getMyCredits(String token) throws BankException {
        synchronized (db.lock) {
            Account a = account(token);
            List<CreditRequest> l = new ArrayList<>();
            for (CreditRequest c : db.credits) if (c.accountNumber.equals(a.number)) l.add(withRemaining(c));
            Collections.reverse(l);
            return l;
        }
    }

    // =================================================================== messagerie

    @Override
    public List<Message> getMessages(String token) throws BankException {
        synchronized (db.lock) {
            Account a = account(token);
            List<Message> l = conversation(a.number);
            boolean changed = false;
            for (Message m : db.messages)
                if (m.accountNumber.equals(a.number) && m.fromBanker && !m.read) { m.read = true; changed = true; }
            if (changed) db.save();
            return l;
        }
    }

    @Override
    public void sendMessage(String token, String text) throws BankException {
        String t = clean(text);
        if (t.isEmpty()) throw new BankException("Message vide.");
        if (t.length() > 2000) throw new BankException("Message trop long (2000 caractères max).");
        synchronized (db.lock) {
            Account a = account(token);
            db.messages.add(message(a.number, false, t));
            db.save();
            Log.info("Message du client " + a.number);
            notifier.toBankers(new Notification(Notification.Kind.CLIENT_MESSAGE, a.number,
                    "Message de " + a.name(), t.length() > 90 ? t.substring(0, 90) + "…" : t));
        }
    }

    @Override
    public int unreadMessages(String token) throws BankException {
        synchronized (db.lock) {
            Account a = account(token);
            int n = 0;
            for (Message m : db.messages) if (m.accountNumber.equals(a.number) && m.fromBanker && !m.read) n++;
            return n;
        }
    }

    private Message message(String account, boolean fromBanker, String text) {
        Message m = new Message();
        m.id = db.newId();
        m.accountNumber = account;
        m.fromBanker = fromBanker;
        m.text = text;
        m.date = LocalDateTime.now();
        return m;
    }

    /** Copie de la conversation (l'état "lu" est figé au moment de l'appel). */
    private List<Message> conversation(String account) {
        List<Message> l = new ArrayList<>();
        for (Message m : db.messages) {
            if (!m.accountNumber.equals(account)) continue;
            Message c = new Message();
            c.id = m.id; c.accountNumber = m.accountNumber; c.fromBanker = m.fromBanker;
            c.text = m.text; c.date = m.date; c.read = m.read;
            l.add(c);
        }
        return l;
    }

    // =================================================================== banquier

    @Override
    public String bankerLogin(String password) throws BankException {
        if (password == null || !MessageDigest.isEqual(password.getBytes(), bankerPassword.getBytes())) {
            try { Thread.sleep(400); } catch (InterruptedException ignored) { }
            throw new BankException("Mot de passe banquier incorrect.");
        }
        String token = newToken();
        sessions.put(token, new Session(null));
        Log.info("Connexion du banquier");
        return token;
    }

    @Override
    public List<AccountInfo> listAccounts(String bankerToken) throws BankException {
        synchronized (db.lock) {
            banker(bankerToken);
            List<AccountInfo> l = new ArrayList<>();
            for (Account a : db.accounts.values()) l.add(info(a));
            return l;
        }
    }

    @Override
    public List<Transaction> getStatementOf(String bankerToken, String accountNumber) throws BankException {
        synchronized (db.lock) {
            banker(bankerToken);
            Account a = db.accounts.get(accountNumber);
            if (a == null) throw new BankException("Compte inconnu.");
            List<Transaction> l = new ArrayList<>(a.transactions);
            Collections.reverse(l);
            return l;
        }
    }

    @Override
    public List<Message> getConversation(String bankerToken, String accountNumber) throws BankException {
        synchronized (db.lock) {
            banker(bankerToken);
            List<Message> l = conversation(accountNumber);
            boolean changed = false;
            for (Message m : db.messages)
                if (m.accountNumber.equals(accountNumber) && !m.fromBanker && !m.read) { m.read = true; changed = true; }
            if (changed) db.save();
            return l;
        }
    }

    @Override
    public void replyMessage(String bankerToken, String accountNumber, String text) throws BankException {
        String t = clean(text);
        if (t.isEmpty()) throw new BankException("Message vide.");
        synchronized (db.lock) {
            banker(bankerToken);
            if (!db.accounts.containsKey(accountNumber)) throw new BankException("Compte inconnu.");
            db.messages.add(message(accountNumber, true, t));
            db.save();
            Log.info("Réponse du banquier à " + accountNumber);
            notifier.toClient(accountNumber, new Notification(Notification.Kind.MESSAGE, accountNumber,
                    "Nouveau message de votre conseiller", t.length() > 90 ? t.substring(0, 90) + "…" : t));
        }
    }

    @Override
    public Map<String, Integer> unreadByAccount(String bankerToken) throws BankException {
        synchronized (db.lock) {
            banker(bankerToken);
            Map<String, Integer> m = new HashMap<>();
            for (Message msg : db.messages)
                if (!msg.fromBanker && !msg.read) m.merge(msg.accountNumber, 1, Integer::sum);
            return m;
        }
    }

    @Override
    public List<CreditRequest> listCreditRequests(String bankerToken) throws BankException {
        synchronized (db.lock) {
            banker(bankerToken);
            List<CreditRequest> l = new ArrayList<>(db.credits);
            Collections.reverse(l);
            return l;
        }
    }

    @Override
    public void setExchangeRate(String bankerToken, Currency currency, double buy, double sell) throws BankException {
        if (currency == null || currency == Currency.DZD) throw new BankException("Devise invalide.");
        if (!(buy > 0) || !(sell > 0)) throw new BankException("Les taux doivent être positifs.");
        if (buy > sell) throw new BankException("Le taux d'achat doit être inférieur ou égal au taux de vente.");
        synchronized (db.lock) {
            banker(bankerToken);
            db.rates.rates.put(currency, new double[] {buy, sell});
            db.rates.updatedAt = LocalDateTime.now();
            db.save();
            Log.info("Taux " + currency + " mis à jour : achat " + buy + " / vente " + sell);
            notifier.toAll(new Notification(Notification.Kind.RATES, null, "Taux de change mis à jour",
                    "1 " + currency + " : achat " + Format.number(buy) + " DA · vente " + Format.number(sell) + " DA"));
        }
    }

    // =================================================================== notifications temps réel (callbacks RMI)

    @Override
    public void subscribe(String token, BankListener listener) throws BankException {
        // [RMI] listener est un objet distant du client : ce qui arrive ici est son STUB (passage par référence),
        //       que le serveur garde pour l'appeler plus tard (sans passer par l'annuaire).
        if (listener == null) throw new BankException("Abonné invalide.");
        Session s = session(token);
        notifier.subscribe(token, s.account, listener);
    }

    @Override
    public void unsubscribe(String token) {
        if (token != null) notifier.unsubscribe(token);
    }

    // =================================================================== comptes en devises

    @Override
    public Transaction exchange(String token, String password, Currency from, Currency to, double amount) throws BankException {
        verifyPassword(token, password); // mot de passe exigé pour toute opération d'argent
        checkAmount(amount);
        if (from == null || to == null || from == to) throw new BankException("Choisissez deux devises différentes.");
        synchronized (db.lock) {
            Account a = account(token);
            requireActive(a);
            if (amount > a.get(from) + 1e-9)
                throw new BankException("Solde " + from + " insuffisant. Disponible : " + Format.money(a.get(from), from) + ".");
            double got = Math.floor(db.rates.convert(amount, from, to) * 100) / 100.0;
            if (got <= 0) throw new BankException("Montant trop faible pour être converti.");
            String label = Format.money(amount, from) + " → " + Format.money(got, to);
            Transaction t = addTransaction(a, from, Transaction.Type.EXCHANGE, -amount, label, null, null);
            addTransaction(a, to, Transaction.Type.EXCHANGE, got, label, null, null);
            db.save();
            Log.info("Change " + a.number + " : " + label);
            return t;
        }
    }

    // =================================================================== bénéficiaires

    @Override
    public List<Beneficiary> getBeneficiaries(String token) throws BankException {
        synchronized (db.lock) {
            Account a = account(token);
            List<Beneficiary> l = new ArrayList<>();
            for (Beneficiary b : a.beneficiaries) {
                Account dest = opened(b.accountNumber);
                if (dest != null && dest.status() != AccountStatus.CLOSED) l.add(b);
            }
            return l;
        }
    }

    @Override
    public Beneficiary addBeneficiary(String token, String accountNumber, String nickname) throws BankException {
        String n = Format.digits(accountNumber);
        synchronized (db.lock) {
            Account a = account(token);
            Account dest = opened(n);
            if (dest == null) throw new BankException("Aucun compte ne porte ce numéro.");
            if (dest == a) throw new BankException("C'est votre propre compte.");
            if (dest.status() == AccountStatus.CLOSED) throw new BankException("Ce compte est clôturé.");
            for (Beneficiary b : a.beneficiaries)
                if (b.accountNumber.equals(n)) throw new BankException("Ce bénéficiaire est déjà enregistré (" + b.display() + ").");
            if (a.beneficiaries.size() >= 50) throw new BankException("50 bénéficiaires maximum.");
            Beneficiary b = new Beneficiary();
            b.id = db.newId();
            b.accountNumber = n;
            b.holderName = dest.firstName + " " + dest.lastName.charAt(0) + ".";
            b.nickname = orDefault(nickname, "");
            if (b.nickname.length() > 40) b.nickname = b.nickname.substring(0, 40);
            b.addedAt = LocalDateTime.now();
            a.beneficiaries.add(b);
            db.save();
            Log.info("Bénéficiaire ajouté par " + a.number + " : " + n);
            return b;
        }
    }

    @Override
    public void removeBeneficiary(String token, long id) throws BankException {
        synchronized (db.lock) {
            Account a = account(token);
            if (!a.beneficiaries.removeIf(b -> b.id == id)) throw new BankException("Bénéficiaire introuvable.");
            db.save();
        }
    }

    // =================================================================== virements permanents

    @Override
    public List<StandingOrder> getStandingOrders(String token) throws BankException {
        synchronized (db.lock) {
            Account a = account(token);
            List<StandingOrder> l = new ArrayList<>();
            for (StandingOrder o : db.standingOrders) if (o.fromAccount.equals(a.number)) l.add(o);
            Collections.reverse(l);
            return l;
        }
    }

    @Override
    public StandingOrder createStandingOrder(String token, String password, String toAccount, double amount, String label,
                                             LocalDate firstDate, int occurrences) throws BankException {
        verifyPassword(token, password); // mot de passe exigé pour toute opération d'argent
        checkAmount(amount);
        String to = Format.digits(toAccount);
        LocalDate today = LocalDate.now();
        if (firstDate == null || firstDate.isBefore(today)) throw new BankException("La date de première exécution doit être aujourd'hui ou plus tard.");
        if (firstDate.isAfter(today.plusYears(1))) throw new BankException("La première exécution doit avoir lieu dans l'année.");
        if (occurrences < 0 || occurrences > 120) throw new BankException("Nombre d'échéances invalide (0 à 120).");
        synchronized (db.lock) {
            Account a = account(token);
            requireActive(a);
            Account dest = opened(to);
            if (dest == null) throw new BankException("Aucun compte ne porte ce numéro.");
            if (dest == a) throw new BankException("Vous ne pouvez pas programmer un virement vers votre propre compte.");
            if (dest.status() == AccountStatus.CLOSED) throw new BankException("Le compte bénéficiaire est clôturé.");
            StandingOrder o = new StandingOrder();
            o.id = db.newId();
            o.fromAccount = a.number;
            o.toAccount = to;
            o.toName = dest.firstName + " " + dest.lastName.charAt(0) + ".";
            o.amount = amount;
            o.label = orDefault(label, "Virement permanent");
            o.createdAt = today;
            o.nextDate = firstDate;
            o.occurrences = occurrences;
            db.standingOrders.add(o);
            Log.info("Virement permanent " + o.id + " créé : " + a.number + " → " + to + ", " + Format.money(amount) + "/mois");
            if (!firstDate.isAfter(today)) executeStandingOrder(o); // 1re exécution immédiate
            db.save();
            return o;
        }
    }

    @Override
    public void cancelStandingOrder(String token, long id) throws BankException {
        synchronized (db.lock) {
            Account a = account(token);
            for (StandingOrder o : db.standingOrders) {
                if (o.id == id && o.fromAccount.equals(a.number)) {
                    if (!o.active) throw new BankException("Ce virement permanent est déjà terminé.");
                    o.active = false;
                    o.lastResult = "Annulé le " + LocalDate.now().format(Format.DATE);
                    db.save();
                    Log.info("Virement permanent " + id + " annulé");
                    return;
                }
            }
            throw new BankException("Virement permanent introuvable.");
        }
    }

    /** Exécute l'échéance courante d'un virement permanent puis passe au mois suivant. Appeler sous lock. */
    private void executeStandingOrder(StandingOrder o) {
        Account from = db.accounts.get(o.fromAccount);
        String when = o.nextDate.format(Format.DATE);
        try {
            if (from == null || from.status() == AccountStatus.CLOSED) throw new BankException("Compte émetteur clôturé.");
            if (from.status() == AccountStatus.FROZEN) throw new BankException("Compte bloqué par la banque.");
            doTransfer(from, o.toAccount, o.amount, o.label + " (virement permanent)");
            o.lastResult = "Exécuté le " + when;
            notifier.toClient(o.fromAccount, new Notification(Notification.Kind.STANDING_ORDER, o.fromAccount,
                    "Virement permanent exécuté", Format.money(o.amount) + " envoyés à " + o.toName + " · " + o.label));
        } catch (BankException e) {
            o.lastResult = "Échec le " + when + " : " + e.getMessage();
            Log.info("Virement permanent " + o.id + " non exécuté : " + e.getMessage());
            notifier.toClient(o.fromAccount, new Notification(Notification.Kind.STANDING_ORDER, o.fromAccount,
                    "Virement permanent non exécuté", o.label + " : " + e.getMessage()).warn());
        }
        o.executed++;
        o.nextDate = o.nextDate.plusMonths(1);
        if (o.occurrences > 0 && o.executed >= o.occurrences) o.active = false;
    }

    // =================================================================== échéancier de crédit

    /** Tableau d'amortissement (mensualités constantes, dernière échéance ajustée au centime). */
    static List<Installment> schedule(CreditRequest c) {
        List<Installment> l = new ArrayList<>();
        double r = c.annualRate / 12;
        double remaining = c.amount;
        double pay = round2(c.monthlyPayment);
        LocalDateTime now = LocalDateTime.now();
        for (int k = 1; k <= c.months; k++) {
            Installment i = new Installment();
            i.number = k;
            i.dueDate = c.date.toLocalDate().plusMonths(k);
            i.interest = round2(remaining * r);
            i.principal = k == c.months ? remaining : round2(Math.min(remaining, pay - i.interest));
            i.payment = round2(i.principal + i.interest);
            remaining = round2(remaining - i.principal);
            i.remaining = remaining;
            if (k <= c.paidInstallments) i.status = Installment.Status.PAID;
            else if (c.closed) i.status = Installment.Status.CANCELLED;
            else if (!c.date.plusMonths(k).isAfter(now)) i.status = Installment.Status.LATE;
            else i.status = Installment.Status.UPCOMING;
            l.add(i);
        }
        return l;
    }

    static double remainingPrincipal(CreditRequest c) {
        if (c.status != CreditRequest.Status.ACCEPTED || c.closed) return 0;
        if (c.paidInstallments == 0) return c.amount;
        return schedule(c).get(c.paidInstallments - 1).remaining;
    }

    private static CreditRequest withRemaining(CreditRequest c) {
        c.remainingPrincipal = remainingPrincipal(c);
        return c;
    }

    @Override
    public List<Installment> getSchedule(String token, long creditId) throws BankException {
        synchronized (db.lock) {
            Account a = account(token);
            return schedule(credit(creditId, a.number));
        }
    }

    @Override
    public CreditRequest repayEarly(String token, String password, long creditId) throws BankException {
        verifyPassword(token, password); // mot de passe exigé pour toute opération d'argent
        synchronized (db.lock) {
            Account a = account(token);
            requireActive(a);
            CreditRequest c = credit(creditId, a.number);
            if (!c.isRunning()) throw new BankException("Ce crédit n'est pas en cours de remboursement.");
            double due = remainingPrincipal(c);
            if (due > a.balance + 1e-9)
                throw new BankException("Solde insuffisant : il faut " + Format.money(due) + " pour solder ce crédit.");
            addTransaction(a, Transaction.Type.EARLY_REPAYMENT, -due, "Remboursement anticipé du crédit n°" + c.id, null, null);
            c.closed = true;
            c.closedAt = LocalDateTime.now();
            db.save();
            Log.info("Crédit " + c.id + " remboursé par anticipation (" + Format.money(due) + ")");
            return withRemaining(c);
        }
    }

    private CreditRequest credit(long id, String account) throws BankException {
        for (CreditRequest c : db.credits)
            if (c.id == id && (account == null || c.accountNumber.equals(account))) {
                if (c.status != CreditRequest.Status.ACCEPTED) throw new BankException("Cette demande a été refusée : pas d'échéancier.");
                return c;
            }
        throw new BankException("Crédit introuvable.");
    }

    // =================================================================== retraits importants

    @Override
    public WithdrawalRequest requestWithdrawal(String token, String password, double amount, String label) throws BankException {
        verifyPassword(token, password); // mot de passe exigé pour toute opération d'argent
        checkAmount(amount);
        synchronized (db.lock) {
            Account a = account(token);
            requireActive(a);
            if (amount > a.balance + 1e-9)
                throw new BankException("Solde insuffisant. Disponible : " + Format.money(a.balance) + ".");
            for (WithdrawalRequest w : db.withdrawals)
                if (!w.deposit && w.accountNumber.equals(a.number) && w.status == WithdrawalRequest.Status.PENDING)
                    throw new BankException("Une demande de retrait est déjà en attente de validation.");
            WithdrawalRequest w = new WithdrawalRequest();
            w.id = db.newId();
            w.accountNumber = a.number;
            w.clientName = a.name();
            w.amount = amount;
            w.label = orDefault(label, "Retrait");
            w.date = LocalDateTime.now();
            db.withdrawals.add(w);
            db.save();
            Log.info("Demande de retrait " + w.id + " de " + Format.money(amount) + " par " + a.number);
            notifier.toBankers(new Notification(Notification.Kind.WITHDRAWAL_REQUEST, a.number,
                    "Retrait à valider", a.name() + " demande un retrait de " + Format.money(amount) + "."));
            return w;
        }
    }

    @Override
    public List<WithdrawalRequest> getMyWithdrawalRequests(String token) throws BankException {
        synchronized (db.lock) {
            Account a = account(token);
            List<WithdrawalRequest> l = new ArrayList<>();
            for (WithdrawalRequest w : db.withdrawals) if (w.accountNumber.equals(a.number)) l.add(w);
            Collections.reverse(l);
            return l;
        }
    }

    @Override
    public List<WithdrawalRequest> listWithdrawalRequests(String bankerToken) throws BankException {
        synchronized (db.lock) {
            banker(bankerToken);
            List<WithdrawalRequest> l = new ArrayList<>();
            for (WithdrawalRequest w : db.withdrawals) {
                Account a = db.accounts.get(w.accountNumber);
                w.clientBalance = a == null ? 0 : a.balance;
                l.add(w);
            }
            Collections.reverse(l);
            return l;
        }
    }

    @Override
    public void decideWithdrawal(String bankerToken, long id, boolean approve, String note) throws BankException {
        synchronized (db.lock) {
            banker(bankerToken);
            WithdrawalRequest w = null;
            for (WithdrawalRequest x : db.withdrawals) if (x.id == id) w = x;
            if (w == null) throw new BankException("Demande introuvable.");
            if (w.status != WithdrawalRequest.Status.PENDING) throw new BankException("Cette demande a déjà été traitée.");
            Account a = db.accounts.get(w.accountNumber);
            if (a == null || a.status() == AccountStatus.CLOSED) throw new BankException("Le compte n'existe plus.");
            if (approve && w.deposit) {
                if (a.status() != AccountStatus.ACTIVE) throw new BankException("Le compte du client n'est pas actif : refusez la demande.");
                addTransaction(a, Transaction.Type.DEPOSIT, w.amount, w.label + " (reçu au guichet)", null, null);
            } else if (approve) {
                if (w.amount > a.balance + 1e-9)
                    throw new BankException("Solde du client insuffisant (" + Format.money(a.balance) + ") : refusez la demande.");
                addTransaction(a, Transaction.Type.WITHDRAWAL, -w.amount, w.label + " (validé par le banquier)", null, null);
            }
            w.status = approve ? WithdrawalRequest.Status.APPROVED : WithdrawalRequest.Status.REJECTED;
            w.decidedAt = LocalDateTime.now();
            w.note = clean(note);
            db.save();
            String what = w.deposit ? "Versement" : "Retrait";
            Log.info(what + " " + id + " " + (approve ? "validé" : "refusé") + " par le banquier");
            Notification n = new Notification(Notification.Kind.WITHDRAWAL, a.number,
                    what + (approve ? " validé" : " refusé"),
                    (w.deposit ? "Votre versement de " : "Votre retrait de ") + Format.money(w.amount)
                            + (approve ? (w.deposit ? " a été reçu et crédité." : " a été validé et débité.") : " a été refusé.")
                            + (w.note.isEmpty() ? "" : " " + w.note));
            notifier.toClient(a.number, approve ? n : n.warn());
        }
    }

    // =================================================================== cartes bancaires

    /** Préfixe (BIN) fictif de chaque gamme : 6 premiers chiffres du numéro de carte. */
    private static String bin(Card.Tier t) {
        switch (t) {
            case GOLD: return "517266";
            case PLATINUM: return "528104";
            case BLACK: return "539022";
            default: return "497011";
        }
    }

    /** Numéro de 16 chiffres dont le dernier est la clé de Luhn (comme les vraies cartes). */
    private String newCardNumber(Card.Tier t) {
        while (true) {
            StringBuilder b = new StringBuilder(bin(t));
            while (b.length() < 15) b.append(random.nextInt(10));
            b.append(luhnDigit(b.toString()));
            String n = b.toString();
            if (!db.cardNumbers.containsValue(n)) return n;
        }
    }

    private String newCvv() { return String.format("%03d", random.nextInt(1000)); }

    private static String grouped(String n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n.length(); i++) { if (i > 0 && i % 4 == 0) b.append(' '); b.append(n.charAt(i)); }
        return b.toString();
    }

    @Override
    public CardDetails revealCard(String token, String password, long cardId) throws BankException {
        verifyPassword(token, password); // numéro complet et CVV : mot de passe exigé
        synchronized (db.lock) {
            Account a = account(token);
            Card c = myCard(a, cardId);
            if (!c.held()) throw new BankException("Cette carte n'est plus utilisable.");
            String n = db.cardNumbers.get(c.id);
            if (n == null) throw new BankException("Numéro de carte indisponible.");
            String cvv = db.cardCvvs.get(c.id);
            if (cvv == null) { cvv = newCvv(); db.cardCvvs.put(c.id, cvv); db.save(); } // carte émise avant les CVV
            CardDetails d = new CardDetails();
            d.cardId = c.id;
            d.number = grouped(n);
            d.validThru = c.expiryText();
            d.cvv = cvv;
            d.holder = a.firstName + " " + a.lastName;
            Log.info("Détails de la carte " + mask(n).trim() + " affichés par le client " + a.number);
            return d;
        }
    }

    private static String mask(String number) {
        return number == null ? "" : "••••  ••••  ••••  " + number.substring(number.length() - 4);
    }

    private Card findCard(long id) throws BankException {
        for (Card c : db.cards) if (c.id == id) return c;
        throw new BankException("Carte introuvable.");
    }

    /** Carte du client connecté (refuse la carte d'un autre client). */
    private Card myCard(Account a, long id) throws BankException {
        Card c = findCard(id);
        if (!c.accountNumber.equals(a.number)) throw new BankException("Carte introuvable.");
        return c;
    }

    private Card out(Card c) {
        Card o = c.copy();
        o.maskedNumber = mask(db.cardNumbers.get(c.id));
        return o;
    }

    @Override
    public List<Card> getMyCards(String token) throws BankException {
        synchronized (db.lock) {
            Account a = account(token);
            List<Card> l = new ArrayList<>();
            for (Card c : db.cards) if (c.accountNumber.equals(a.number)) l.add(out(c));
            Collections.reverse(l);
            return l;
        }
    }

    @Override
    public Card requestCard(String token, Card.Tier tier) throws BankException {
        if (tier == null) throw new BankException("Choisissez une carte.");
        synchronized (db.lock) {
            Account a = account(token);
            requireActive(a);
            if (a.salary + 1e-9 < tier.minSalary)
                throw new BankException("La carte " + tier.label + " exige un salaire mensuel d'au moins "
                        + Format.money(tier.minSalary) + " (le vôtre : " + Format.money(a.salary) + ").");
            if (a.balance + 1e-9 < tier.annualFee)
                throw new BankException("Solde insuffisant pour la cotisation annuelle de " + Format.money(tier.annualFee) + ".");
            for (Card c : db.cards) {
                if (!c.accountNumber.equals(a.number)) continue;
                if (c.status == Card.Status.PENDING)
                    throw new BankException("Une demande de carte est déjà en cours d'examen.");
                if (c.held() && c.tier == tier)
                    throw new BankException("Vous avez déjà une carte " + tier.label + ".");
            }
            Card c = new Card();
            c.id = db.newId();
            c.accountNumber = a.number;
            c.clientName = a.name();
            c.tier = tier;
            c.requestedAt = LocalDateTime.now();
            c.paymentLimit = tier.maxPayment;
            c.withdrawalLimit = tier.maxWithdrawal;
            db.cards.add(c);
            db.save();
            Log.info("Demande de carte " + tier.label + " par " + a.number);
            notifier.toBankers(new Notification(Notification.Kind.CARD_REQUEST, a.number,
                    "Nouvelle demande de carte", a.name() + " demande une carte " + tier.label + "."));
            return out(c);
        }
    }

    @Override
    public void setCardBlocked(String token, long cardId, boolean blocked) throws BankException {
        synchronized (db.lock) {
            Account a = account(token);
            Card c = myCard(a, cardId);
            if (!c.held()) throw new BankException("Cette carte n'est plus utilisable.");
            if (!blocked && c.blockedByBank)
                throw new BankException("Cette carte a été bloquée par la banque : contactez votre conseiller.");
            c.status = blocked ? Card.Status.BLOCKED : Card.Status.ACTIVE;
            if (!blocked) c.note = null;
            db.save();
            Log.info("Carte " + c.id + (blocked ? " bloquée" : " débloquée") + " par le client " + a.number);
        }
    }

    @Override
    public void reportCardLost(String token, long cardId) throws BankException {
        synchronized (db.lock) {
            Account a = account(token);
            Card c = myCard(a, cardId);
            if (!c.held()) throw new BankException("Cette carte n'est plus utilisable.");
            c.status = Card.Status.CANCELLED;
            c.decidedAt = LocalDateTime.now();
            c.note = "Opposition (perte ou vol) déclarée en ligne";
            db.save();
            Log.info("Opposition sur la carte " + c.id + " du client " + a.number);
            notifier.toBankers(new Notification(Notification.Kind.CARD_REQUEST, a.number,
                    "Opposition sur une carte", a.name() + " a fait opposition sur sa carte " + c.tier.label + "."));
        }
    }

    @Override
    public void setCardSettings(String token, long cardId, double paymentLimit, double withdrawalLimit,
                                boolean onlinePayments, boolean contactless) throws BankException {
        synchronized (db.lock) {
            Account a = account(token);
            Card c = myCard(a, cardId);
            if (!c.held()) throw new BankException("Cette carte n'est plus utilisable.");
            if (Double.isNaN(paymentLimit) || paymentLimit < 1_000 || paymentLimit > c.tier.maxPayment)
                throw new BankException("Plafond de paiement : entre " + Format.money(1_000) + " et " + Format.money(c.tier.maxPayment) + ".");
            if (Double.isNaN(withdrawalLimit) || withdrawalLimit < 1_000 || withdrawalLimit > c.tier.maxWithdrawal)
                throw new BankException("Plafond de retrait : entre " + Format.money(1_000) + " et " + Format.money(c.tier.maxWithdrawal) + ".");
            c.paymentLimit = round2(paymentLimit);
            c.withdrawalLimit = round2(withdrawalLimit);
            c.onlinePayments = onlinePayments;
            c.contactless = contactless;
            db.save();
        }
    }

    @Override
    public List<Card> listCards(String bankerToken) throws BankException {
        synchronized (db.lock) {
            banker(bankerToken);
            List<Card> l = new ArrayList<>();
            for (Card c : db.cards) {
                Card o = out(c);
                Account a = db.accounts.get(c.accountNumber);
                if (a != null) { o.clientSalary = a.salary; o.clientBalance = a.balance; }
                l.add(o);
            }
            Collections.reverse(l);
            return l;
        }
    }

    @Override
    public void decideCard(String bankerToken, long cardId, boolean approve, String note) throws BankException {
        synchronized (db.lock) {
            banker(bankerToken);
            Card c = findCard(cardId);
            if (c.status != Card.Status.PENDING) throw new BankException("Cette demande a déjà été traitée.");
            Account a = db.accounts.get(c.accountNumber);
            if (a == null || a.status() == AccountStatus.CLOSED) throw new BankException("Le compte n'existe plus.");
            if (approve) {
                if (a.status() == AccountStatus.FROZEN) throw new BankException("Le compte du client est bloqué : refusez la demande.");
                if (a.balance + 1e-9 < c.tier.annualFee)
                    throw new BankException("Solde du client insuffisant pour la cotisation (" + Format.money(c.tier.annualFee) + ") : refusez la demande.");
                addTransaction(a, Transaction.Type.CARD_FEE, -c.tier.annualFee,
                        "Cotisation annuelle carte " + c.tier.label, null, null);
                db.cardNumbers.put(c.id, newCardNumber(c.tier));
                db.cardCvvs.put(c.id, newCvv());
                LocalDate in3y = LocalDate.now().plusYears(3);
                c.expiry = in3y.withDayOfMonth(in3y.lengthOfMonth());
                c.status = Card.Status.ACTIVE;
            } else {
                c.status = Card.Status.REJECTED;
            }
            c.decidedAt = LocalDateTime.now();
            c.note = clean(note);
            db.save();
            Log.info("Carte " + c.id + " (" + c.tier.label + ") " + (approve ? "accordée" : "refusée") + " à " + a.number);
            Notification n = new Notification(Notification.Kind.CARD, a.number,
                    approve ? "Carte accordée" : "Demande de carte refusée",
                    approve ? "Votre carte " + c.tier.label + " est prête. Cotisation débitée : " + Format.money(c.tier.annualFee) + "."
                            : "Votre demande de carte " + c.tier.label + " a été refusée." + (c.note.isEmpty() ? "" : " " + c.note));
            notifier.toClient(a.number, approve ? n : n.warn());
        }
    }

    @Override
    public void bankerSetCardBlocked(String bankerToken, long cardId, boolean blocked, String reason) throws BankException {
        synchronized (db.lock) {
            banker(bankerToken);
            Card c = findCard(cardId);
            if (!c.held()) throw new BankException("Cette carte n'est plus utilisable.");
            c.status = blocked ? Card.Status.BLOCKED : Card.Status.ACTIVE;
            c.blockedByBank = blocked;
            c.note = blocked ? clean(reason) : null;
            db.save();
            Log.info("Carte " + c.id + (blocked ? " bloquée" : " débloquée") + " par le banquier");
            Notification n = new Notification(Notification.Kind.CARD, c.accountNumber,
                    blocked ? "Carte bloquée par la banque" : "Carte débloquée",
                    "Votre carte " + c.tier.label + (blocked ? " a été bloquée par votre conseiller"
                            + (clean(reason).isEmpty() ? "." : " (motif : " + clean(reason) + ").") : " est de nouveau utilisable."));
            notifier.toClient(c.accountNumber, blocked ? n.warn() : n);
        }
    }

    // =================================================================== banquier : guichet, statut, crédits

    @Override
    public Transaction counterOperation(String bankerToken, String accountNumber, Currency currency, double amount,
                                        boolean deposit, String label) throws BankException {
        checkAmount(amount);
        if (currency == null) throw new BankException("Devise invalide.");
        synchronized (db.lock) {
            banker(bankerToken);
            Account a = db.accounts.get(accountNumber);
            if (a == null) throw new BankException("Compte inconnu.");
            if (a.status() == AccountStatus.CLOSED) throw new BankException("Ce compte est clôturé.");
            if (!a.status().usable()) throw new BankException("Ce compte n'est pas encore ouvert : validez ou refusez d'abord la demande.");
            if (!deposit && amount > a.get(currency) + 1e-9)
                throw new BankException("Solde " + currency + " insuffisant : " + Format.money(a.get(currency), currency) + ".");
            Transaction t = addTransaction(a, currency,
                    deposit ? Transaction.Type.COUNTER_DEPOSIT : Transaction.Type.COUNTER_WITHDRAWAL,
                    deposit ? amount : -amount, orDefault(label, deposit ? "Versement au guichet" : "Retrait au guichet"), null, null);
            db.save();
            Log.info((deposit ? "Versement" : "Retrait") + " au guichet de " + Format.money(amount, currency) + " sur " + a.number);
            notifier.toClient(a.number, new Notification(Notification.Kind.COUNTER, a.number,
                    deposit ? "Versement au guichet" : "Retrait au guichet",
                    (deposit ? "+" : "−") + Format.money(amount, currency) + " · " + t.label));
            return t;
        }
    }

    @Override
    public String decideAccount(String bankerToken, String accountNumber, boolean approve, String note) throws BankException {
        synchronized (db.lock) {
            banker(bankerToken);
            Account a = db.accounts.get(accountNumber);
            if (a == null) throw new BankException("Compte inconnu.");
            if (a.status() != AccountStatus.PENDING) throw new BankException("Cette demande a déjà été traitée.");
            String reason = clean(note);
            String temp = null;
            if (approve) {
                a.status = AccountStatus.ACTIVE;
                a.statusReason = null;
                // Mot de passe provisoire : seul son hash est stocké, le texte clair est renvoyé une seule fois
                // au banquier, qui le remet au client. Le client devra le changer à sa première connexion.
                temp = temporaryPassword();
                random.nextBytes(a.passwordSalt);
                a.passwordHash = hash(temp, a.passwordSalt);
                a.mustChangePassword = true;
                addTransaction(a, Transaction.Type.OPENING, 0, "Ouverture du compte validée par la banque", null, null);
                Message m = new Message();
                m.id = db.newId();
                m.accountNumber = a.number;
                m.fromBanker = true;
                m.text = "Bienvenue " + a.firstName + " ! Je suis votre conseiller. Écrivez-moi ici pour toute question sur votre compte.";
                m.date = LocalDateTime.now();
                db.messages.add(m);
            } else {
                if (reason.isEmpty()) throw new BankException("Indiquez le motif du refus : il est communiqué au client.");
                a.status = AccountStatus.REJECTED;
                a.statusReason = reason;
            }
            db.save();
            Log.info("Ouverture du compte " + a.number + (approve ? " validée" : " refusée (" + reason + ")"));
            return temp;
        }
    }

    @Override
    public String resetPassword(String bankerToken, String accountNumber) throws BankException {
        synchronized (db.lock) {
            banker(bankerToken);
            Account a = db.accounts.get(accountNumber);
            if (a == null) throw new BankException("Compte inconnu.");
            if (!a.status().usable())
                throw new BankException(a.status() == AccountStatus.PENDING
                        ? "Ce compte n'est pas encore ouvert : validez d'abord la demande."
                        : "Ce compte n'est plus ouvert.");
            // Même règle qu'à l'ouverture : seul le hash est gardé, le texte clair part une seule fois au banquier.
            String temp = temporaryPassword();
            a.passwordSalt = new byte[16];
            random.nextBytes(a.passwordSalt);
            a.passwordHash = hash(temp, a.passwordSalt);
            a.mustChangePassword = true;
            a.failedLogins = 0;
            a.lockedUntil = 0;
            // Si le téléphone a été perdu, ses accès ne doivent plus ouvrir le compte : sessions et Face ID retirés.
            int keys = a.passkeys == null ? 0 : a.passkeys.size();
            if (a.passkeys != null) a.passkeys.clear();
            sessions.values().removeIf(x -> accountNumber.equals(x.account));
            db.save();
            Log.info("Mot de passe du compte " + a.number + " réinitialisé par le banquier"
                    + (keys > 0 ? " (" + keys + " clé(s) Face ID retirée(s))" : ""));
            return temp;
        }
    }

    @Override
    public void setAccountStatus(String bankerToken, String accountNumber, AccountStatus status, String reason)
            throws BankException {
        if (status == null) throw new BankException("Statut invalide.");
        synchronized (db.lock) {
            banker(bankerToken);
            Account a = db.accounts.get(accountNumber);
            if (a == null) throw new BankException("Compte inconnu.");
            if (a.status() == AccountStatus.CLOSED) throw new BankException("Un compte clôturé ne peut plus être modifié.");
            if (!a.status().usable() || !status.usable() && status != AccountStatus.CLOSED)
                throw new BankException("Ce compte n'est pas encore ouvert : validez ou refusez d'abord la demande.");
            if (a.status() == status) throw new BankException("Le compte est déjà « " + status.label + " ».");
            if (status == AccountStatus.CLOSED) {
                if (Math.abs(a.balance) > 0.001 || Math.abs(a.balanceEur) > 0.001 || Math.abs(a.balanceUsd) > 0.001)
                    throw new BankException("Les soldes doivent être nuls avant la clôture : faites un retrait au guichet.");
                for (CreditRequest c : db.credits)
                    if (c.accountNumber.equals(a.number) && c.isRunning())
                        throw new BankException("Le client a un crédit en cours (n°" + c.id + ").");
                for (StandingOrder o : db.standingOrders)
                    if (o.active && (o.fromAccount.equals(a.number) || o.toAccount.equals(a.number))) {
                        o.active = false;
                        o.lastResult = "Arrêté : compte clôturé";
                    }
                for (Card c : db.cards)
                    if (c.accountNumber.equals(a.number) && (c.held() || c.status == Card.Status.PENDING)) {
                        c.status = c.status == Card.Status.PENDING ? Card.Status.REJECTED : Card.Status.CANCELLED;
                        c.note = "Compte clôturé";
                        c.decidedAt = LocalDateTime.now();
                    }
            }
            a.status = status;
            a.statusReason = clean(reason);
            db.save();
            Log.info("Compte " + a.number + " : " + status.label + (a.statusReason.isEmpty() ? "" : " (" + a.statusReason + ")"));
            String text;
            switch (status) {
                case FROZEN: text = "Votre compte a été bloqué par la banque" + reasonSuffix(a) + ". Contactez votre conseiller."; break;
                case CLOSED: text = "Votre compte a été clôturé" + reasonSuffix(a) + "."; break;
                default: text = "Votre compte est de nouveau actif.";
            }
            Notification n = new Notification(Notification.Kind.ACCOUNT_STATUS, a.number, "Compte " + status.label.toLowerCase(Locale.FRENCH), text);
            notifier.toClient(a.number, status == AccountStatus.ACTIVE ? n : n.warn());
        }
    }

    @Override
    public List<CreditRequest> getCreditsOf(String bankerToken, String accountNumber) throws BankException {
        synchronized (db.lock) {
            banker(bankerToken);
            List<CreditRequest> l = new ArrayList<>();
            for (CreditRequest c : db.credits) if (c.accountNumber.equals(accountNumber)) l.add(withRemaining(c));
            Collections.reverse(l);
            return l;
        }
    }

    @Override
    public List<Installment> getScheduleOf(String bankerToken, long creditId) throws BankException {
        synchronized (db.lock) {
            banker(bankerToken);
            return schedule(credit(creditId, null));
        }
    }

    // =================================================================== tableau de bord

    static final int STATS_DAYS = 14;

    @Override
    public BankStats getStats(String bankerToken) throws BankException {
        synchronized (db.lock) {
            banker(bankerToken);
            BankStats s = new BankStats();
            LocalDate today = LocalDate.now();
            s.days = new LocalDate[STATS_DAYS];
            s.inflows = new double[STATS_DAYS];
            s.outflows = new double[STATS_DAYS];
            s.operations = new int[STATS_DAYS];
            for (int i = 0; i < STATS_DAYS; i++) s.days[i] = today.minusDays(STATS_DAYS - 1 - i);

            List<Account> byBalance = new ArrayList<>();
            for (Account a : db.accounts.values()) {
                s.accounts++;
                switch (a.status()) {
                    case FROZEN: s.frozen++; break;
                    case CLOSED: s.closed++; continue;
                    case PENDING: case REJECTED: s.accounts--; continue; // demandes, pas encore des clients
                    default: s.active++;
                }
                s.depositsDzd += a.balance;
                s.depositsEur += a.balanceEur;
                s.depositsUsd += a.balanceUsd;
                byBalance.add(a);
                for (Transaction t : a.transactions) {
                    if (t.cur() != Currency.DZD || t.type == Transaction.Type.OPENING) continue;
                    long ago = java.time.temporal.ChronoUnit.DAYS.between(t.date.toLocalDate(), today);
                    if (ago < 0 || ago >= STATS_DAYS) continue;
                    int i = (int) (STATS_DAYS - 1 - ago);
                    if (t.amount > 0) s.inflows[i] += t.amount; else s.outflows[i] -= t.amount;
                    s.operations[i]++;
                    s.operationsTotal++;
                }
            }
            s.totalInDzd = s.depositsDzd + s.depositsEur * db.rates.mid(Currency.EUR) + s.depositsUsd * db.rates.mid(Currency.USD);
            byBalance.sort((x, y) -> Double.compare(y.balance, x.balance));
            for (Account a : byBalance.subList(0, Math.min(5, byBalance.size()))) {
                s.topClients.add(new String[] {a.name(), a.number});
                s.topBalances.add(a.balance);
            }
            for (CreditRequest c : db.credits) {
                if (c.status == CreditRequest.Status.ACCEPTED) {
                    s.creditsAccepted++;
                    s.creditAmountAccepted += c.amount;
                    if (c.isRunning()) { s.creditsRunning++; s.creditOutstanding += remainingPrincipal(c); }
                } else s.creditsRefused++;
            }
            for (WithdrawalRequest w : db.withdrawals) if (w.status == WithdrawalRequest.Status.PENDING) s.pendingWithdrawals++;
            for (Message m : db.messages) if (!m.fromBanker && !m.read) s.unreadMessages++;
            for (StandingOrder o : db.standingOrders) if (o.active) s.standingOrders++;
            return s;
        }
    }

    // =================================================================== tâches planifiées (thread "Planificateur")

    /**
     * Appelé périodiquement par le serveur : exécute les virements permanents arrivés à échéance
     * et prélève les mensualités de crédit dues.
     */
    public void runScheduledTasks() {
        synchronized (db.lock) {
            boolean changed = false;
            LocalDate today = LocalDate.now();
            for (StandingOrder o : db.standingOrders) {
                while (o.active && !o.nextDate.isAfter(today)) { executeStandingOrder(o); changed = true; }
            }
            LocalDateTime now = LocalDateTime.now();
            for (CreditRequest c : db.credits) {
                while (c.isRunning() && !c.date.plusMonths(c.paidInstallments + 1).isAfter(now)) {
                    Account a = db.accounts.get(c.accountNumber);
                    if (a == null) break;
                    Installment due = schedule(c).get(c.paidInstallments);
                    if (due.payment > a.balance + 1e-9) {
                        if (c.lateNotified < due.number) {
                            c.lateNotified = due.number;
                            changed = true;
                            Log.info("Échéance " + due.number + " du crédit " + c.id + " impayée (solde insuffisant)");
                            notifier.toClient(a.number, new Notification(Notification.Kind.INSTALLMENT, a.number,
                                    "Échéance de crédit impayée", "L'échéance n°" + due.number + " (" + Format.money(due.payment)
                                    + ") n'a pas pu être prélevée : solde insuffisant.").warn());
                        }
                        break;
                    }
                    addTransaction(a, Transaction.Type.INSTALLMENT, -due.payment,
                            "Crédit n°" + c.id + " – échéance " + due.number + "/" + c.months, null, null);
                    c.paidInstallments++;
                    if (c.paidInstallments >= c.months) { c.closed = true; c.closedAt = now; }
                    changed = true;
                    Log.info("Échéance " + due.number + "/" + c.months + " du crédit " + c.id + " prélevée sur " + a.number);
                    notifier.toClient(a.number, new Notification(Notification.Kind.INSTALLMENT, a.number,
                            c.closed ? "Crédit entièrement remboursé" : "Échéance de crédit prélevée",
                            "Échéance " + due.number + "/" + c.months + " : " + Format.money(due.payment)));
                }
            }
            if (changed) db.save();
        }
    }

    // =================================================================== utilitaires

    private Account account(String token) throws BankException {
        return account(token, true);
    }

    /** @param requireOwnPassword refuse l'opération tant que le mot de passe provisoire n'est pas changé. */
    private Account account(String token, boolean requireOwnPassword) throws BankException {
        Session s = session(token);
        if (s.account == null) throw new BankException("Session client requise.");
        Account a = db.accounts.get(s.account);
        if (a == null) throw new BankException("Compte introuvable.");
        if (a.status() == AccountStatus.CLOSED) {
            sessions.remove(token);
            notifier.unsubscribe(token);
            throw new BankException("Ce compte a été clôturé par la banque. Votre session a expiré.");
        }
        if (requireOwnPassword && a.mustChangePassword)
            throw new BankException("Changez d'abord le mot de passe provisoire donné par la banque.");
        return a;
    }

    /** Un compte bloqué ne peut faire aucun mouvement d'argent. */
    private static void requireActive(Account a) throws BankException {
        if (a.status() == AccountStatus.FROZEN)
            throw new BankException("Votre compte est bloqué par la banque" + reasonSuffix(a) + ". Contactez votre conseiller.");
    }

    /** Compte existant et validé par la banque (une demande en attente ou refusée est ignorée). */
    private Account opened(String number) {
        Account a = number == null ? null : db.accounts.get(number);
        return a == null || a.status() == AccountStatus.PENDING || a.status() == AccountStatus.REJECTED ? null : a;
    }

    private static String reasonSuffix(Account a) {
        return a.statusReason == null || a.statusReason.isEmpty() ? "" : " (motif : " + a.statusReason + ")";
    }

    static double round2(double v) { return Math.round(v * 100) / 100.0; }

    // =================================================================== assistant IA

    // [RMI] Appel long (plusieurs secondes) : il n'est PAS fait sous db.lock, les autres clients ne sont pas bloqués.
    //       Chaque outil appelle ensuite une méthode publique de ce service, qui prend le verrou elle-même.
    @Override
    public void markGuideSeen(String token) throws BankException {
        synchronized (db.lock) {
            Account a = account(token);
            if (a.guideSeen) return;
            a.guideSeen = true;
            db.save();
        }
    }

    // =================================================================== Face ID (clés d'accès)

    private static final long CHALLENGE_MS = 120_000;
    private static final int MAX_PASSKEYS = 5;

    /** Défi à usage unique : pour une session (activation) ou pour un compte (connexion). */
    private static final class Challenge {
        final String owner; final byte[] bytes; final long expires;
        Challenge(String owner, byte[] bytes) { this.owner = owner; this.bytes = bytes; this.expires = System.currentTimeMillis() + CHALLENGE_MS; }
    }
    private final Map<String, Challenge> challenges = new ConcurrentHashMap<>();

    private String newChallenge(String owner) {
        long now = System.currentTimeMillis();
        challenges.values().removeIf(c -> c.expires < now);
        if (challenges.size() > 10_000) challenges.clear();   // garde-fou mémoire
        byte[] b = new byte[32];
        random.nextBytes(b);
        String key = Passkeys.B64.encodeToString(b);
        challenges.put(key, new Challenge(owner, b));
        return key;
    }

    /** Retrouve et consomme le défi signé par le téléphone (lu dans clientDataJSON). */
    private byte[] takeChallenge(String clientDataJSON, String owner) throws BankException {
        String c;
        try {
            Object j = Json.parse(new String(Passkeys.decode(clientDataJSON), java.nio.charset.StandardCharsets.UTF_8));
            c = String.valueOf(((Map<?, ?>) j).get("challenge"));
        } catch (RuntimeException e) {
            throw new BankException("Données Face ID invalides.");
        }
        Challenge ch = challenges.remove(c);
        if (ch == null || ch.expires < System.currentTimeMillis() || !ch.owner.equals(owner))
            throw new BankException("Demande Face ID expirée, réessayez.");
        return ch.bytes;
    }

    @Override
    public String passkeyRegistrationChallenge(String token, String password) throws BankException {
        verifyPassword(token, password);   // activer Face ID exige le mot de passe
        return newChallenge("session:" + token);
    }

    @Override
    public void registerPasskey(String token, String clientDataJSON, String attestationObject, String origin, String device)
            throws BankException {
        byte[] challenge = takeChallenge(clientDataJSON, "session:" + token);
        Passkeys.Registered r = Passkeys.register(clientDataJSON, attestationObject, challenge, origin);
        synchronized (db.lock) {
            Account a = account(token);
            a.passkeys.removeIf(p -> Arrays.equals(p.credentialId, r.credentialId));
            while (a.passkeys.size() >= MAX_PASSKEYS) a.passkeys.remove(0);   // garde les plus récentes
            Database.Passkey p = new Database.Passkey();
            p.credentialId = r.credentialId;
            p.publicKey = r.publicKey;
            p.rpId = r.rpId;
            p.signCount = r.signCount;
            p.device = device == null || device.isBlank() ? "Téléphone" : device.trim().substring(0, Math.min(40, device.trim().length()));
            p.createdAt = LocalDateTime.now();
            a.passkeys.add(p);
            db.save();
            Log.info("Face ID activé pour le compte " + a.number + " (" + p.device + ", " + p.rpId + ")");
        }
    }

    @Override
    public String passkeyLoginChallenge(String accountNumber) {
        // même réponse que le compte existe ou non : on ne révèle rien
        return newChallenge("account:" + Format.digits(accountNumber));
    }

    @Override
    public String loginWithPasskey(String accountNumber, String credentialId, String clientDataJSON, String authenticatorData,
                                   String signature, String origin) throws BankException {
        String n = Format.digits(accountNumber);
        byte[] challenge = takeChallenge(clientDataJSON, "account:" + n);
        byte[] id = Passkeys.decode(credentialId);
        synchronized (db.lock) {
            Account a = db.accounts.get(n);
            Database.Passkey key = a == null || a.passkeys == null ? null
                    : a.passkeys.stream().filter(p -> Arrays.equals(p.credentialId, id)).findFirst().orElse(null);
            if (key == null) throw new BankException("Face ID n'est plus activé pour ce compte. Connectez-vous avec votre mot de passe.");
            if (a.status() != AccountStatus.ACTIVE && a.status() != AccountStatus.FROZEN)
                throw new BankException("Connexion impossible : utilisez votre mot de passe.");
            long now = System.currentTimeMillis();
            if (a.lockedUntil > now) throw new BankException("Trop de tentatives. Réessayez dans " + ((a.lockedUntil - now + 999) / 1000) + " s.");
            long count = Passkeys.verify(clientDataJSON, authenticatorData, signature, challenge, origin, key.rpId, key.publicKey);
            // compteur qui recule = clé copiée sur un autre appareil (les iPhone envoient toujours 0)
            if (count != 0 && key.signCount != 0 && count <= key.signCount)
                throw new BankException("Clé Face ID refusée. Connectez-vous avec votre mot de passe.");
            key.signCount = count;
            key.lastUsed = LocalDateTime.now();
            a.failedLogins = 0;
            String token = newToken();
            sessions.put(token, new Session(n));
            db.save();
            Log.info("Connexion du client " + n + " avec Face ID");
            return token;
        }
    }

    @Override
    public void removePasskeys(String token) throws BankException {
        synchronized (db.lock) {
            Account a = account(token, false);
            if (a.passkeys.isEmpty()) return;
            a.passkeys.clear();
            db.save();
            Log.info("Face ID désactivé pour le compte " + a.number);
        }
    }

    @Override
    public AssistantReply askAssistant(String token, String message) throws BankException {
        Session s = session(token);
        if (s.account != null) account(token); // compte utilisable, mot de passe provisoire déjà changé
        return assistant.ask(token, s.account, message);
    }

    @Override
    public String answerAssistantAction(String token, long actionId, boolean confirm, String password) throws BankException {
        session(token);
        return assistant.answer(token, actionId, confirm, password);
    }

    /**
     * Vérifie le mot de passe du client avant une opération d'argent (écrans de l'application et assistant).
     * Mêmes protections que la connexion : 5 erreurs → bloqué 60 s.
     */
    void verifyPassword(String token, String password) throws BankException {
        synchronized (db.lock) {
            Account a = account(token);
            long now = System.currentTimeMillis();
            if (a.lockedUntil > now) {
                long s = (a.lockedUntil - now + 999) / 1000;
                throw new BankException("Trop de tentatives. Réessayez dans " + s + " s.");
            }
            if (password == null || password.isEmpty())
                throw new BankException("Mot de passe obligatoire pour confirmer cette opération.");
            if (!MessageDigest.isEqual(hash(password, a.passwordSalt), a.passwordHash)) {
                a.failedLogins++;
                if (a.failedLogins >= MAX_FAILED_LOGINS) {
                    a.failedLogins = 0;
                    a.lockedUntil = now + LOCK_MS;
                    Log.info("Compte " + a.number + " verrouillé 60 s après " + MAX_FAILED_LOGINS + " mots de passe faux (assistant)");
                    throw new BankException("Trop de tentatives. Réessayez dans " + (LOCK_MS / 1000) + " s.");
                }
                throw new BankException("Mot de passe incorrect.");
            }
            a.failedLogins = 0;
        }
    }

    @Override
    public void resetAssistant(String token) throws BankException {
        session(token);
        assistant.forget(token);
    }

    /** Nom du titulaire d'un compte (pour décrire les actions du banquier). */
    String holderName(String accountNumber) throws BankException {
        synchronized (db.lock) {
            Account a = db.accounts.get(Format.digits(accountNumber));
            if (a == null) throw new BankException("Aucun compte ne porte le numéro " + accountNumber + ".");
            return a.name();
        }
    }

    private void banker(String token) throws BankException {
        if (session(token).account != null) throw new BankException("Accès réservé au banquier.");
    }

    // [RMI] Les appels RMI sont sans état : le serveur ne sait pas qui appelle.
    //       Le jeton passé à chaque méthode identifie la session du client.
    private Session session(String token) throws BankException {
        Session s = token == null ? null : sessions.get(token);
        long now = System.currentTimeMillis();
        if (s == null || now - s.lastSeen > SESSION_TIMEOUT_MS) {
            if (s != null) { sessions.remove(token); notifier.unsubscribe(token); }
            throw new BankException("Votre session a expiré. Veuillez vous reconnecter.");
        }
        s.lastSeen = now;
        return s;
    }

    private Transaction addTransaction(Account a, Transaction.Type type, double amount, String label,
                                       String counterparty, String counterpartyName) {
        return addTransaction(a, Currency.DZD, type, amount, label, counterparty, counterpartyName);
    }

    private Transaction addTransaction(Account a, Currency cur, Transaction.Type type, double amount, String label,
                                       String counterparty, String counterpartyName) {
        a.set(cur, a.get(cur) + amount);
        Transaction t = new Transaction();
        t.currency = cur;
        t.id = db.newId();
        t.date = LocalDateTime.now();
        t.type = type;
        t.amount = amount;
        t.balanceAfter = a.get(cur);
        t.label = label;
        t.counterparty = counterparty;
        t.counterpartyName = counterpartyName;
        a.transactions.add(t);
        return t;
    }

    private static AccountInfo info(Account a) {
        AccountInfo i = new AccountInfo();
        i.accountNumber = a.number;
        i.firstName = a.firstName;
        i.lastName = a.lastName;
        i.birthDate = a.birthDate;
        i.email = a.email;
        i.phone = a.phone;
        i.address = a.address;
        i.monthlySalary = a.salary;
        i.balance = a.balance;
        i.createdAt = a.createdAt;
        i.balanceEur = a.balanceEur;
        i.balanceUsd = a.balanceUsd;
        i.status = a.status();
        i.statusReason = a.statusReason;
        i.mustChangePassword = a.mustChangePassword;
        i.guideSeen = a.guideSeen;
        i.passkeys = a.passkeys == null ? 0 : a.passkeys.size();
        return i;
    }

    private static void checkAmount(double amount) throws BankException {
        if (Double.isNaN(amount) || amount <= 0) throw new BankException("Le montant doit être supérieur à zéro.");
        if (amount > MAX_OPERATION) throw new BankException("Montant trop élevé (max " + Format.money(MAX_OPERATION) + ").");
        if (Math.abs(amount * 100 - Math.round(amount * 100)) > 1e-6) throw new BankException("Deux décimales maximum.");
    }

    /** 8 caractères faciles à dicter (sans 0/O ni 1/l/I) : 4 lettres puis 4 chiffres, ex. « Kmxt-4827 ». */
    private String temporaryPassword() {
        String letters = "abcdefghjkmnpqrstuvwxyz", digits = "23456789";
        StringBuilder b = new StringBuilder();
        b.append(Character.toUpperCase(letters.charAt(random.nextInt(letters.length()))));
        for (int i = 0; i < 3; i++) b.append(letters.charAt(random.nextInt(letters.length())));
        b.append('-');
        for (int i = 0; i < 4; i++) b.append(digits.charAt(random.nextInt(digits.length())));
        return b.toString();
    }

    private static void checkPassword(String p) throws BankException {
        if (p == null || p.length() < 6) throw new BankException("Le mot de passe doit contenir au moins 6 caractères.");
        if (!p.matches(".*\\d.*") || !p.matches(".*\\p{L}.*"))
            throw new BankException("Le mot de passe doit contenir au moins une lettre et un chiffre.");
    }

    private static byte[] hash(String password, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 65_536, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String newToken() {
        byte[] b = new byte[24];
        random.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private static String clean(String s) { return s == null ? "" : s.trim(); }

    private static String orDefault(String s, String def) {
        String t = clean(s);
        return t.isEmpty() ? def : (t.length() > 120 ? t.substring(0, 120) : t);
    }

    private static String capitalize(String s) {
        if (s.isEmpty()) return s;
        return s.substring(0, 1).toUpperCase(Locale.FRENCH) + s.substring(1).toLowerCase(Locale.FRENCH);
    }
}
