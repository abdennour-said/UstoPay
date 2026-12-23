package com.ebanking.server;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * Chiffrement du fichier de données avec AES-256-GCM.
 *
 * Format de bank.dat : « USTOAES1 » (8 octets) + IV aléatoire (12 octets) + données chiffrées + tag (16 octets).
 * GCM chiffre ET authentifie : un fichier modifié à la main est détecté et refusé au chargement.
 * La clé (32 octets aléatoires) est dans bank.key, à côté des données, lisible par son seul propriétaire.
 */
final class Vault {
    private static final byte[] MAGIC = "USTOAES1".getBytes(StandardCharsets.US_ASCII);
    private static final int IV_LEN = 12, TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final byte[] key;

    private Vault(byte[] key) { this.key = key; }

    /** Clé associée au fichier de données (bank.dat → bank.key) ; créée si absente et si permis. */
    static Vault forData(Path data, boolean create) throws IOException {
        Path keyFile = data.toAbsolutePath().resolveSibling("bank.key");
        if (Files.exists(keyFile)) {
            byte[] k = Files.readAllBytes(keyFile);
            if (k.length != 32) throw new IOException("Clé AES invalide : " + keyFile);
            return new Vault(k);
        }
        if (!create) throw new IOException("Clé AES introuvable : " + keyFile + " (sans elle, les données sont illisibles)");
        byte[] k = new byte[32];
        RANDOM.nextBytes(k);
        Files.createDirectories(keyFile.getParent());
        Files.write(keyFile, k);
        try {
            Files.setPosixFilePermissions(keyFile, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException ignored) { } // Windows
        Log.info("Nouvelle clé AES créée : " + keyFile);
        return new Vault(k);
    }

    static boolean isEncrypted(byte[] file) {
        return file.length >= MAGIC.length && Arrays.equals(Arrays.copyOf(file, MAGIC.length), MAGIC);
    }

    byte[] encrypt(byte[] plain) {
        try {
            byte[] iv = new byte[IV_LEN];
            RANDOM.nextBytes(iv); // un IV neuf à chaque sauvegarde (obligatoire avec GCM)
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            c.updateAAD(MAGIC);
            byte[] body = c.doFinal(plain);
            byte[] out = new byte[MAGIC.length + IV_LEN + body.length];
            System.arraycopy(MAGIC, 0, out, 0, MAGIC.length);
            System.arraycopy(iv, 0, out, MAGIC.length, IV_LEN);
            System.arraycopy(body, 0, out, MAGIC.length + IV_LEN, body.length);
            return out;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    byte[] decrypt(byte[] file) throws IOException {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(TAG_BITS, file, MAGIC.length, IV_LEN));
            c.updateAAD(MAGIC);
            int start = MAGIC.length + IV_LEN;
            return c.doFinal(file, start, file.length - start);
        } catch (GeneralSecurityException e) {
            throw new IOException("Déchiffrement impossible : mauvaise clé ou fichier modifié", e);
        }
    }
}
