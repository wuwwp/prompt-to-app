package com.onetoall.app.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("app")
public class App {

    public static final String GEN_TYPE_STATIC = "multi_file";
    public static final String GEN_TYPE_VUE = "vue_project";

    public static final String STATUS_DRAFT = "draft";
    public static final String STATUS_GENERATING = "generating";
    public static final String STATUS_READY = "ready";
    public static final String STATUS_FAILED = "failed";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String name;
    private String description;
    private String initPrompt;
    /** 用户在对话里确认过的需求总结；生成时优先用它，不把整段聊天塞给模型。 */
    private String requirementBrief;
    private String genType;
    private String status;
    private String coverUrl;
    private String deployKey;
    private LocalDateTime deployedAt;
    private Long currentDeployId;
    @TableLogic
    private Integer deleted;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /** 需求简报优先；没有确认过简报的旧应用仍用初始需求。 */
    public String effectiveRequirement() {
        return requirementBrief != null && !requirementBrief.isBlank()
                ? requirementBrief : initPrompt;
    }
}
