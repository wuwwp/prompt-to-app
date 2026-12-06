package com.onetoall.quota.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 配额变动流水：正数入账，负数扣减。
 */
@Data
@TableName("quota_log")
public class QuotaLog {

    public static final String REASON_GENERATE = "generate";
    public static final String REASON_REFUND = "refund";
    public static final String REASON_DISCUSS = "discuss";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long taskId;
    private Long changeAmount;
    private Long balanceAfter;
    private String reason;
    private LocalDateTime createdAt;
}
