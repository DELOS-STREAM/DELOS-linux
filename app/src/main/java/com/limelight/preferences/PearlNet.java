package com.limelight.preferences;

/**
 * DELOS Pearl's neural models (setting {@code list_pearl_net}, the Neural model row in Settings and on the stream menu's
 * upscaler page). One definition for the stored value, the name both rows show (a product name, never translated) and the
 * weights Pearl loads; the declaration order is the rows' order and {@link #index()} the stream menu's position. A new
 * model (a beta, say) is one more constant here, with its weights in {@code app/src/main/assets}.
 */
public enum PearlNet {
    /** Nacre 1.2 (owner, 2026-12-13): the net since 2026-12-13, docs/PEARL.md "Nacre". */
    NACRE_1_2("nacre-1.2", "Nacre 1.2", "delos/nacre.json"); // l10n-ignore: product name

    /** The model a launch runs when nothing (or a model this build no longer has) is stored. */
    public static final PearlNet DEFAULT = NACRE_1_2;

    private final String value;
    private final String label;
    private final String weights;

    PearlNet(String value, String label, String weights) {
        this.value = value;
        this.label = label;
        this.weights = weights;
    }

    /** The string stored in the settings. */
    public String value() { return value; }

    /** The model's name, the same in every language. */
    public String label() { return label; }

    /** The weights asset ({@code tools/pearl/export_weights.py} writes it). */
    public String weights() { return weights; }

    /** The position in the Neural model rows. */
    public int index() { return ordinal(); }

    /** The model of a stored value; anything else (nothing stored, a model this build no longer has) is {@link #DEFAULT}. */
    public static PearlNet fromValue(String value) {
        for (PearlNet net : values()) if (net.value.equals(value)) return net;
        return DEFAULT;
    }

    /** The model at a row position, clamped into the list. */
    public static PearlNet fromIndex(int index) {
        PearlNet[] all = values();
        return all[Math.max(0, Math.min(all.length - 1, index))];
    }
}
