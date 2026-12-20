package dev.riftlight;

import java.util.Locale;

public enum RiftKind {
    NORMAL(false, false),
    RANDOM(true, false),
    BLACK_HOLE(false, true),
    RANDOM_BLACK_HOLE(true, true);

    public final boolean randomOffset;
    public final boolean pulls;

    RiftKind(boolean randomOffset, boolean pulls) {
        this.randomOffset = randomOffset;
        this.pulls = pulls;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static RiftKind fromId(String id) {
        for (var kind : values()) if (kind.id().equals(id)) return kind;
        return NORMAL;
    }
}
