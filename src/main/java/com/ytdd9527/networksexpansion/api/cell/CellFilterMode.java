package com.ytdd9527.networksexpansion.api.cell;

import org.jetbrains.annotations.NotNull;

public enum CellFilterMode {
    OFF(0),
    WHITELIST(1),
    BLACKLIST(2);

    private final int storageCode;

    CellFilterMode(int storageCode) {
        this.storageCode = storageCode;
    }

    public int storageCode() {
        return storageCode;
    }

    @NotNull
    public static CellFilterMode fromStorageCode(int code) {
        for (CellFilterMode mode : values()) {
            if (mode.storageCode == code) {
                return mode;
            }
        }
        return OFF;
    }

    @NotNull
    public static CellFilterMode next(@NotNull CellFilterMode mode) {
        return switch (mode) {
            case OFF -> WHITELIST;
            case WHITELIST -> BLACKLIST;
            case BLACKLIST -> OFF;
        };
    }
}
