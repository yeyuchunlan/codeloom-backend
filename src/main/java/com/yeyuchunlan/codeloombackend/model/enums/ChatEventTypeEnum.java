package com.yeyuchunlan.codeloombackend.model.enums;

import lombok.Getter;

/**
 * 聊天事件类型（用于结构化可回放日志）。
 */
@Getter
public enum ChatEventTypeEnum {

    USER_MESSAGE("用户消息", "USER_MESSAGE"),
    ASSISTANT_TOOL_ROUND("工具调用轮", "ASSISTANT_TOOL_ROUND"),
    TOOL_RESULT("工具执行结果", "TOOL_RESULT"),
    ASSISTANT_FINAL("最终回复", "ASSISTANT_FINAL"),
    ERROR("错误", "ERROR"),
    CONTEXT_SUMMARY("上下文摘要", "CONTEXT_SUMMARY");

    /**
     * 中文描述
     */
    private final String text;

    /**
     * 枚举值
     */
    private final String value;

    ChatEventTypeEnum(String text, String value) {
        this.text = text;
        this.value = value;
    }
}
