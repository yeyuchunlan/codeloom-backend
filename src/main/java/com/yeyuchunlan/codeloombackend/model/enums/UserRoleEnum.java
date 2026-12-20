package com.yeyuchunlan.codeloombackend.model.enums;

import cn.hutool.core.util.ObjUtil;
import lombok.Getter;
/**
 * 用户角色枚举。
 *
 * @author yeyuchunlan
 */
@Getter
public enum UserRoleEnum {

    USER("用户", "user"),
    ADMIN("管理员", "admin");

    /**
     * 中文描述
     */
    private final String text;

    /**
     * 枚举值
     */
    private final String value;

    UserRoleEnum(String text, String value) {
        this.text = text;
        this.value = value;
    }

    /**
     * 根据枚举值获取枚举，不存在返回 null。
     *
     * @param value 枚举值
     * @return 匹配的枚举，不存在返回 null
     */
    public static UserRoleEnum getEnumByValue(String value) {
        if (ObjUtil.isEmpty(value)) {
            return null;
        }
        for (UserRoleEnum anEnum : UserRoleEnum.values()) {
            if (anEnum.value.equals(value)) {
                return anEnum;
            }
        }
        return null;
    }
}