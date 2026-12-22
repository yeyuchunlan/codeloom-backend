package com.yeyuchunlan.codeloombackend.generation.message;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * 一轮对话的提供商累计 Token 用量。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
public class TurnUsageMessage extends StreamMessage {

    private Long inputTokens;

    private Long outputTokens;

    private Long totalTokens;

    private Integer modelCallCount;

    private String modelName;

    public TurnUsageMessage(Long inputTokens, Long outputTokens, Long totalTokens,
                            Integer modelCallCount, String modelName) {
        super(StreamMessageTypeEnum.TURN_USAGE.getValue());
        this.inputTokens = inputTokens;
        this.outputTokens = outputTokens;
        this.totalTokens = totalTokens;
        this.modelCallCount = modelCallCount;
        this.modelName = modelName;
    }
}
