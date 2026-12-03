package com.yeyuchunlan.codeloombackend.model.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 管理端事件摘要（不含 longtext）。
 */
@Data
public class ChatEventSummaryVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 事件 id
     */
    private Long id;

    /**
     * 本轮对话标识
     */
    private String turnId;

    /**
     * 轮内序号
     */
    private Integer seq;

    /**
     * 工具轮次
     */
    private Integer round;

    /**
     * 事件类型
     */
    private String eventType;

    /**
     * user / assistant / tool
     */
    private String role;

    /**
     * 工具名
     */
    private String toolName;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 内容长度（字符）
     */
    private Long contentLength;

    /**
     * 思考内容长度（字符）
     */
    private Long reasoningLength;

    /**
     * 工具结果长度（字符）
     */
    private Long toolResultLength;

    /**
     * 内容摘要（最多 200 字）
     */
    private String contentPreview;
}
