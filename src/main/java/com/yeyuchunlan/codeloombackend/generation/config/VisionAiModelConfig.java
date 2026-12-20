package com.yeyuchunlan.codeloombackend.generation.config;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * 视觉理解模型配置（搜图视觉重排）。
 */
@Configuration
@ConfigurationProperties(prefix = "langchain4j.open-ai.vision-chat-model")
@Data
public class VisionAiModelConfig {

    private String baseUrl;

    private String apiKey;

    private String modelName;

    private Integer maxTokens;

    private Double temperature;

    private boolean logRequests = false;

    private boolean logResponses = false;

    private Duration timeout;

    /**
     * 自定义请求头，如 Accept-Encoding: identity，避免 SpringRestClient+HC5 的 br 解压截断响应体
     */
    private Map<String, String> customHeaders = new HashMap<>();

    /**
     * 自定义请求体参数。由配置注入，避免把某个模型厂商的私有参数硬编码在代码里。
     */
    private Map<String, Object> customParameters = new HashMap<>();

    /**
     * 创建用于视觉重排的ChatModel
     */
    @Bean
    @Scope("prototype")
    public ChatModel visionChatModelPrototype() {
        return OpenAiChatModel.builder()
                .apiKey(apiKey)
                .modelName(modelName)
                .baseUrl(baseUrl)
                .maxTokens(maxTokens)
                .temperature(temperature)
                .customParameters(customParameters)
                .logRequests(logRequests)
                .logResponses(logResponses)
                .timeout(timeout)
                .customHeaders(customHeaders)
                .build();
    }
}