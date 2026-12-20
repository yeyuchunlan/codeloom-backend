package com.yeyuchunlan.codeloombackend.model.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 对话历史视图对象。
 */
@Data
public class ChatHistoryVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * id
     */
    private Long id;

    /**
     * 消息内容
     */
    private String message;

    /**
     * 深度思考（仅 AI 行有值）
     */
    private String reasoningContent;

    /**
     * 消息类型：user/ai
     */
    private String messageType;

    /**
     * 应用 ID
     */
    private Long appId;

    /**
     * 创建用户 ID
     */
    private Long userId;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;
}
