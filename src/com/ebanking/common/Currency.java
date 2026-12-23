package com.ebanking.common;

public enum Currency {
    DZD("Dinar algérien", "DA"),
    EUR("Euro", "€"),
    USD("Dollar américain", "$");

    public final String label;
    public final String symbol;

    Currency(String label, String symbol) { this.label = label; this.symbol = symbol; }
}
