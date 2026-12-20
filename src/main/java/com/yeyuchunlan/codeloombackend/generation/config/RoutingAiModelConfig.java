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
 * 路由判断模型配置。
 */
@Configuration
@ConfigurationProperties(prefix = "langchain4j.open-ai.routing-chat-model")
@Data
public class RoutingAiModelConfig {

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
     * 创建用于路由判断的ChatModel
     */
    @Bean
    @Scope("prototype")
    public ChatModel routingChatModelPrototype() {
        return OpenAiChatModel.builder()
                .apiKey(apiKey)
                .modelName(modelName)
                .baseUrl(baseUrl)
                .maxTokens(maxTokens)
                .temperature(temperature)
                // 路由是简单分类任务，关闭思考模式以降低延迟和成本；具体参数由配置注入，换模型不用改代码
                .customParameters(customParameters)
                .logRequests(logRequests)
                .logResponses(logResponses)
                .timeout(timeout)
                .customHeaders(customHeaders)
                .build();
    }
}
