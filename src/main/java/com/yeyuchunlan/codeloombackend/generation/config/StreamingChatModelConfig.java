package com.yeyuchunlan.codeloombackend.generation.config;

import com.yeyuchunlan.codeloombackend.generation.stream.LlmStreamExecutor;

import dev.langchain4j.http.client.spring.restclient.SpringRestClient;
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
 * 通用流式聊天模型配置。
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

    /**
     * 是否把历史思考随请求回传给模型（DeepSeek 工具调用多轮需要）
     */
    private boolean sendThinking = false;

    /**
     * 思考内容字段名
     */
    private String thinkingFieldName = "reasoning_content";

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
                // 收集思考内容用于前端展示与落库（默认 false）
                .returnThinking(true)
                // 历史思考随请求回传（DeepSeek 工具调用多轮要求）
                .sendThinking(sendThinking, thinkingFieldName)
                .reasoningEffort(reasoningEffort)
                .logRequests(logRequests)
                .logResponses(logResponses)
                .timeout(timeout)
                // 共享虚拟线程执行器：默认执行器每请求遗留一根常驻平台线程
                .httpClientBuilder(SpringRestClient.builder()
                        .streamingRequestExecutor(LlmStreamExecutor.INSTANCE))
                .customHeaders(customHeaders)
                .build();
    }
}
