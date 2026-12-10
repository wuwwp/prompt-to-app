package com.onetoall.generation.runtime;

import java.util.List;

public record AcceptanceReport(List<Check> checks) {
    public enum Status { PASSED, FAILED, UNVERIFIED }

    public record Check(String requirement, Status status, List<String> steps, String detail) {}

    public static AcceptanceReport unavailable(String reason) {
        return new AcceptanceReport(List.of(new Check("本次功能要求", Status.UNVERIFIED, List.of(), reason)));
    }

    public String summary() {
        if (checks.stream().anyMatch(check -> check.status() == Status.FAILED)) return "存在未通过的验收项";
        if (checks.stream().anyMatch(check -> check.status() == Status.UNVERIFIED)) return "部分功能尚未验证";
        return "本次自动验收通过";
    }
}
