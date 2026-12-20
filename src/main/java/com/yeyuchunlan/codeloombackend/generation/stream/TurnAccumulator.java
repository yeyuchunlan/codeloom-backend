package com.yeyuchunlan.codeloombackend.generation.stream;

import com.yeyuchunlan.codeloombackend.generation.message.ToolRoundMessage;
import lombok.Getter;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 单轮对话聚合上下文（流式阶段只聚合，轮末统一落库）。
 */
@Getter
public class TurnAccumulator {

    private final long appId;

    private final long userId;

    private final String turnId;

    private final String codeGenType;

    private final String userMessage;

    private final StringBuilder displayBuilder = new StringBuilder();

    private final StringBuilder modelTextBuilder = new StringBuilder();

    private final StringBuilder thinkingBuilder = new StringBuilder();

    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    private final List<ToolRound> rounds = new ArrayList<>();

    private final List<ToolResult> results = new ArrayList<>();

    private String finalText;

    private String finalThinking;

    private int roundNo;

    public TurnAccumulator(long appId, long userId, String turnId, String codeGenType, String userMessage) {
        this.appId = appId;
        this.userId = userId;
        this.turnId = turnId;
        this.codeGenType = codeGenType;
        this.userMessage = userMessage;
    }

    /**
     * 追加展示文本（写 chat_history 用）。
     */
    public void appendDisplay(String chunk) {
        if (chunk != null && !chunk.isEmpty()) {
            displayBuilder.append(chunk);
        }
    }

    /**
     * 展示文本（写 chat_history 用）。
     */
    public String getDisplay() {
        return displayBuilder.toString();
    }

    /**
     * 追加模型纯文本（不含工具动作标记，写「已停止」事件的 content / 记忆用）。
     */
    public void appendModelText(String chunk) {
        if (chunk != null && !chunk.isEmpty()) {
            modelTextBuilder.append(chunk);
        }
    }

    /**
     * 模型纯文本（不含工具动作标记，写「已停止」事件的 content / 记忆用）。
     */
    public String getModelText() {
        return modelTextBuilder.toString();
    }

    /**
     * 标记本轮为已取消；只有第一次调用返回 true，保证取消收尾幂等。
     */
    public boolean markCancelled() {
        return cancelled.compareAndSet(false, true);
    }

    /**
     * 追加深度思考增量（每轮所有思考合并为一条）。
     */
    public void appendThinking(String chunk) {
        if (chunk != null && !chunk.isEmpty()) {
            thinkingBuilder.append(chunk);
        }
    }

    /**
     * 合并后的深度思考文本。
     */
    public String getThinking() {
        return thinkingBuilder.toString();
    }

    /**
     * 记录最终回复文本。
     */
    public void setFinalText(String finalText) {
        this.finalText = finalText;
    }

    /**
     * 记录最终回复自身的思考段（与合并思考区分）。
     */
    public void setFinalThinking(String finalThinking) {
        this.finalThinking = finalThinking;
    }

    /**
     * 记录一轮工具调用（来自 onIntermediateResponse 的完整 AiMessage）。
     */
    public void addRound(String text, List<ToolRoundMessage.ToolCallItem> toolCalls, String thinking) {
        roundNo++;
        rounds.add(new ToolRound(roundNo, text, toolCalls == null ? List.of() : toolCalls, thinking));
    }

    /**
     * 记录一条工具执行结果。
     */
    public void addResult(String toolCallId, String toolName, String result) {
        results.add(new ToolResult(roundNo, toolCallId, toolName, result));
    }

    @Getter
    public static class ToolRound {

        private final int roundNo;

        private final String text;

        private final List<ToolRoundMessage.ToolCallItem> toolCalls;

        private final String thinking;

        public ToolRound(int roundNo, String text, List<ToolRoundMessage.ToolCallItem> toolCalls, String thinking) {
            this.roundNo = roundNo;
            this.text = text;
            this.toolCalls = toolCalls;
            this.thinking = thinking;
        }
    }

    @Getter
    public static class ToolResult {

        private final int roundNo;

        private final String toolCallId;

        private final String toolName;

        private final String result;

        public ToolResult(int roundNo, String toolCallId, String toolName, String result) {
            this.roundNo = roundNo;
            this.toolCallId = toolCallId;
            this.toolName = toolName;
            this.result = result;
        }
    }
}
