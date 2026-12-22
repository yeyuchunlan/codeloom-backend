package com.yeyuchunlan.codeloombackend.model.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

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
     * 按时间顺序组织的文字、思考与工具动作
     */
    private List<ChatHistorySegmentVO> segments;

    /**
     * 消息类型：user/ai
     */
    private String messageType;

    /**
     * 一轮对话标识
     */
    private String turnId;

    /**
     * AI 行所属轮次的用量，用户行不重复返回
     */
    private ChatTurnUsageVO turnUsage;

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
