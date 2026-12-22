package com.yeyuchunlan.codeloombackend.model.enums;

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
}
