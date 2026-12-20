package com.yeyuchunlan.codeloombackend.integration.deepseek;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * DeepSeek 联网搜索配置类。
 */
@Configuration
@ConfigurationProperties(prefix = "deepseek.search")
@Data
public class DeepSeekSearchConfig {

    /**
     * API 密钥（与模型服务共用同一平台密钥）
     */
    private String apiKey;
}
