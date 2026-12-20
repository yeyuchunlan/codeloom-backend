package com.yeyuchunlan.codeloombackend.integration.pixabay;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Pixabay 图片搜索配置类。
 */
@Configuration
@ConfigurationProperties(prefix = "pixabay")
@Data
public class PixabayConfig {

    /**
     * API 密钥
     */
    private String apiKey;
}