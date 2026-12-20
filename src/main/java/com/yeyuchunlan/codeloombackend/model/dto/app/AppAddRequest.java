package com.yeyuchunlan.codeloombackend.model.dto.app;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
/**
 * 添加应用请求。
 *
 * @author yeyuchunlan
 */
@Data
public class AppAddRequest implements Serializable {

    /**
     * 应用初始化的 prompt
     */
    private String initPrompt;

    @Serial
    private static final long serialVersionUID = 1L;
}
