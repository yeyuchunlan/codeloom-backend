package com.yeyuchunlan.codeloombackend.model.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户聚合统计（Mapper 查询结果）。
 */
@Data
public class UserStatsVO {

    /**
     * 用户 ID
     */
    private Long userId;

    /**
     * 应用数量
     */
    private Long appCount;

    /**
     * 轮次数量
     */
    private Long turnCount;

    /**
     * 最近活跃时间
     */
    private LocalDateTime lastActiveTime;
}
