package com.yeyuchunlan.codeloombackend.model.entity;

import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 一轮完整对话的实际模型用量与工具调用事实。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("chat_turn_usage")
public class ChatTurnUsage implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Id
    private Long id;

    @Column("turnId")
    private String turnId;

    @Column("appId")
    private Long appId;

    @Column("userId")
    private Long userId;

    @Column("inputTokens")
    private Long inputTokens;

    @Column("outputTokens")
    private Long outputTokens;

    @Column("totalTokens")
    private Long totalTokens;

    @Column("cachedInputTokens")
    private Long cachedInputTokens;

    @Column("modelCallCount")
    private Integer modelCallCount;

    @Column("toolCallCount")
    private Integer toolCallCount;

    @Column("modelName")
    private String modelName;

    @Column("durationMs")
    private Long durationMs;

    @Column("status")
    private String status;

    @Column("createTime")
    private LocalDateTime createTime;
}
