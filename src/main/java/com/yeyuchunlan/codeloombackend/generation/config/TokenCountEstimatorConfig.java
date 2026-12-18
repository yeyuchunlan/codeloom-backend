package com.yeyuchunlan.codeloombackend.generation.config;

import com.yeyuchunlan.codeloombackend.generation.memory.ThinkingAwareTokenCountEstimator;
import dev.langchain4j.model.TokenCountEstimator;
import dev.langchain4j.model.openai.OpenAiTokenCountEstimator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 记忆窗口与摘要压缩共用的 token 估算器。
 */
@Configuration
public class TokenCountEstimatorConfig {

    @Bean
    public TokenCountEstimator tokenCountEstimator(MemoryProperties memoryProperties) {
        TokenCountEstimator base = new OpenAiTokenCountEstimator(memoryProperties.getTokenEstimatorModel());
        return memoryProperties.isCountThinkingTokens()
                ? new ThinkingAwareTokenCountEstimator(base)
                : base;
    }
}
