package com.ebanking.common;

import java.io.Serializable;

/**
 * Action préparée par l'assistant IA (virement, change, validation…) : elle n'est exécutée
 * qu'après un clic sur « Confirmer » ({@link BankService#answerAssistantAction}).
 */
public class AssistantAction implements Serializable {
    private static final long serialVersionUID = 1L;

    public long id;
    /** Titre court, ex. « Virement ». */
    public String title;
    /** Détail exact de ce qui sera fait, construit par le serveur à partir des vrais paramètres. */
    public String details;
    /** Action sensible (argent, refus, blocage…) : bouton de confirmation en rouge. */
    public boolean sensitive;
    /** Opération d'argent : le client doit saisir son mot de passe pour confirmer (jamais envoyé à l'IA). */
    public boolean needsPassword;
}
