package com.example.vianovaandroid.telemetry;

import androidx.annotation.NonNull;

public enum ErrorKind {
    CRASH,
    ERROR,
    WARNING;

    @NonNull
    public static ErrorKind fromString(@NonNull String value) {
        try {
            return ErrorKind.valueOf(value);
        } catch (IllegalArgumentException e) {
            return ERROR;
        }
    }
}
