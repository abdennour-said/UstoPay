package com.ebanking.common;

import java.io.Serializable;
import java.time.LocalDate;

/** Informations saisies par le client lors de l'ouverture d'un compte en ligne. */
public class RegistrationData implements Serializable {
    private static final long serialVersionUID = 1L;

    public String firstName;
    public String lastName;
    public LocalDate birthDate;
    public String email;
    public String phone;
    public String address;
    public double monthlySalary;
    /** Mot de passe choisi par le client (haché côté serveur, jamais stocké en clair). */
    public String password;
}
