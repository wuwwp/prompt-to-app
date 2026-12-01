package com.onetoall.generation.runtime;

import java.util.List;

public record RuntimeReport(boolean passed, boolean skipped, List<String> errors) {

    public static RuntimeReport unavailable() {
        return new RuntimeReport(true, true, List.of());
    }

    public static RuntimeReport failed(List<String> errors) {
        return new RuntimeReport(false, false, errors);
    }

    public static RuntimeReport ok() {
        return new RuntimeReport(true, false, List.of());
    }
}
