package com.ebanking.common;

import java.io.Serializable;
import java.time.LocalDateTime;

/** Message de la messagerie client ↔ banquier. */
public class Message implements Serializable {
    private static final long serialVersionUID = 1L;

    public long id;
    public String accountNumber;
    /** true si le message a été écrit par le banquier. */
    public boolean fromBanker;
    public String text;
    public LocalDateTime date;
    public boolean read;
}
