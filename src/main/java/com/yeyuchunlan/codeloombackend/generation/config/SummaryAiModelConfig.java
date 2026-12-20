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
 * 上下文摘要模型配置。
 */
@Configuration
@ConfigurationProperties(prefix = "langchain4j.open-ai.summary-chat-model")
@Data
public class SummaryAiModelConfig {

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
     * 例：DeepSeek 关闭思考模式 → thinking.type=disabled
     */
    private Map<String, Object> customParameters = new HashMap<>();

    /**
     * 创建用于上下文摘要的 ChatModel
     */
    @Bean
    @Scope("prototype")
    public ChatModel summaryChatModelPrototype() {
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
