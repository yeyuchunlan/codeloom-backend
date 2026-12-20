package com.yeyuchunlan.codeloombackend.model.dto.app;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 应用构建请求类。
 *
 * @author yeyuchunlan
 */
@Data
public class AppBuildRequest implements Serializable {

    /**
     * 应用 ID
     */
    private Long appId;

    @Serial
    private static final long serialVersionUID = 1L;
}
