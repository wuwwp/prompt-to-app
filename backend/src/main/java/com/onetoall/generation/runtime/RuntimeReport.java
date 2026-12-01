package com.onetoall.generation.runtime;

import java.util.List;

public record RuntimeReport(Status status, List<String> errors, String reason) {

    public enum Status {
        PASSED, FAILED, SKIPPED
    }

    public static RuntimeReport ok() {
        return new RuntimeReport(Status.PASSED, List.of(), "");
    }

    public static RuntimeReport failed(List<String> errors) {
        return new RuntimeReport(Status.FAILED, List.copyOf(errors), "");
    }

    public static RuntimeReport skipped(String reason) {
        return new RuntimeReport(Status.SKIPPED, List.of(), reason);
    }

    public boolean failed() {
        return status == Status.FAILED;
    }

    public boolean skipped() {
        return status == Status.SKIPPED;
    }
}
