package com.yeyuchunlan.codeloombackend.generation.message;

import dev.langchain4j.data.message.AiMessage;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 工具调用轮消息（内部流消息，仅用于事件落库，不转发前端）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
public class ToolRoundMessage extends StreamMessage {

    private String text;

    private String thinking;

    private List<ToolCallItem> toolCalls;

    public ToolRoundMessage(AiMessage aiMessage) {
        super(StreamMessageTypeEnum.TOOL_ROUND.getValue());
        this.text = aiMessage.text();
        this.thinking = aiMessage.thinking();
        this.toolCalls = aiMessage.toolExecutionRequests() == null ? List.of()
                : aiMessage.toolExecutionRequests().stream()
                        .map(request -> new ToolCallItem(request.id(), request.name(), request.arguments()))
                        .toList();
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ToolCallItem {

        private String id;

        private String name;

        private String arguments;
    }
}
