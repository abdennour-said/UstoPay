# UstoPay — banque en ligne (Java RMI + Swing)

Application de banque en ligne en mode graphique, en Java, avec le **middleware RMI**
(le serveur RMI traite chaque requête client dans un thread séparé : il est multi-threads).

![UstoPay : accueil client](docs/captures/02_accueil.png)

**Projet universitaire** – module Systèmes d'Information Distribués (SID), Licence 3 Informatique,
Ingénierie des Systèmes d'Information et du Logiciel (ISIL), USTO-MB, Oran.

**Réalisé par :** SAID Abdennour et OUAMARA Tahar

**Technologies :** Java 11, Java RMI, Swing, TLS, HTML / CSS / JavaScript

> Projet pédagogique : ce n'est pas une vraie banque, n'y mettez aucune donnée réelle.

## Captures d'écran

| Connexion | Mes cartes |
|---|---|
| ![Connexion](docs/captures/01_connexion.png) | ![Mes cartes](docs/captures/04_cartes.png) |

| Mes comptes | Relevé de compte |
|---|---|
| ![Mes comptes](docs/captures/03_comptes.png) | ![Relevé](docs/captures/05_releve.png) |

| Virement | Crédit |
|---|---|
| ![Virement](docs/captures/06_virement.png) | ![Crédit](docs/captures/08_credit.png) |

Les comptes et les montants affichés sont fictifs.

## Lancer le projet

Prérequis : **JDK 11 ou plus récent** (aucune bibliothèque externe).

| | macOS / Linux | Windows |
|---|---|---|
| 1. Compiler | `./build.sh` | `build.bat` |
| 2. Serveur | `./serveur.sh` | `serveur.bat` |
| 3. Client (autant que voulu) | `./client.sh` | `client.bat` |
| 4. Espace banquier | `./banquier.sh` | `banquier.bat` |

La première compilation crée les certificats TLS et leurs clés sur votre machine ; ils ne sont pas dans le dépôt.
Pour lancer le client sur un autre poste, copiez-y le dossier `out` compilé sur le serveur (mêmes certificats).

Mot de passe banquier par défaut : **`admin`** (modifiable : `./serveur.sh --banker-password monMotDePasse`).

### Sur plusieurs machines

Sur le serveur (remplacer par son adresse IP) :

```
java -Djava.rmi.server.hostname=192.168.1.10 -cp out com.ebanking.server.BankServer
```

Sur chaque poste client :

```
./client.sh --host 192.168.1.10
```

Le port RMI est 1099 par défaut (`--port` pour le changer, côté serveur et côté client).
Les données sont enregistrées dans `data/bank.dat` et rechargées au redémarrage du serveur.

### Version web (téléphone)

Le serveur démarre aussi une passerelle HTTPS (port 8443) et affiche son adresse dans son journal,
par exemple `https://192.168.1.10:8443`. Sur un téléphone connecté au même Wi-Fi, ouvrez cette adresse :
le navigateur signale une fois que le certificat n'est pas reconnu (il est créé par le serveur), puis
l'espace client s'affiche. « Ajouter à l'écran d'accueil » l'installe comme une application.

```
téléphone ──HTTPS/JSON──▶ WebGateway (com.ebanking.web) ──RMI/SSL──▶ BankServer
```

La passerelle est un client RMI de plus : chaque requête `POST /api/<méthode>` devient l'appel
`BankService.<méthode>(jeton, …)`. Elle n'accepte que les méthodes de l'espace client, garde le jeton RMI
(le navigateur n'a qu'un cookie HttpOnly) et ne contient aucune règle bancaire. Options du serveur :
`--web-port 8443`, `--no-web`, `--web-http` (sans chiffrement), `--fixed`, `--tunnel`. Elle peut aussi tourner
seule : `java -cp out com.ebanking.web.WebGateway --host 192.168.1.10 --web-port 8443`.

**Depuis n'importe où** (données mobiles, autre Wi-Fi), deux solutions gratuites dans la fenêtre du serveur :

- **Adresse fixe** (`web/FixedAddress.java`) : Tailscale Funnel publie la passerelle à une adresse qui ne change
  jamais, `https://ustopay.<réseau>.ts.net`, avec un vrai certificat. Installez `tailscale` (`brew install tailscale`),
  activez « Adresse fixe » (ou lancez le serveur avec `--fixed`), puis, la première fois seulement, connectez-vous à
  votre compte Tailscale et activez Funnel avec les liens proposés. Tailscale tourne en mode utilisateur (sans droits
  administrateur), avec ses fichiers dans `~/Library/Application Support/UstoPay/tailscale`, communs à tous les
  serveurs UstoPay de l'utilisateur (installé ou lancé depuis NetBeans).
