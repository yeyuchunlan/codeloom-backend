package com.yeyuchunlan.codeloombackend.model.enums;

import lombok.Getter;

/**
 * Vue 项目构建阶段枚举。
 *
 * @author yeyuchunlan
 */
@Getter
public enum BuildStageEnum {

    INSTALLING("安装依赖", "installing"),
    BUILDING("构建中", "building"),
    VERIFYING("校验产物", "verifying");

    /**
     * 中文描述
     */
    private final String text;
    /**
     * 枚举值
     */
    private final String value;

    BuildStageEnum(String text, String value) {
        this.text = text;
        this.value = value;
    }
}
