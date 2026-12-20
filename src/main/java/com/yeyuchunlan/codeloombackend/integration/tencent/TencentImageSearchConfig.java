package com.yeyuchunlan.codeloombackend.integration.tencent;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 腾讯云联网图像搜索（文搜图）配置
 * 与 COS 同账号时可复用同一对 secretId/secretKey。
 */
@Configuration
@ConfigurationProperties(prefix = "tencent.image-search")
@Data
public class TencentImageSearchConfig {

    /**
     * 腾讯云 API 密钥 ID
     */
    private String secretId;

    /**
     * 腾讯云 API 密钥 Key
     */
    private String secretKey;

    /**
     * 兜底开关：关闭时 Pixabay 零结果直接走占位降级，不调付费接口
     */
    private boolean enabled = true;
}