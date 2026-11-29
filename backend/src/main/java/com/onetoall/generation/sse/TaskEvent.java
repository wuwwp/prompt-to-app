package com.onetoall.generation.sse;

public record TaskEvent(int seq, String type, String dataJson) {
}
