package com.yeyuchunlan.codeloombackend.model.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 应用聚合统计（Mapper 查询结果）。
 */
@Data
public class AppStatsVO {

    /**
     * 应用 ID
     */
    private Long appId;

    /**
     * 轮次数量
     */
    private Long turnCount;

    /**
     * 最近生成时间
     */
    private LocalDateTime lastGenTime;

    /**
     * 近期失败事件数
     */
    private Long errorCount;

    /**
     * 最近一轮状态
     */
    private String status;
}
