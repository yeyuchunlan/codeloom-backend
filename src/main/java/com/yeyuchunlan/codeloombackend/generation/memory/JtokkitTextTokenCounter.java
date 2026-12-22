package com.yeyuchunlan.codeloombackend.generation.memory;

import dev.langchain4j.model.openai.OpenAiTokenCountEstimator;

/**
 * 用 jtokkit 内置的 OpenAI 词表近似计数。
 * <p>
 * 适合 OpenAI 模型或没有公开分词器的模型；{@code modelName} 沿用 jtokkit 的模型名。
 */
public final class JtokkitTextTokenCounter implements TextTokenCounter {

    private final OpenAiTokenCountEstimator delegate;

    public JtokkitTextTokenCounter(String modelName) {
        this.delegate = new OpenAiTokenCountEstimator(modelName);
    }

    @Override
    public int count(String text) {
        return delegate.estimateTokenCountInText(text == null ? "" : text);
    }
}
