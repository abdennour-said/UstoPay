package com.ebanking.server;

import com.ebanking.common.BankException;
import com.ebanking.common.Json;

import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.*;

/**
 * Vérification des clés d'accès (passkeys / WebAuthn) utilisées pour « Se connecter avec Face ID ».
 *
 * Principe : à l'activation, le téléphone crée une paire de clés protégée par Face ID et envoie la clé PUBLIQUE ;
 * la clé privée ne quitte jamais le téléphone. À la connexion, le serveur envoie un défi aléatoire, le téléphone le
 * signe après Face ID, et le serveur vérifie la signature avec la clé publique enregistrée. Aucun mot de passe ni
 * donnée biométrique ne transite : le visage reste sur le téléphone.
 *
 * Seul l'algorithme ES256 (ECDSA P-256 + SHA-256), celui des iPhone et d'Android, est accepté. Sans bibliothèque
 * externe : un petit décodeur CBOR suffit pour lire les données de l'authentificateur.
 */
final class Passkeys {
    private Passkeys() {}

    /** Clé publique et identifiant extraits d'une activation. */
    static final class Registered {
        byte[] credentialId, publicKey;   // publicKey au format X.509
        String rpId;
        long signCount;
    }

    static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    static final Base64.Decoder D64 = Base64.getUrlDecoder();

    static byte[] decode(String b64url) throws BankException {
        try { return D64.decode(b64url == null ? "" : b64url.replace('+', '-').replace('/', '_').replace("=", "")); }
        catch (IllegalArgumentException e) { throw new BankException("Données Face ID invalides."); }
    }

    /** Vérifie une activation (navigator.credentials.create) et renvoie la clé publique à enregistrer. */
    static Registered register(String clientDataJSON, String attestationObject, byte[] challenge, String origin) throws BankException {
        byte[] client = decode(clientDataJSON);
        checkClientData(client, "webauthn.create", challenge, origin);
        Object att = new Cbor(decode(attestationObject)).read();
        if (!(att instanceof Map)) throw new BankException("Données Face ID invalides.");
        Object ad = ((Map<?, ?>) att).get("authData");
        if (!(ad instanceof byte[])) throw new BankException("Données Face ID invalides.");
        byte[] auth = (byte[]) ad;
        String rpId = rpId(origin);
        checkAuthData(auth, rpId);
        if ((auth[32] & 0x40) == 0) throw new BankException("Données Face ID invalides (clé absente).");
        // authData : rpIdHash(32) flags(1) signCount(4) aaguid(16) longueur(2) identifiant clé COSE
        int len = ((auth[53] & 0xff) << 8) | (auth[54] & 0xff);
        if (55 + len > auth.length) throw new BankException("Données Face ID invalides.");
        Registered r = new Registered();
        r.credentialId = Arrays.copyOfRange(auth, 55, 55 + len);
        r.publicKey = coseToX509(new Cbor(Arrays.copyOfRange(auth, 55 + len, auth.length)).read());
        r.rpId = rpId;
        r.signCount = count(auth);
        return r;
    }

