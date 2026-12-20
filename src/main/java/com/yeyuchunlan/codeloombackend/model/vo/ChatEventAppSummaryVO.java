package com.yeyuchunlan.codeloombackend.model.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 管理端事件应用摘要（按应用聚合）。
 */
@Data
public class ChatEventAppSummaryVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 应用 ID
     */
    private Long appId;

    /**
     * 应用名称
     */
    private String appName;

    /**
     * 代码生成类型
     */
    private String codeGenType;

    /**
     * 应用所有者 id
     */
    private Long userId;

    /**
     * 轮次数量
     */
    private Long turnCount;

    /**
     * 事件数量
     */
    private Long eventCount;

    /**
     * 失败事件数量
     */
    private Long errorCount;

    /**
     * 最近一次事件时间
     */
    private LocalDateTime lastEventTime;
}
