package com.yeyuchunlan.codeloombackend.generation.message;

import lombok.Getter;

/**
 * 流式消息类型枚举。
 */
@Getter
public enum StreamMessageTypeEnum {

    AI_RESPONSE("ai_response", "AI响应"),
    THINKING("thinking", "AI思维链"),
    FILE_STREAM("file_stream", "文件写入流"),
    TOOL_REQUEST("tool_request", "工具请求"),
    TOOL_EXECUTED("tool_executed", "工具执行结果"),
    TOOL_ROUND("tool_round", "工具调用轮"),
    FINAL_TEXT("final_text", "最终回复原文"),
    TURN_USAGE("turn_usage", "本轮用量");

    private final String value;
    private final String text;

    StreamMessageTypeEnum(String value, String text) {
        this.value = value;
        this.text = text;
    }

    /**
     * 根据值获取枚举
     */
    public static StreamMessageTypeEnum getEnumByValue(String value) {
        for (StreamMessageTypeEnum typeEnum : values()) {
            if (typeEnum.getValue().equals(value)) {
                return typeEnum;
            }
        }
        return null;
    }
}

