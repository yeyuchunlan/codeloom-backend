package com.yeyuchunlan.codeloombackend.model.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 对话历史管理端列表行（预览与名称）。
 */
@Data
public class ChatHistoryAdminVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * id
     */
    private Long id;

    /**
     * 消息预览（最多 200 字符）
     */
    private String messagePreview;

    /**
     * 消息类型：user/ai
     */
    private String messageType;

    /**
     * 应用 ID
     */
    private Long appId;

    /**
     * 应用名称
     */
    private String appName;

    /**
     * 创建用户 ID
     */
    private Long userId;

    /**
     * 用户昵称
     */
    private String userName;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;
}
