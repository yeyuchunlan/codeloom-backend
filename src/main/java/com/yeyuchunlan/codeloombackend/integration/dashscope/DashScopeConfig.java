package com.yeyuchunlan.codeloombackend.integration.dashscope;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 阿里云百炼（DashScope）配置类
 */
@Configuration
@ConfigurationProperties(prefix = "dashscope")
@Data
public class DashScopeConfig {

    /**
     * API 密钥（北京地域）
     */
    private String apiKey;

    /**
     * 生图模型名称
     */
    private String model = "qwen-image-2.0";
}