package com.yeyuchunlan.codeloombackend.model.dto.app;

import lombok.Data;

import java.io.Serializable;

/**
 * 停止生成请求。
 */
@Data
public class AppChatCancelRequest implements Serializable {

    /**
     * 应用 id
     */
    private Long appId;
}
