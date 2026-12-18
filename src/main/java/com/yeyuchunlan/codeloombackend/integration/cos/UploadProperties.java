package com.yeyuchunlan.codeloombackend.integration.cos;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.unit.DataSize;

/**
 * 上传限制配置。
 */
@Configuration
@ConfigurationProperties(prefix = "codeloom.upload")
@Data
public class UploadProperties {

    /**
     * 头像文件大小上限。
     */
    private DataSize avatarMaxSize = DataSize.ofMegabytes(2);
}
