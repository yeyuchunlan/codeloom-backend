package com.yeyuchunlan.codeloombackend.model.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 用户生成历史条目。
 */
@Data
public class MyTurnVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 对话消息 ID
     */
    private Long id;

    /**
     * 应用 ID
     */
    private Long appId;

    /**
     * 应用名称
     */
    private String appName;

    /**
     * 提示词预览（最多 200 字符）
     */
    private String messagePreview;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;
}
