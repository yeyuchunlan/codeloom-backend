package com.yeyuchunlan.codeloombackend.generation.message;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * 最终回复原文消息（内部流消息，仅用于事件落库，不转发前端）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
public class FinalTextMessage extends StreamMessage {

    private String text;

    private String thinking;

    public FinalTextMessage(String text, String thinking) {
        super(StreamMessageTypeEnum.FINAL_TEXT.getValue());
        this.text = text;
        this.thinking = thinking;
    }
}
