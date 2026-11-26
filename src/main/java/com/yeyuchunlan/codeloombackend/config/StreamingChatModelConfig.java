package com.yeyuchunlan.codeloombackend.config;

import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * 通用流式聊天模型配置
 */
@Configuration
@ConfigurationProperties(prefix = "langchain4j.open-ai.streaming-chat-model")
@Data
public class StreamingChatModelConfig {

    private String baseUrl;

    private String apiKey;

    private String modelName;

    private Integer maxTokens;

    private Double temperature;

    private String reasoningEffort;

    private boolean logRequests;

    private boolean logResponses;

    private Duration timeout;

    /**
     * 自定义请求头，如 Accept-Encoding: identity，避免 SpringRestClient+HC5 的 br 解压截断响应体
     */
    private Map<String, String> customHeaders = new HashMap<>();

    @Bean
    @Scope("prototype")
    public StreamingChatModel streamingChatModelPrototype() {
        return OpenAiStreamingChatModel.builder()
                .apiKey(apiKey)
                .baseUrl(baseUrl)
                .modelName(modelName)
                .maxTokens(maxTokens)
                .temperature(temperature)
                .reasoningEffort(reasoningEffort)
                .logRequests(logRequests)
                .logResponses(logResponses)
                .timeout(timeout)
                .customHeaders(customHeaders)
                .build();
    }
}
