package com.yeyuchunlan.codeloombackend.core;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.config.MemoryProperties;
import com.yeyuchunlan.codeloombackend.core.handler.TurnAccumulator;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.enums.ChatEventTypeEnum;
import com.yeyuchunlan.codeloombackend.model.enums.ChatHistoryMessageTypeEnum;
import com.yeyuchunlan.codeloombackend.service.ChatEventLogService;
import com.yeyuchunlan.codeloombackend.service.ChatHistoryService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 单轮对话落库服务：事务内写 chat_history 的 AI 行 + chat_event_log 批量事件。
 * 事务方法内不捕获异常，由调用方记录日志，避免部分提交。
 */
@Service
@Slf4j
public class TurnFlushService {

    @Resource
    private ChatHistoryService chatHistoryService;

    @Resource
    private ChatEventLogService chatEventLogService;

    @Resource
    private MemoryProperties memoryProperties;

    @Transactional(rollbackFor = Exception.class)
    public void flushSuccess(TurnAccumulator accumulator) {
        flush(accumulator, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public void flushError(TurnAccumulator accumulator, String errorMessage) {
        flush(accumulator, StrUtil.blankToDefault(errorMessage, "unknown error"));
    }

    private void flush(TurnAccumulator accumulator, String errorMessage) {
        boolean failed = StrUtil.isNotBlank(errorMessage);
        String thinking = StrUtil.emptyToNull(accumulator.getThinking());

        // chat_history：只写 AI 行；失败时沿用现状文案，展示层不变
        String aiText = failed ? "AI回复失败: " + errorMessage : accumulator.getDisplay();
        if (StrUtil.isNotBlank(aiText)) {
            chatHistoryService.addChatMessage(accumulator.getAppId(), aiText,
                    ChatHistoryMessageTypeEnum.AI.getValue(), accumulator.getUserId(), thinking);
        }

        // chat_event_log：按轮结构化批量写
        List<ChatEventLog> events = new ArrayList<>();
        int seq = 0;
        events.add(newEvent(accumulator, seq++, 0, "user", ChatEventTypeEnum.USER_MESSAGE.getValue())
                .content(accumulator.getUserMessage())
                .build());

        for (TurnAccumulator.ToolRound round : accumulator.getRounds()) {
            events.add(newEvent(accumulator, seq++, round.getRoundNo(), "assistant",
                    ChatEventTypeEnum.ASSISTANT_TOOL_ROUND.getValue())
                    .content(StrUtil.emptyToNull(round.getText()))
                    .reasoningContent(StrUtil.emptyToNull(round.getThinking()))
                    .toolCalls(JSONUtil.toJsonStr(round.getToolCalls()))
                    .build());
            for (TurnAccumulator.ToolResult result : accumulator.getResults()) {
                if (result.getRoundNo() != round.getRoundNo()) {
                    continue;
                }
                events.add(newEvent(accumulator, seq++, result.getRoundNo(), "tool",
                        ChatEventTypeEnum.TOOL_RESULT.getValue())
                        .toolCallId(result.getToolCallId())
                        .toolName(result.getToolName())
                        .toolResult(truncate(result.getResult()))
                        .build());
            }
        }

        events.add(newEvent(accumulator, seq, 0, "assistant",
                failed ? ChatEventTypeEnum.ERROR.getValue() : ChatEventTypeEnum.ASSISTANT_FINAL.getValue())
                .content(failed ? errorMessage : accumulator.getFinalText())
                .reasoningContent(failed ? null : StrUtil.emptyToNull(accumulator.getFinalThinking()))
                .build());

        if (!chatEventLogService.saveBatchEvents(events)) {
            throw new RuntimeException("chat_event_log 批量写入失败, turnId=" + accumulator.getTurnId());
        }
        log.info("轮次落库完成: turnId={}, eventCount={}, failed={}", accumulator.getTurnId(), events.size(), failed);
    }

    private ChatEventLog.ChatEventLogBuilder newEvent(TurnAccumulator accumulator, int seq, int round,
                                                      String role, String eventType) {
        return ChatEventLog.builder()
                .appId(accumulator.getAppId())
                .memoryId(String.valueOf(accumulator.getAppId()))
                .turnId(accumulator.getTurnId())
                .seq(seq)
                .round(round)
                .codeGenType(accumulator.getCodeGenType())
                .role(role)
                .eventType(eventType)
                .userId(accumulator.getUserId());
    }

    private String truncate(String text) {
        if (text == null) {
            return null;
        }
        int maxChars = memoryProperties.getToolResultMaxChars();
        return text.length() > maxChars
                ? text.substring(0, maxChars)
                        + "\n...[内容过长已截断，如需完整内容请重新调用 readFile 读取该文件]"
                : text;
    }
}
