package com.yeyuchunlan.codeloombackend.model.enums;

import lombok.Getter;

/**
 * 一轮对话的结束状态。
 */
@Getter
public enum ChatTurnUsageStatusEnum {

    SUCCESS("success", "已完成"),
    CANCELLED("cancelled", "已停止"),
    FAILED("failed", "失败"),
    INCOMPLETE("incomplete", "未完整记录");

    private final String value;

    private final String text;

    ChatTurnUsageStatusEnum(String value, String text) {
        this.value = value;
        this.text = text;
    }
}
