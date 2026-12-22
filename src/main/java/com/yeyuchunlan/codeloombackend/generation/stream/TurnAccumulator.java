package com.yeyuchunlan.codeloombackend.generation.stream;

import com.yeyuchunlan.codeloombackend.generation.message.ToolRoundMessage;
import com.yeyuchunlan.codeloombackend.model.vo.ChatHistorySegmentVO;
import lombok.AccessLevel;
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

    @Getter(AccessLevel.NONE)
    private final List<SegmentBuffer> segmentBuffers = new ArrayList<>();

    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    private final List<ToolRound> rounds = new ArrayList<>();

    private final List<ToolResult> results = new ArrayList<>();

    private String finalText;

    private String finalThinking;

    private int roundNo;

    private int modelCallCount;

    private Long inputTokens;

    private Long outputTokens;

    private Long totalTokens;

    private String modelName;

    private boolean terminalUsageReported;

    private final long startedAtNanos = System.nanoTime();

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

    public void appendSegmentText(String chunk) {
        appendSegmentText("text", chunk);
    }

    public void appendSegmentThinking(String chunk) {
        appendSegmentText("thinking", chunk);
    }

    private void appendSegmentText(String kind, String chunk) {
        if (chunk == null || chunk.isEmpty()) {
            return;
        }
        if (!segmentBuffers.isEmpty()) {
            SegmentBuffer tail = segmentBuffers.get(segmentBuffers.size() - 1);
            if (kind.equals(tail.kind)) {
                tail.appendText(chunk);
                return;
            }
        }
        SegmentBuffer segment = new SegmentBuffer(kind);
        segment.appendText(chunk);
        segmentBuffers.add(segment);
    }

    public void upsertSegmentAction(ChatHistorySegmentVO incoming) {
        SegmentBuffer existing = null;
        if (incoming.getId() != null) {
            for (SegmentBuffer segment : segmentBuffers) {
                if ("action".equals(segment.kind) && incoming.getId().equals(segment.id)) {
                    existing = segment;
                    break;
                }
            }
        }
        if (existing == null) {
            SegmentBuffer segment = new SegmentBuffer(incoming.getKind());
            segment.updateAction(incoming);
            segmentBuffers.add(segment);
            return;
        }
        existing.updateAction(incoming);
    }

    public void failPendingSegmentActions() {
        for (SegmentBuffer segment : segmentBuffers) {
            if ("action".equals(segment.kind) && "pending".equals(segment.state)) {
                segment.state = "failed";
            }
        }
    }

    public List<ChatHistorySegmentVO> getDisplaySegments() {
        List<ChatHistorySegmentVO> result = new ArrayList<>(segmentBuffers.size());
        for (SegmentBuffer segment : segmentBuffers) {
            result.add(segment.toView());
        }
        return result;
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

    /**
     * 记录提供商对整轮的最终累计用量；缺失的计数字段保持 null。
     */
    public void recordTerminalUsage(Long inputTokens, Long outputTokens, Long totalTokens,
                                    Integer modelCallCount, String modelName) {
        this.inputTokens = inputTokens;
        this.outputTokens = outputTokens;
        this.totalTokens = totalTokens;
        this.modelCallCount = modelCallCount == null ? 0 : modelCallCount;
        this.modelName = modelName;
        this.terminalUsageReported = true;
    }

    public int getCompletedModelCallCount() {
        return Math.max(modelCallCount, rounds.size());
    }

    public long getDurationMs() {
        return (System.nanoTime() - startedAtNanos) / 1_000_000;
    }

    private static final class SegmentBuffer {

        private final String kind;
        private final StringBuilder text = new StringBuilder();
        private String id;
        private String name;
        private String action;
        private String path;
        private Long size;
        private String summary;
        private String state;

        private SegmentBuffer(String kind) {
            this.kind = kind;
        }

        private void appendText(String chunk) {
            text.append(chunk);
        }

        private void updateAction(ChatHistorySegmentVO incoming) {
            id = incoming.getId();
            name = incoming.getName();
            action = incoming.getAction();
            path = incoming.getPath();
            size = incoming.getSize();
            summary = incoming.getSummary();
            state = incoming.getState();
        }

        private ChatHistorySegmentVO toView() {
            return ChatHistorySegmentVO.builder()
                    .kind(kind)
                    .text(text.isEmpty() ? null : text.toString())
                    .id(id)
                    .name(name)
                    .action(action)
                    .path(path)
                    .size(size)
                    .summary(summary)
                    .state(state)
                    .build();
        }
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
