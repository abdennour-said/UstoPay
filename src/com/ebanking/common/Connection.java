package com.ebanking.common;

import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;

/** Obtient le stub RMI du service bancaire (recherché à la demande, puis mis en cache). */
public final class Connection {
    private static String host = "localhost";
    private static int port = BankService.DEFAULT_PORT;
    private static volatile BankService service;

    private Connection() {}

    /** Lit "--host h" et "--port p" sur la ligne de commande. */
    public static void configure(String[] args) {
        for (int i = 0; i + 1 < args.length; i++) {
            if (args[i].equals("--host")) host = args[++i];
            else if (args[i].equals("--port")) port = Integer.parseInt(args[++i]);
        }
    }

    public static String address() { return host + ":" + port; }

    public static BankService get() throws Exception {
        BankService s = service;
        if (s == null) {
            Tls.initClient(); // [RMI/SSL] ne faire confiance qu'au certificat du serveur UstoPay
            // [RMI] Référence vers l'annuaire du serveur (aucune connexion à ce stade), joint en SSL.
            Registry r = LocateRegistry.getRegistry(host, port, Tls.clientSockets());
            // [RMI] lookup : on demande "EBankingService" et on reçoit le STUB, un objet local qui
            //       implémente BankService et transmet chaque appel au serveur par le réseau.
            s = (BankService) r.lookup(BankService.SERVICE_NAME);
            service = s; // [RMI] l'annuaire ne sert qu'une fois : le stub est gardé pour tous les appels suivants
        }
        return s;
    }

    /** Après une erreur réseau : la prochaine requête refera la recherche (le serveur a pu redémarrer). */
    public static void reset() { service = null; }
}
