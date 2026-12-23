import com.ebanking.common.*;
import java.time.LocalDate;

/**
 * Tests de sécurité par RMI : chaque appel interdit doit être refusé par le serveur.
 * Lancement : java -cp out:tests TestSecurite [port]
 */
public class TestSecurite {
    public static void main(String[] args) throws Exception {
        Connection.configure(new String[] {"--port", args.length > 0 ? args[0] : "1099"});
        BankService bank = Connection.get();
        String banker = bank.bankerLogin("admin");

        RegistrationData d = new RegistrationData();
        d.firstName = "Nadia"; d.lastName = "Securite"; d.birthDate = LocalDate.of(1997, 6, 1);
        d.email = "nadia" + System.nanoTime() + "@test.dz"; d.phone = "0551112233"; d.address = "Oran";
        String acc = bank.openAccount(d);
        String temp = bank.decideAccount(banker, acc, true, "");
        String tok = bank.login(acc, temp);
        bank.changePassword(tok, temp, "Nadia2026");

        test("Connexion avec un mauvais mot de passe", () -> bank.login(acc, "faux"));
        test("Virement avec un mauvais mot de passe", () -> bank.transfer(tok, "faux", acc, 100, ""));
        test("Retrait supérieur au solde", () -> bank.withdraw(tok, "Nadia2026", 1_000, ""));
        test("Client qui appelle une méthode du banquier", () -> bank.listAccounts(tok));
        test("Jeton de session inventé", () -> bank.getAccount("jeton-invente"));
        WithdrawalRequest w = bank.deposit(tok, "Nadia2026", 20_000, "Test");
        System.out.printf(java.util.Locale.FRANCE, "%-48s -> solde %,.2f DA (demande %s)%n", "Versement avant validation du banquier",
                bank.getAccount(tok).balance, w.status);
        test("Le client valide lui-même son versement", () -> { bank.decideWithdrawal(tok, w.id, true, ""); return null; });
        bank.decideWithdrawal(banker, w.id, true, "");
        System.out.printf(java.util.Locale.FRANCE, "%-48s -> solde %,.2f DA%n", "Versement validé par le banquier", bank.getAccount(tok).balance);
        System.exit(0);
    }

    interface Call { Object run() throws Exception; }

    static void test(String name, Call c) {
        try { c.run(); System.out.printf(java.util.Locale.FRANCE, "%-48s -> ACCEPTÉ (anormal)%n", name); }
        catch (Exception e) { System.out.printf(java.util.Locale.FRANCE, "%-48s -> refusé : %s%n", name, e.getMessage()); }
    }
}
