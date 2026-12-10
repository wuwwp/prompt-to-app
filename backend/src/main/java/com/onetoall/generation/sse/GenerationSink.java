package com.onetoall.generation.sse;

import com.onetoall.generation.protocol.GenerationPlan;

import java.util.List;
import java.util.Map;

/**
 * 生成过程对外输出的抽象，SSE 与单元测试各有一个实现。
 */
public interface GenerationSink {

    void plan(List<GenerationPlan.FileSpec> files);

    void delta(String scope, String text);

    void file(String path, int bytes);

    void check(boolean passed, List<String> errors);

    void runtime(com.onetoall.generation.runtime.RuntimeReport report);

    default void acceptance(boolean repairing) {}

    void done(Map<String, Object> data);

    void error(String code, String message);
}
