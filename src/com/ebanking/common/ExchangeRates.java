package com.ebanking.common;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.Map;

/**
 * Taux de change, exprimés en dinars (DZD) pour une unité de devise.
 * "buy" = la banque achète la devise au client ; "sell" = la banque vend la devise au client.
 */
public class ExchangeRates implements Serializable {
    private static final long serialVersionUID = 1L;

    public final Map<Currency, double[]> rates = new EnumMap<>(Currency.class);
    public LocalDateTime updatedAt = LocalDateTime.now();

    public ExchangeRates() {
        rates.put(Currency.DZD, new double[] {1, 1});
    }

    public double buy(Currency c) { return rates.get(c)[0]; }
    public double sell(Currency c) { return rates.get(c)[1]; }
    public double mid(Currency c) { return (buy(c) + sell(c)) / 2; }

    /** Convertit un montant d'une devise vers une autre, en passant par le dinar. */
    public double convert(double amount, Currency from, Currency to) {
        if (from == to) return amount;
        double dzd = amount * buy(from);      // la banque achète la devise source
        return dzd / sell(to);                // et vend la devise cible
    }

    public ExchangeRates copy() {
        ExchangeRates r = new ExchangeRates();
        for (Map.Entry<Currency, double[]> e : rates.entrySet()) r.rates.put(e.getKey(), e.getValue().clone());
        r.updatedAt = updatedAt;
        return r;
    }
}
