package com.yeyuchunlan.codeloombackend.model.enums;

import cn.hutool.core.util.ObjUtil;
import lombok.Getter;
/**
 * 聊天历史消息类型枚举。
 *
 * @author yeyuchunlan
 */
@Getter
public enum ChatHistoryMessageTypeEnum {

    USER("用户", "user"),
    AI("AI", "ai");

    /**
     * 中文描述
     */
    private final String text;

    /**
     * 枚举值
     */
    private final String value;

    ChatHistoryMessageTypeEnum(String text, String value) {
        this.text = text;
        this.value = value;
    }

    /**
     * 根据枚举值获取枚举，不存在返回 null。
     *
     * @param value 枚举值
     * @return 匹配的枚举，不存在返回 null
     */
    public static ChatHistoryMessageTypeEnum getEnumByValue(String value) {
        if (ObjUtil.isEmpty(value)) {
            return null;
        }
        for (ChatHistoryMessageTypeEnum anEnum : ChatHistoryMessageTypeEnum.values()) {
            if (anEnum.value.equals(value)) {
                return anEnum;
            }
        }
        return null;
    }
}