- **Lien temporaire** (`web/PublicTunnel.java`, solution de secours, sans compte) : installez `cloudflared`
  (`brew install cloudflared`) et activez « Lien temporaire » (ou `--tunnel`). Le lien `https://….trycloudflare.com`
  change à chaque démarrage.

**Connexion avec Face ID** (clés d'accès WebAuthn, `server/Passkeys.java`) : sur l'adresse fixe, le client active
Face ID dans son profil (mot de passe demandé). Le téléphone crée une paire de clés protégée par Face ID et n'envoie
que la clé publique ; à chaque connexion il signe un défi aléatoire à usage unique, que le serveur vérifie par RMI
(`passkeyLoginChallenge`, `loginWithPasskey`). Le visage et la clé privée ne quittent jamais le téléphone.

Dans les deux cas, c'est une connexion sortante (aucun port ouvert sur la box) qui s'arrête avec le serveur ; la
passerelle et les appels RMI sont les mêmes.

## Fonctionnalités demandées

| # | Exigence | Réalisation |
|---|---|---|
| 1 | Ouverture de compte en ligne, numéro unique de 14 chiffres, mot de passe choisi par le client | Onglet « Ouvrir un compte ». Le serveur génère 13 chiffres aléatoires + 1 chiffre de contrôle (Luhn) et vérifie l'unicité. Le mot de passe est **haché** (PBKDF2 + sel), jamais stocké en clair. 5 échecs de connexion → compte bloqué 60 s. |
| 2 | Consultation : solde, relevé, informations personnelles | Pages *Accueil*, *Relevé de compte* (filtres entrées/sorties, totaux, **export CSV**) et *Profil* (modification des coordonnées et du mot de passe). |
| 3 | Versement / Retrait | Page *Versement / Retrait*. **Versement** : le client envoie une demande (`deposit`), il remet l'argent au guichet et le banquier la valide (page *Guichet à valider*) ; le compte n'est crédité qu'à ce moment, et le client est prévenu par rappel RMI. **Retrait** : immédiat, refusé si le solde est insuffisant ; au-delà de 100 000 DA, validé par le banquier. |
| 4 | Virement compte à compte | Page *Virement* : le titulaire du compte bénéficiaire est vérifié dès la saisie des 14 chiffres, puis le virement est confirmé. Débit et crédit sont faits dans **une seule section critique** (virement atomique). |
| 5 | Taux de change euro, dinar, dollar | Page *Taux de change* : cours achat/vente + convertisseur en direct. Le banquier met les taux à jour. |
| 6 | Crédit selon l'âge et le salaire (30 % max) | Page *Crédit* : simulation calculée par le serveur pendant la saisie. Règles : âge ≥ 18 ans **à la date de la demande**, crédit remboursé avant 70 ans, **total des mensualités (crédits en cours compris) ≤ 30 % du salaire**. Si accepté, le montant est versé sur le compte. |
| + | Messagerie client ↔ banquier | Page *Messagerie* côté client, et espace banquier avec la liste des conversations et des badges de messages non lus. |

### Fonctionnalités ajoutées (version 2)

| Fonctionnalité | Réalisation |
|---|---|
| **Notifications en temps réel (rappels RMI)** | Le client exporte lui-même un objet distant (`LiveListener`, interface `BankListener`) et l'enregistre par `subscribe()`. Le serveur l'appelle dès qu'un événement le concerne : virement reçu, message du banquier, compte bloqué, échéance prélevée, retrait validé, nouveaux taux… Côté banquier : nouveau message, retrait à valider, nouveau client. Les appels partent d'un pool de threads `Notifier-n` (un client lent ne bloque jamais le serveur) ; l'actualisation périodique reste en filet de sécurité. Indicateur « ● Temps réel » en bas de la barre latérale. |
| **Comptes en devises** | Page *Mes comptes* : compte courant DZD + comptes EUR et USD, change entre les comptes au cours achat/vente de la banque (montant reçu calculé par le serveur), historique par devise. |
| **Bénéficiaires** | Page *Bénéficiaires* : titulaire vérifié à l'enregistrement, raccourcis sur la page *Virement*, suppression. |
| **Virements permanents** | Virement mensuel automatique (sans limite ou 3/6/12 mois), 1re exécution immédiate ou le 1er du mois suivant, annulable. Exécutés par le thread `Planificateur` du serveur (toutes les 30 s), échec signalé au client. |
| **Échéancier de crédit** | Tableau d'amortissement complet (intérêts, capital, restant dû, état de chaque échéance). Mensualités **prélevées automatiquement** chaque mois par le serveur ; échéance impayée signalée. **Remboursement anticipé** du capital restant dû. |
| **Retraits importants** | Au-delà de 100 000 DA, le retrait devient une demande validée ou refusée par le banquier (page *Retraits à valider*). |
| **Tableau de bord banquier** | Indicateurs (clients, dépôts DZD/EUR/USD, crédits en cours), graphique des entrées/sorties sur 14 jours (infobulle au survol), plus gros dépôts, tâches à traiter. |
| **Bloquer / clôturer un compte** | Compte bloqué : consultation possible, aucun mouvement d'argent (bandeau rouge côté client). Clôture : soldes nuls exigés, connexion refusée, virements permanents arrêtés. |
| **Opérations au guichet** | Versement ou retrait par le banquier sur le compte d'un client, dans n'importe quelle devise. |
| **Relevé PDF** | Page *Relevé* : filtres par devise et par période (mois en cours, mois précédent) et export **PDF** (en-tête de la banque, synthèse, tableau paginé) généré sans bibliothèque externe (`PdfWriter`). Aussi disponible pour le banquier. |

![Tableau de bord banquier](docs/captures/09_banquier_tableau.png)

### Espace banquier (fonctionnalité supplémentaire)

Liste des clients avec recherche, fiche et relevé de chaque client, messagerie,
historique des demandes de crédit (accordées / refusées avec le motif), modification des taux de change.

## Architecture

```
src/com/ebanking/
├── common/   Interface distante BankService + objets échangés (Serializable)
├── server/   BankServer (registre RMI), BankServiceImpl (règles métier),
│             Database (données + persistance), fenêtre de supervision
├── client/   Application client Swing (une classe par page)
├── banker/   Application banquier Swing
└── ui/       Composants graphiques communs (boutons, champs, ressorts d'animation…)
```

- **RMI** : `BankService extends Remote` ; le serveur exporte `BankServiceImpl` (`UnicastRemoteObject`)
  sous le nom `EBankingService`. Les clients obtiennent le stub via `LocateRegistry.getRegistry(host, port)`.
- **Multi-threads** : RMI exécute les appels de clients différents en parallèle. Toutes les lectures et
  écritures passent par un verrou unique (`synchronized (db.lock)`) : aucune mise à jour perdue,
  virements atomiques. La fenêtre du serveur affiche le nom du thread qui traite chaque requête.
- **Rappels RMI (callbacks)** : pour les notifications, les rôles s'inversent — le client exporte un objet
  `UnicastRemoteObject` (port libre), envoie son stub au serveur, et le serveur devient client de cet objet.
  Sur plusieurs machines, lancer le client avec `-Djava.rmi.server.hostname=<IP du poste client>` pour que le
  serveur puisse le rappeler (sinon l'application repasse en actualisation périodique).
- **Tâches planifiées** : un `ScheduledExecutorService` (thread `Planificateur`) exécute les virements permanents et
  prélève les mensualités de crédit, sous le même verrou que les requêtes RMI.
- **Sessions** : la connexion renvoie un jeton aléatoire exigé par chaque opération (expiration après 30 min d'inactivité).
  Un client ne peut pas appeler les méthodes du banquier.
- **Côté client**, les appels réseau sont faits hors du thread graphique (`SwingWorker`) : l'interface ne se fige jamais.

## Interface

Interface inspirée des principes de design d'Apple : retour visuel dès l'appui d'un bouton, animations
par ressorts physiques interruptibles (barre latérale, contrôles segmentés, transitions de pages, feuilles modales),
confirmation uniquement pour l'action irréversible (virement, demande de crédit), validation des champs
pendant la saisie, police système avec interlettrage adapté à la taille.
Pour désactiver les animations : `java -Debanking.reducedMotion=true -cp out …`.



## Tests effectués

Un client de test RMI a vérifié sur un serveur réel : numéros uniques à 14 chiffres, refus d'un mauvais mot de passe,
refus d'un retrait supérieur au solde, versement/retrait/virement, conversion de devises, crédit accordé et versé,
crédit refusé au-delà de 30 % du salaire, crédit refusé pour un client de 64 ans sur 10 ans, messagerie et
non-lus, interdiction de l'espace banquier à un client, et **400 virements simultanés depuis 40 threads**
avec conservation exacte de la somme des soldes.

Version 2 : 50 vérifications supplémentaires via RMI sur un serveur réel (réception de chaque type de notification
par rappel RMI, change de devises, bénéficiaires, virement permanent, échéancier et remboursement anticipé, retrait
validé par le banquier, guichet, blocage, clôture, statistiques, PDF), un test du planificateur (échéances prélevées,
impayé signalé puis régularisé, crédit soldé) et le chargement d'un fichier `bank.dat` de la version 1.
