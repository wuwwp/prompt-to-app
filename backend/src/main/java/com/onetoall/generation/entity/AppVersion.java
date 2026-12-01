package com.onetoall.generation.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("app_version")
public class AppVersion {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long appId;
    private Integer versionNo;
    private String source;
    private Integer sourceVersionNo;
    private Integer abandoned;
    private Long taskId;
    private String snapshot;
    private Integer fileCount;
    private Integer sizeBytes;
    private Long createdBy;
    private LocalDateTime createdAt;
}
