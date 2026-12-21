package com.yeyuchunlan.codeloombackend.model.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 应用视图对象。
 */
@Data
public class AppVO implements Serializable {

    /**
     * id
     */
    private Long id;

    /**
     * 应用名称
     */
    private String appName;

    /**
     * 应用封面
     */
    private String cover;

    /**
     * 应用初始化的 prompt
     */
    private String initPrompt;

    /**
     * 代码生成类型（枚举）
     */
    private String codeGenType;

    /**
     * 部署标识
     */
    private String deployKey;

    /**
     * 部署时间
     */
    private LocalDateTime deployedTime;

    /**
     * 优先级
     */
    private Integer priority;

    /**
     * 创建用户 ID
     */
    private Long userId;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 创建用户信息
     */
    private UserVO user;

    /**
     * 轮次数量（admin 列表与我的应用列表填充）
     */
    private Long turnCount;

    /**
     * 近期失败事件数（仅 admin 列表填充）
     */
    private Long errorCount;

    /**
     * 最近生成时间（admin 列表与我的应用列表填充）
     */
    private LocalDateTime lastGenTime;

    /**
     * 最近一轮生成状态（仅我的应用列表填充）
     */
    private String lastTurnStatus;

    @Serial
    private static final long serialVersionUID = 1L;
}
