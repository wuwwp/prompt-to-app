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
    /** 创建任务时预扣的积分，成功按实际 token 结算，失败或取消全额退还。 */
    private Integer reservedPoints;
    /** 配额只结算一次，扫描器与执行方同时收尾也不会重复退。 */
    private Integer quotaSettled;
    /** 任务切到运行中时扣除一次体验额度，平台失败收尾时退回。 */
    private Integer experienceCharged;
    private BigDecimal cost;
    private String acceptanceReport;
    private String errorMessage;
    /** 工具循环累计步数与运行失败后的修复轮数，用于回看生成成本。 */
    private Integer agentSteps;
    private Integer repairRounds;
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
