package com.yeyuchunlan.codeloombackend.model.dto.app;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 应用部署请求类。
 */
@Data
public class AppDeployRequest implements Serializable {

    /**
     * 应用 ID
     */
    private Long appId;

    @Serial
    private static final long serialVersionUID = 1L;
}
