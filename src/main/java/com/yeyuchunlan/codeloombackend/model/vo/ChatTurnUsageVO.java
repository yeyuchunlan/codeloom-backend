package com.yeyuchunlan.codeloombackend.model.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 一轮对话的实际用量视图。
 */
@Data
public class ChatTurnUsageVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String turnId;

    private Long inputTokens;

    private Long outputTokens;

    private Long totalTokens;

    private Long cachedInputTokens;

    private Integer modelCallCount;

    private Integer toolCallCount;

    private String modelName;

    private Long durationMs;

    private String status;
}
