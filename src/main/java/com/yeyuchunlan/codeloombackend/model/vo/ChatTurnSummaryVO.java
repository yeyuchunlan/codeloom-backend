package com.yeyuchunlan.codeloombackend.model.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 管理端事件轮次摘要（按 turnId 聚合）。
 */
@Data
public class ChatTurnSummaryVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 本轮对话标识
     */
    private String turnId;

    /**
     * 开始时间
     */
    private LocalDateTime startTime;

    /**
     * 结束时间
     */
    private LocalDateTime endTime;

    /**
     * 工具轮数（round 最大值）
     */
    private Integer toolRounds;

    /**
     * 事件数量
     */
    private Long eventCount;

    /**
     * 工具结果数量
     */
    private Long toolCount;

    /**
     * 状态：completed / stopped / failed / summary
     */
    private String status;

    /**
     * 首条用户消息摘要
     */
    private String userPreview;
}
