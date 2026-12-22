package com.yeyuchunlan.codeloombackend.generation.config;

import com.yeyuchunlan.codeloombackend.generation.memory.HuggingFaceTextTokenCounter;
import com.yeyuchunlan.codeloombackend.generation.memory.JtokkitTextTokenCounter;
import com.yeyuchunlan.codeloombackend.generation.memory.MessageTokenCountEstimator;
import com.yeyuchunlan.codeloombackend.generation.memory.ThinkingAwareTokenCountEstimator;
import com.yeyuchunlan.codeloombackend.generation.memory.TextTokenCounter;
import dev.langchain4j.model.TokenCountEstimator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

/**
 * 记忆窗口与摘要压缩共用的 token 估算器。
 */
@Configuration
public class TokenCountEstimatorConfig {

    @Bean
    public TokenCountEstimator tokenCountEstimator(MemoryProperties memoryProperties, ResourceLoader resourceLoader) {
        MemoryProperties.TokenEstimator tokenEstimator = memoryProperties.getTokenEstimator();
        String type = tokenEstimator.getType() == null
                ? "" : tokenEstimator.getType().trim().toLowerCase(Locale.ROOT);
        TextTokenCounter textTokenCounter = switch (type) {
            case "jtokkit" -> new JtokkitTextTokenCounter(tokenEstimator.getModelName());
            case "huggingface" -> {
                Resource resource = resourceLoader.getResource(tokenEstimator.getTokenizer());
                if (!resource.exists()) {
                    throw new IllegalStateException("分词器文件不存在: " + tokenEstimator.getTokenizer());
                }
                try (InputStream inputStream = resource.getInputStream()) {
                    yield new HuggingFaceTextTokenCounter(inputStream);
                } catch (IOException e) {
                    throw new IllegalStateException("加载分词器失败: " + tokenEstimator.getTokenizer(), e);
                }
            }
            default -> throw new IllegalArgumentException(
                    "不支持的分词器类型: " + tokenEstimator.getType() + "，可选 jtokkit、huggingface");
        };
        TokenCountEstimator base = new MessageTokenCountEstimator(textTokenCounter);
        return memoryProperties.isCountThinkingTokens()
                ? new ThinkingAwareTokenCountEstimator(base)
                : base;
    }
}
