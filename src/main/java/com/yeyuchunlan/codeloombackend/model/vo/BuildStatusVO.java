package com.yeyuchunlan.codeloombackend.model.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * Vue 项目构建状态。
 *
 * @author yeyuchunlan
 */
@Data
public class BuildStatusVO implements Serializable {

    /**
     * 应用 ID
     */
    private Long appId;

    /**
     * 构建状态（BuildStatusEnum.value）
     */
    private String status;

    /**
     * 构建阶段（BuildStageEnum.value），仅构建中可能非空
     */
    private String stage;

    /**
     * 用户可见的提示信息
     */
    private String message;

    /**
     * 状态更新时间（毫秒时间戳）
     */
    private Long updatedTime;

    @Serial
    private static final long serialVersionUID = 1L;
}
