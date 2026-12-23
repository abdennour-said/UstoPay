package com.ebanking.common;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/** Réponse de l'assistant IA : un texte et, éventuellement, des actions à confirmer. */
public class AssistantReply implements Serializable {
    private static final long serialVersionUID = 1L;

    public String text;
    public final List<AssistantAction> actions = new ArrayList<>();
}
