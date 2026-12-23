import com.ebanking.common.*;
import java.time.LocalDate;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Test de concurrence : 40 threads clients font 400 virements en même temps sur 4 comptes.
 * La somme des soldes doit rester exactement la même (aucune mise à jour perdue).
 * Lancement : java -cp out:tests TestConcurrence [port]
 */
public class TestConcurrence {
    public static void main(String[] args) throws Exception {
        Connection.configure(new String[] {"--port", args.length > 0 ? args[0] : "1099"});
        BankService bank = Connection.get();                  // stub RMI obtenu par lookup
        String banker = bank.bankerLogin("admin");

        // 4 comptes de test, chacun crédité de 100 000 DA au guichet
        String[] acc = new String[4], tok = new String[4];
        for (int i = 0; i < 4; i++) {
            RegistrationData d = new RegistrationData();
            d.firstName = "Test" + i; d.lastName = "Concurrence"; d.birthDate = LocalDate.of(1995, 1, 1);
            d.email = "t" + i + System.nanoTime() + "@test.dz"; d.phone = "05500000" + (10 + i); d.address = "Oran";
            acc[i] = bank.openAccount(d);
            String temp = bank.decideAccount(banker, acc[i], true, "");
            tok[i] = bank.login(acc[i], temp);
            bank.changePassword(tok[i], temp, "Test2026");
            bank.counterOperation(banker, acc[i], Currency.DZD, 100_000, true, "Test");
        }
        double before = total(bank, tok);
        System.out.printf(java.util.Locale.FRANCE, "Somme des soldes avant : %,.2f DA%n", before);

        // 40 threads × 10 virements de 1 000 DA entre comptes tirés au hasard
        ExecutorService pool = Executors.newFixedThreadPool(40);
        AtomicInteger ok = new AtomicInteger();
        for (int t = 0; t < 40; t++) pool.submit(() -> {
            for (int k = 0; k < 10; k++) {
                int from = ThreadLocalRandom.current().nextInt(4), to = (from + 1 + ThreadLocalRandom.current().nextInt(3)) % 4;
                try { bank.transfer(tok[from], "Test2026", acc[to], 1_000, "Test"); ok.incrementAndGet(); }
                catch (Exception e) { System.out.println("Refusé : " + e.getMessage()); }
            }
            return null;
        });
        pool.shutdown();
        pool.awaitTermination(5, TimeUnit.MINUTES);

        double after = total(bank, tok);
        System.out.printf(java.util.Locale.FRANCE, "Virements réussis       : %d / 400 (40 threads)%n", ok.get());
        System.out.printf(java.util.Locale.FRANCE, "Somme des soldes après  : %,.2f DA%n", after);
        System.out.println(Math.abs(after - before) < 0.001 ? "OK : aucune mise à jour perdue" : "ÉCHEC : la somme a changé");
        System.exit(0);
    }

    static double total(BankService bank, String[] tok) throws Exception {
        double s = 0;
        for (String t : tok) s += bank.getAccount(t).balance;
        return s;
    }
}
