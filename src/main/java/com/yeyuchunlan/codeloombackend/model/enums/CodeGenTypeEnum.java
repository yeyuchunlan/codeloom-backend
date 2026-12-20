package com.yeyuchunlan.codeloombackend.model.enums;

import cn.hutool.core.util.ObjUtil;
import lombok.Getter;
/**
 * 代码生成类型枚举。
 *
 * @author yeyuchunlan
 */
@Getter
public enum CodeGenTypeEnum {

    HTML("原生 HTML 模式", "html"),
    MULTI_FILE("原生多文件模式", "multi_file"),
    VUE_PROJECT("Vue 工程模式", "vue_project");


    /**
     * 中文描述
     */
    private final String text;
    /**
     * 枚举值
     */
    private final String value;

    CodeGenTypeEnum(String text, String value) {
        this.text = text;
        this.value = value;
    }

    /**
     * 根据枚举值获取枚举，不存在返回 null。
     *
     * @param value 枚举值
     * @return 匹配的枚举，不存在返回 null
     */
    public static CodeGenTypeEnum getEnumByValue(String value) {
        if (ObjUtil.isEmpty(value)) {
            return null;
        }
        for (CodeGenTypeEnum anEnum : CodeGenTypeEnum.values()) {
            if (anEnum.value.equals(value)) {
                return anEnum;
            }
        }
        return null;
    }
}