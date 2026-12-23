package com.ebanking.server;

import com.ebanking.common.BankException;
import com.ebanking.common.Json;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

/**
 * Appel du modèle d'IA par l'API « chat completions » (le format popularisé par OpenAI).
 *
 * Par défaut : le modèle ouvert gpt-oss-120b (publié par OpenAI) hébergé GRATUITEMENT par Groq
 * (https://api.groq.com, clé gratuite sur console.groq.com/keys). L'offre gratuite a des limites par minute
 * et par jour : au-delà, Groq répond 429 et l'utilisateur est invité à patienter.
 * Tout service compatible (Google Gemini, OpenRouter, Ollama…) marche en changeant l'adresse et le modèle :
 *   -Dustopay.ai.url=…  /  AI_BASE_URL      (défaut https://api.groq.com/openai/v1)
 *   -Dustopay.ai.model=… /  AI_MODEL        (défaut openai/gpt-oss-120b)
 *
 * La clé n'existe QUE sur le serveur, jamais dans les applications client / banquier :
 *  - variable d'environnement AI_API_KEY (ou GROQ_API_KEY), ou
 *  - fichier ai.key à côté des données (data/ai.key, ou ~/Library/Application Support/UstoPay/ai.key).
 */
final class AiClient {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    private final Path keyFile;
    final String model;
    private final String baseUrl;

    AiClient(Path dataFile) {
        keyFile = dataFile.toAbsolutePath().resolveSibling("ai.key");
        model = setting("ustopay.ai.model", "AI_MODEL", "openai/gpt-oss-120b");
        baseUrl = setting("ustopay.ai.url", "AI_BASE_URL", "https://api.groq.com/openai/v1");
    }

    private static String setting(String prop, String env, String def) {
        String v = System.getProperty(prop);
        if (v == null || v.isEmpty()) v = System.getenv(env);
        return v == null || v.isEmpty() ? def : v.trim();
    }

    /** Nom lisible du modèle et de l'hébergeur, que l'assistant peut répéter. */
    String describe() {
        String name = model.contains("/") ? model.substring(model.lastIndexOf('/') + 1) : model;
        String maker = model.startsWith("openai/") ? ", un modèle ouvert publié par OpenAI" : "";
        String host = baseUrl.contains("groq.com")
                ? ", hébergé gratuitement par Groq (Groq n'est pas Grok, le chatbot de xAI)" : "";
        return name + maker + host;
    }

    /** Relue à chaque appel : on peut ajouter la clé sans redémarrer le serveur. */
    private String key() throws BankException {
        for (String env : new String[]{"AI_API_KEY", "GROQ_API_KEY"}) {
            String k = System.getenv(env);
            if (k != null && !k.trim().isEmpty()) return k.trim();
        }
        try {
            if (Files.exists(keyFile)) {
                String k = new String(Files.readAllBytes(keyFile), StandardCharsets.UTF_8).trim();
                if (!k.isEmpty()) return k;
            }
        } catch (Exception ignored) { }
        throw new BankException("L'assistant n'est pas configuré : ajoutez la clé Groq (gratuite, console.groq.com/keys) dans "
                + keyFile + " sur le serveur.");
    }

    /** Secondes à attendre avant de réessayer (en-tête retry-after ou « try again in 6.6s »), -1 si inconnu. */
    private static double retryAfter(HttpResponse<String> r, String detail) {
        try {
            String h = r.headers().firstValue("retry-after").orElse(null);
            if (h != null) return Double.parseDouble(h.trim());
        } catch (RuntimeException ignored) { }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("try again in (?:(\\d+)m)?([\\d.]+)(ms|s)").matcher(detail);
        if (!m.find()) return -1;
        double v = Double.parseDouble(m.group(2));
        if ("ms".equals(m.group(3))) v /= 1000;
        if (m.group(1) != null) v += 60 * Integer.parseInt(m.group(1));
        return v;
    }

    /** Envoie une requête à /chat/completions et renvoie le message du modèle (choices[0].message). */
    Map<String, Object> chat(Map<String, Object> body) throws BankException {
        String key = key();
        String json = Json.write(body);
        // un appel d'outil mal formé par le modèle (Groq : « tool_use_failed ») est simplement redemandé
        for (int attempt = 0; ; attempt++) {
            HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/chat/completions"))
                    .timeout(Duration.ofSeconds(90))
                    .header("Authorization", "Bearer " + key)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> r;
            try {
                r = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            } catch (java.net.http.HttpTimeoutException e) {
                throw new BankException("L'assistant met trop de temps à répondre. Réessayez.");
            } catch (Exception e) {
                Log.error("Assistant : connexion au service d'IA impossible : " + e);
                throw new BankException("Impossible de joindre le service d'IA (connexion Internet du serveur ?).");
            }
            int code = r.statusCode();
            if (code / 100 == 2) {
                try {
                    Map<String, Object> choice = Json.obj(Json.list(Json.obj(Json.parse(r.body())).get("choices")).get(0));
                    return Json.obj(choice.get("message"));
                } catch (RuntimeException e) {
                    throw new BankException("Réponse illisible du service d'IA.");
                }
            }
            String detail = r.body();
            try {
                Object err = Json.obj(Json.parse(r.body())).get("error");
                if (err instanceof Map) detail = String.valueOf(((Map<?, ?>) err).get("message"));
                else if (err != null) detail = String.valueOf(err);
            } catch (RuntimeException ignored) { }
            Log.error("Assistant : service d'IA HTTP " + code + " : " + detail);
            if (code == 400 && r.body().contains("tool_use_failed") && attempt < 2) continue;
            // offre gratuite : limite par minute. Si l'attente est courte, le serveur patiente puis réessaie.
            if (code == 429 && attempt < 3) {
                double wait = retryAfter(r, detail);
                if (wait >= 0 && wait <= 20) {
                    Log.info("Assistant : limite gratuite atteinte, nouvel essai dans " + Math.round(wait + 0.5) + " s");
                    try { Thread.sleep((long) (wait * 1000) + 500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                    continue;
                }
            }
            if (code == 401 || code == 403)
                throw new BankException("Clé d'IA refusée : vérifiez la clé configurée sur le serveur.");
            if (code == 429)
                throw new BankException("Limite gratuite du service d'IA atteinte pour le moment. Réessayez dans une minute.");
            if (code == 404)
                throw new BankException("Le modèle « " + model + " » n'existe pas chez ce service.");
            throw new BankException("Le service d'IA a renvoyé une erreur (" + code + ").");
        }
    }
}
