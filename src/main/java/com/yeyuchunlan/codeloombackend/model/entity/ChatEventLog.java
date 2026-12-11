package com.yeyuchunlan.codeloombackend.model.entity;

import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.mybatisflex.core.keygen.KeyGenerators;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 聊天事件日志 实体类（记忆回放的结构化事实源）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("chat_event_log")
public class ChatEventLog implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Id(keyType = KeyType.Generator, value = KeyGenerators.snowFlakeId)
    private Long id;

    @Column("appId")
    private Long appId;

    @Column("turnId")
    private String turnId;

    private Integer seq;

    private Integer round;

    @Column("codeGenType")
    private String codeGenType;

    private String role;

    @Column("eventType")
    private String eventType;

    private String content;

    @Column("reasoningContent")
    private String reasoningContent;

    @Column("toolCalls")
    private String toolCalls;

    @Column("toolCallId")
    private String toolCallId;

    @Column("toolName")
    private String toolName;

    @Column("toolResult")
    private String toolResult;

    /**
     * CONTEXT_SUMMARY：摘要覆盖到的最大事件 id（回放边界）
     */
    @Column("summaryUpToId")
    private Long summaryUpToId;

    @Column("userId")
    private Long userId;

    @Column("createTime")
    private LocalDateTime createTime;

    @Column("updateTime")
    private LocalDateTime updateTime;

    @Column(value = "isDelete", isLogicDelete = true)
    private Integer isDelete;
}
