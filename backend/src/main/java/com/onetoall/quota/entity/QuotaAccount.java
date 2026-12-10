package com.onetoall.quota.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("quota_account")
public class QuotaAccount {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long balance;
    private Integer experienceBalance;
    private Integer dailyLimit;
    private Integer dailyUsed;
    private LocalDate dailyResetOn;
    private LocalDateTime updatedAt;
}
