package com.ebanking.common;

import java.io.Serializable;
import java.time.LocalDateTime;

/** Bénéficiaire enregistré par un client pour ses virements. */
public class Beneficiary implements Serializable {
    private static final long serialVersionUID = 1L;

    public long id;
    public String accountNumber;
    /** Nom du titulaire, vérifié par le serveur (ex. "Sara H."). */
    public String holderName;
    /** Nom choisi par le client (ex. "Loyer", "Maman"). */
    public String nickname;
    public LocalDateTime addedAt;

    public String display() { return nickname == null || nickname.isEmpty() ? holderName : nickname; }
}
