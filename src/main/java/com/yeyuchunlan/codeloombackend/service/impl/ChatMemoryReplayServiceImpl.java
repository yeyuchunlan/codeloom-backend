package com.yeyuchunlan.codeloombackend.service.impl;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.ai.model.message.ToolRoundMessage;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.enums.ChatEventTypeEnum;
import com.yeyuchunlan.codeloombackend.service.ChatEventLogService;
import com.yeyuchunlan.codeloombackend.service.ChatMemoryReplayService;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.ChatMemory;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 基于 chat_event_log 的 memory 回放实现。
 */
@Service
@Slf4j
public class ChatMemoryReplayServiceImpl implements ChatMemoryReplayService {

    @Resource
    private ChatEventLogService chatEventLogService;

    @Override
    public int rebuild(long appId, ChatMemory chatMemory, int maxEvents) {
        try {
            List<ChatEventLog> events = chatEventLogService.listRecentForReplay(appId, maxEvents);
            if (events.isEmpty()) {
                return 0;
            }
            int start = findFirstUserMessage(events);
            if (start < 0) {
                return 0;
            }
            List<ChatMessage> messages = toMessages(events.subList(start, events.size()));
            if (messages.isEmpty()) {
                return 0;
            }
            chatMemory.set(messages);
            log.info("记忆回放完成, appId={}, events={}, messages={}", appId, events.size() - start, messages.size());
            return messages.size();
        } catch (Exception e) {
            log.error("记忆回放失败, appId={}", appId, e);
            return 0;
        }
    }

    private int findFirstUserMessage(List<ChatEventLog> events) {
        for (int i = 0; i < events.size(); i++) {
            if (ChatEventTypeEnum.USER_MESSAGE.getValue().equals(events.get(i).getEventType())) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 按轮分组重建消息：含 ERROR 的轮整轮跳过；工具轮按 toolCallId 配对，缺结果则整轮丢弃。
     */
    private List<ChatMessage> toMessages(List<ChatEventLog> events) {
        List<ChatMessage> messages = new ArrayList<>();
        List<ChatEventLog> turn = new ArrayList<>();
        for (ChatEventLog event : events) {
            if (ChatEventTypeEnum.USER_MESSAGE.getValue().equals(event.getEventType()) && !turn.isEmpty()) {
                appendTurn(messages, turn);
                turn = new ArrayList<>();
            }
            turn.add(event);
        }
        if (!turn.isEmpty()) {
            appendTurn(messages, turn);
        }
        return messages;
    }

    private void appendTurn(List<ChatMessage> messages, List<ChatEventLog> turn) {
        boolean failed = turn.stream()
                .anyMatch(event -> ChatEventTypeEnum.ERROR.getValue().equals(event.getEventType()));
        if (failed) {
            return;
        }
        for (int i = 0; i < turn.size(); i++) {
            ChatEventLog event = turn.get(i);
            String eventType = event.getEventType();
            if (ChatEventTypeEnum.USER_MESSAGE.getValue().equals(eventType)) {
                if (StrUtil.isNotBlank(event.getContent())) {
                    messages.add(UserMessage.from(event.getContent()));
                }
            } else if (ChatEventTypeEnum.ASSISTANT_TOOL_ROUND.getValue().equals(eventType)) {
                i = appendToolRound(messages, turn, i);
            } else if (ChatEventTypeEnum.ASSISTANT_FINAL.getValue().equals(eventType)) {
                if (event.getContent() != null) {
                    AiMessage.Builder builder = AiMessage.builder().text(event.getContent());
                    if (StrUtil.isNotBlank(event.getReasoningContent())) {
                        builder.thinking(event.getReasoningContent());
                    }
                    messages.add(builder.build());
                }
            }
            // TOOL_RESULT 孤立 / ERROR：跳过
        }
    }

    /**
     * 处理一条工具轮事件及其后续结果，返回最后一个被消费的事件下标。
     */
    private int appendToolRound(List<ChatMessage> messages, List<ChatEventLog> turn, int roundIndex) {
        List<ToolRoundMessage.ToolCallItem> calls = parseToolCalls(turn.get(roundIndex).getToolCalls());
        int next = roundIndex + 1;
        Map<String, ChatEventLog> resultsById = new HashMap<>();
        while (next < turn.size()
                && ChatEventTypeEnum.TOOL_RESULT.getValue().equals(turn.get(next).getEventType())) {
            ChatEventLog resultEvent = turn.get(next);
            if (resultEvent.getToolCallId() != null) {
                resultsById.put(resultEvent.getToolCallId(), resultEvent);
            }
            next++;
        }
        if (calls.isEmpty()) {
            return next - 1;
        }
        boolean complete = calls.stream().allMatch(call -> resultsById.containsKey(call.getId()));
        if (!complete) {
            log.debug("回放丢弃未应答完整的工具轮, turnId={}, round={}",
                    turn.get(roundIndex).getTurnId(), turn.get(roundIndex).getRound());
            return next - 1;
        }
        List<ToolExecutionRequest> requests = calls.stream()
                .map(call -> ToolExecutionRequest.builder()
                        .id(call.getId())
                        .name(call.getName())
                        .arguments(StrUtil.nullToEmpty(call.getArguments()))
                        .build())
                .toList();
        messages.add(AiMessage.builder()
                .text(turn.get(roundIndex).getContent())
                .thinking(turn.get(roundIndex).getReasoningContent())
                .toolExecutionRequests(requests)
                .build());
        for (ToolExecutionRequest request : requests) {
            ChatEventLog resultEvent = resultsById.get(request.id());
            messages.add(ToolExecutionResultMessage.from(
                    request.id(), request.name(), StrUtil.nullToEmpty(resultEvent.getToolResult())));
        }
        return next - 1;
    }

    private List<ToolRoundMessage.ToolCallItem> parseToolCalls(String toolCallsJson) {
        if (StrUtil.isBlank(toolCallsJson)) {
            return List.of();
        }
        return JSONUtil.parseArray(toolCallsJson).toList(ToolRoundMessage.ToolCallItem.class);
    }
}
