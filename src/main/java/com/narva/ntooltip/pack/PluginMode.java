package com.narva.ntooltip.pack;

/**
 * Operating mode detected at plugin startup based on installed custom-item plugins.
 */
public enum PluginMode {
    /** ItemsAdder is installed — resource pack is managed by ItemsAdder. */
    ITEMS_ADDER,

    // ORAXEN — planned for v1.2.0
    // NEXO   — planned for v1.2.0

    /** No custom item plugin detected — NTooltip generates its own standalone ZIP. */
    STANDALONE
}
