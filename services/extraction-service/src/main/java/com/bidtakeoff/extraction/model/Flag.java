package com.bidtakeoff.extraction.model;

public record Flag(FlagCode code, boolean blocking, String message) {

    public static Flag of(FlagCode code, String message) {
        return new Flag(code, code.blocking(), message);
    }
}
