package com.onetoall.generation.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("chat_message")
public class ChatMessage {

    public static final String ROLE_USER = "user";
    public static final String ROLE_ASSISTANT = "assistant";
    public static final String ROLE_SYSTEM = "system";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long appId;
    private Long userId;
    private String role;
    private String content;
    private Long taskId;
    private Integer versionNo;
    /** 讨论回合的用量与动作，用于按轮记账；普通对话与生成消息保持 0。 */
    private Integer promptTokens;
    private Integer completionTokens;
    private BigDecimal cost;
    private String model;
    /** discuss / generate，空字符串表示普通消息。 */
    private String action;
    private LocalDateTime createdAt;
}
