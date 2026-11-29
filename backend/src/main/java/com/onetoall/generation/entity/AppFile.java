package com.onetoall.generation.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("app_file")
public class AppFile {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long appId;
    private String path;
    private String content;
    private String hash;
    private LocalDateTime updatedAt;
}
