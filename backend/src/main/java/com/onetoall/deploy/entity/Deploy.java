package com.onetoall.deploy.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 一次部署对应一个不可变的版本快照。deployKey 决定访问路径，
 * 旧的部署目录与记录都保留，切回旧版本不需要重新部署。
 */
@Data
@TableName("deploy")
public class Deploy {

    public static final String STATUS_ACTIVE = "active";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long appId;
    private Long versionId;
    private String deployKey;
    private String path;
    private String status;
    private Long createdBy;
    private LocalDateTime createdAt;
}
