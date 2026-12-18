package com.yeyuchunlan.codeloombackend.generation.memory;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.model.TokenCountEstimator;

/**
 * 把 AiMessage.thinking() 计入 token 估算。
 * <p>
 * 带 tools 的请求会把历史 reasoning_content 拼进上下文并计费，而基础估算器只算 text 与工具调用，
 * 不计 thinking，导致滑窗淘汰与压缩阈值都比真实情况晚触发。
 */
public class ThinkingAwareTokenCountEstimator implements TokenCountEstimator {

    private final TokenCountEstimator delegate;

    public ThinkingAwareTokenCountEstimator(TokenCountEstimator delegate) {
        this.delegate = delegate;
    }

    @Override
    public int estimateTokenCountInText(String text) {
        return delegate.estimateTokenCountInText(text);
    }

    @Override
    public int estimateTokenCountInMessage(ChatMessage message) {
        return delegate.estimateTokenCountInMessage(message) + thinkingTokens(message);
    }

    @Override
    public int estimateTokenCountInMessages(Iterable<ChatMessage> messages) {
        int extra = 0;
        for (ChatMessage message : messages) {
            extra += thinkingTokens(message);
        }
        return delegate.estimateTokenCountInMessages(messages) + extra;
    }

    private int thinkingTokens(ChatMessage message) {
        if (message instanceof AiMessage aiMessage) {
            String thinking = aiMessage.thinking();
            if (thinking != null && !thinking.isBlank()) {
                return delegate.estimateTokenCountInText(thinking);
            }
        }
        return 0;
    }
}
