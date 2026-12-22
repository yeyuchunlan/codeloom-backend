package com.yeyuchunlan.codeloombackend.generation.stream;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.mybatisflex.core.query.QueryWrapper;
import com.yeyuchunlan.codeloombackend.generation.stream.TurnAccumulator;
import com.yeyuchunlan.codeloombackend.mapper.AppMapper;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.entity.ChatTurnUsage;
import com.yeyuchunlan.codeloombackend.model.enums.ChatEventTypeEnum;
import com.yeyuchunlan.codeloombackend.model.enums.ChatTurnUsageStatusEnum;
import com.yeyuchunlan.codeloombackend.service.ChatEventLogService;
import com.yeyuchunlan.codeloombackend.service.ChatHistoryService;
import com.yeyuchunlan.codeloombackend.service.ChatTurnUsageService;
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

    public static final String STOPPED_MARK = "（已停止生成）";

    @Resource
    private ChatHistoryService chatHistoryService;

    @Resource
    private ChatEventLogService chatEventLogService;

    @Resource
    private ChatTurnUsageService chatTurnUsageService;

    @Resource
    private AppMapper appMapper;

    /**
     * 成功收尾：写 chat_history 的 AI 行与事件日志。
     */
    @Transactional(rollbackFor = Exception.class)
    public void flushSuccess(TurnAccumulator accumulator) {
        flush(accumulator, null, false);
    }

    /**
     * 失败收尾：写错误文案并落 ERROR 事件。
     */
    @Transactional(rollbackFor = Exception.class)
    public void flushError(TurnAccumulator accumulator, String errorMessage) {
        flush(accumulator, StrUtil.blankToDefault(errorMessage, "unknown error"), false);
    }

    /**
     * 停止/断连收尾：幂等，只写一次 AI 行与 ASSISTANT_FINAL 事件，不写 ERROR。
     *
     * @return 本次是否真正执行了落库
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean flushCancelled(TurnAccumulator accumulator) {
        if (!accumulator.markCancelled()) {
            return false;
        }
        flush(accumulator, null, true);
        return true;
    }

    /**
     * 已停止轮次的展示文本：原文本 + 尾注；空文本只留尾注。
     */
    public static String stoppedText(String text) {
        return StrUtil.isBlank(text) ? STOPPED_MARK : text + "\n\n" + STOPPED_MARK;
    }

    private void flush(TurnAccumulator accumulator, String errorMessage, boolean stopped) {
        if (appMapper.selectCountByQuery(QueryWrapper.create()
                .eq("id", accumulator.getAppId())
                .eq("isDelete", 0)) == 0) {
            log.info("应用已删除，跳过本轮落库: appId={}, turnId={}",
                    accumulator.getAppId(), accumulator.getTurnId());
            return;
        }
        boolean failed = StrUtil.isNotBlank(errorMessage);

        // chat_history：只写 AI 行；失败时沿用现状文案，停止时追加尾注
        String aiText = failed ? "AI回复失败: " + errorMessage
                : stopped ? stoppedText(accumulator.getDisplay())
                : accumulator.getDisplay();
        if (StrUtil.isNotBlank(aiText)) {
            accumulator.failPendingSegmentActions();
            if (failed) {
                accumulator.appendSegmentText(accumulator.getDisplaySegments().isEmpty()
                        ? aiText : "\n\n" + aiText);
            } else if (stopped) {
                if (accumulator.getDisplaySegments().isEmpty()) {
                    accumulator.appendSegmentText(aiText);
                } else {
                    accumulator.appendSegmentText("\n\n" + STOPPED_MARK);
                }
            } else if (accumulator.getDisplaySegments().isEmpty()) {
                accumulator.appendSegmentText(aiText);
            }
            String displaySegments = JSONUtil.toJsonStr(accumulator.getDisplaySegments());
            chatHistoryService.addAiMessage(accumulator.getAppId(), aiText, accumulator.getUserId(),
                    accumulator.getTurnId(), displaySegments);
        }

        ChatTurnUsageStatusEnum status = failed ? ChatTurnUsageStatusEnum.FAILED
                : stopped ? ChatTurnUsageStatusEnum.CANCELLED
                : accumulator.isTerminalUsageReported() ? ChatTurnUsageStatusEnum.SUCCESS
                : ChatTurnUsageStatusEnum.INCOMPLETE;
        chatTurnUsageService.saveIfAbsent(ChatTurnUsage.builder()
                .turnId(accumulator.getTurnId())
                .appId(accumulator.getAppId())
                .userId(accumulator.getUserId())
                .inputTokens(accumulator.getInputTokens())
                .outputTokens(accumulator.getOutputTokens())
                .totalTokens(accumulator.getTotalTokens())
                .modelCallCount(accumulator.getCompletedModelCallCount())
                .toolCallCount(accumulator.getResults().size())
                .modelName(StrUtil.emptyToNull(accumulator.getModelName()))
                .durationMs(accumulator.getDurationMs())
                .status(status.getValue())
                .build());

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
                        .toolResult(result.getResult())
                        .build());
            }
        }

        String finalContent = failed ? errorMessage
                : stopped ? stoppedText(accumulator.getModelText())
                : accumulator.getFinalText();
        events.add(newEvent(accumulator, seq, 0, "assistant",
                failed ? ChatEventTypeEnum.ERROR.getValue() : ChatEventTypeEnum.ASSISTANT_FINAL.getValue())
                .content(finalContent)
                // 停止轮不写 reasoning，避免与工具轮分段重复
                .reasoningContent(failed || stopped ? null : StrUtil.emptyToNull(accumulator.getFinalThinking()))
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
                .turnId(accumulator.getTurnId())
                .seq(seq)
                .round(round)
                .codeGenType(accumulator.getCodeGenType())
                .role(role)
                .eventType(eventType)
                .userId(accumulator.getUserId());
    }

}
