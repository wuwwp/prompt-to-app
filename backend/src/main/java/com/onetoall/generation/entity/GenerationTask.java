package com.onetoall.generation.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("generation_task")
public class GenerationTask {

    public static final String STATUS_QUEUED = "queued";
    public static final String STATUS_RUNNING = "running";
    public static final String STATUS_SUCCEEDED = "succeeded";
    public static final String STATUS_FAILED = "failed";
    public static final String STATUS_CANCELED = "canceled";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long appId;
    private Long userId;
    private String type;
    private String payload;
    private String status;
    private Integer progress;
    private String model;
    private Integer promptTokens;
    private Integer completionTokens;
    private BigDecimal cost;
    private String errorMessage;
    private String idempotencyKey;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public boolean isFinished() {
        return STATUS_SUCCEEDED.equals(status) || STATUS_FAILED.equals(status)
                || STATUS_CANCELED.equals(status);
    }
}