    /** Vérifie une connexion (navigator.credentials.get) ; renvoie le nouveau compteur de signatures. */
    static long verify(String clientDataJSON, String authenticatorData, String signature, byte[] challenge, String origin,
                       String rpId, byte[] publicKey) throws BankException {
        byte[] client = decode(clientDataJSON), auth = decode(authenticatorData), sig = decode(signature);
        checkClientData(client, "webauthn.get", challenge, origin);
        if (!rpId.equals(rpId(origin))) throw new BankException("Cette clé Face ID a été créée pour une autre adresse.");
        checkAuthData(auth, rpId);
        try {
            PublicKey key = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(publicKey));
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initVerify(key);
            s.update(auth);                                          // données de l'authentificateur
            s.update(MessageDigest.getInstance("SHA-256").digest(client)); // + empreinte des données du navigateur
            if (!s.verify(sig)) throw new BankException("Signature Face ID invalide.");
        } catch (BankException e) {
            throw e;
        } catch (Exception e) {
            throw new BankException("Signature Face ID invalide.");
        }
        return count(auth);
    }

    // ------------------------------------------------------------------ contrôles communs

    /** Le navigateur a bien signé NOTRE défi, pour la bonne opération et depuis la bonne adresse. */
    private static void checkClientData(byte[] client, String type, byte[] challenge, String origin) throws BankException {
        Object parsed;
        try { parsed = Json.parse(new String(client, StandardCharsets.UTF_8)); }
        catch (RuntimeException e) { throw new BankException("Données Face ID invalides."); }
        if (!(parsed instanceof Map)) throw new BankException("Données Face ID invalides.");
        Map<?, ?> c = (Map<?, ?>) parsed;
        if (!type.equals(c.get("type"))) throw new BankException("Données Face ID invalides.");
        byte[] got = decode(String.valueOf(c.get("challenge")));
        if (!MessageDigest.isEqual(got, challenge)) throw new BankException("Demande Face ID expirée, réessayez.");
        if (origin == null || !origin.equals(c.get("origin"))) throw new BankException("Demande Face ID d'une autre adresse refusée.");
    }

    /** Empreinte du site (rpId), présence de l'utilisateur et vérification biométrique (Face ID / code). */
    private static void checkAuthData(byte[] auth, String rpId) throws BankException {
        if (auth.length < 37) throw new BankException("Données Face ID invalides.");
        if (!MessageDigest.isEqual(Arrays.copyOf(auth, 32), sha256(rpId.getBytes(StandardCharsets.UTF_8))))
            throw new BankException("Cette clé Face ID a été créée pour une autre adresse.");
        int flags = auth[32] & 0xff;
        if ((flags & 0x01) == 0 || (flags & 0x04) == 0) throw new BankException("Face ID n'a pas été vérifié.");
    }

    /** Domaine de l'adresse (https://ustopay.xxx.ts.net → ustopay.xxx.ts.net). */
    static String rpId(String origin) throws BankException {
        try {
            String host = java.net.URI.create(origin).getHost();
            if (host == null) throw new IllegalArgumentException();
            return host;
        } catch (IllegalArgumentException e) {
            throw new BankException("Adresse invalide.");
        }
    }

    private static long count(byte[] auth) {
        return ((long) (auth[33] & 0xff) << 24) | ((auth[34] & 0xff) << 16) | ((auth[35] & 0xff) << 8) | (auth[36] & 0xff);
    }

    private static byte[] sha256(byte[] b) {
        try { return MessageDigest.getInstance("SHA-256").digest(b); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    /** Clé COSE (kty 2 = EC, alg -7 = ES256, crv 1 = P-256, x, y) → clé publique Java au format X.509. */
    private static byte[] coseToX509(Object cose) throws BankException {
        if (!(cose instanceof Map)) throw new BankException("Clé Face ID invalide.");
        Map<?, ?> m = (Map<?, ?>) cose;
        if (!Long.valueOf(2).equals(m.get(1L)) || !Long.valueOf(-7).equals(m.get(3L)) || !Long.valueOf(1).equals(m.get(-1L))
                || !(m.get(-2L) instanceof byte[]) || !(m.get(-3L) instanceof byte[]))
            throw new BankException("Type de clé Face ID non pris en charge.");
        try {
            AlgorithmParameters p = AlgorithmParameters.getInstance("EC");
            p.init(new ECGenParameterSpec("secp256r1"));
            ECParameterSpec spec = p.getParameterSpec(ECParameterSpec.class);
            ECPoint point = new ECPoint(new BigInteger(1, (byte[]) m.get(-2L)), new BigInteger(1, (byte[]) m.get(-3L)));
            return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(point, spec)).getEncoded();
        } catch (Exception e) {
            throw new BankException("Clé Face ID invalide.");
        }
    }

    // ------------------------------------------------------------------ CBOR (sous-ensemble utile à WebAuthn)

    private static final class Cbor {
        private final ByteArrayInputStream in;
        Cbor(byte[] b) { in = new ByteArrayInputStream(b); }

        Object read() throws BankException {
            int b = in.read();
            if (b < 0) throw new BankException("Données Face ID invalides.");
            int major = b >> 5;
            long n = arg(b & 0x1f);
            switch (major) {
                case 0: return n;
                case 1: return -1 - n;
                case 2: return bytes(n);
                case 3: return new String(bytes(n), StandardCharsets.UTF_8);
                case 4: { List<Object> l = new ArrayList<>(); for (long i = 0; i < n; i++) l.add(read()); return l; }
                case 5: { Map<Object, Object> m = new LinkedHashMap<>(); for (long i = 0; i < n; i++) m.put(read(), read()); return m; }
                case 7: return n == 20 ? Boolean.FALSE : n == 21 ? Boolean.TRUE : null;
                default: throw new BankException("Données Face ID invalides.");
            }
        }

        private long arg(int info) throws BankException {
            if (info < 24) return info;
            int size = info == 24 ? 1 : info == 25 ? 2 : info == 26 ? 4 : info == 27 ? 8 : -1;
            if (size < 0) throw new BankException("Données Face ID invalides.");
            long v = 0;
            for (int i = 0; i < size; i++) {
                int x = in.read();
                if (x < 0) throw new BankException("Données Face ID invalides.");
                v = (v << 8) | x;
            }
            return v;
        }

        private byte[] bytes(long n) throws BankException {
            if (n < 0 || n > in.available()) throw new BankException("Données Face ID invalides.");
            byte[] b = new byte[(int) n];
            in.read(b, 0, b.length);
            return b;
        }
    }
}
