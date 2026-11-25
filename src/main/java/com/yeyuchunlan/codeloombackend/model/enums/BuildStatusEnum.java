package com.yeyuchunlan.codeloombackend.model.enums;

import lombok.Getter;

/**
 * Vue 项目构建状态枚举
 *
 * @author yeyuchunlan
 */
@Getter
public enum BuildStatusEnum {

    NOT_BUILT("未构建", "not_built"),
    BUILDING("构建中", "building"),
    SUCCESS("构建成功", "success"),
    FAILED("构建失败", "failed");

    private final String text;
    private final String value;

    BuildStatusEnum(String text, String value) {
        this.text = text;
        this.value = value;
    }
}
