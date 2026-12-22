package com.yeyuchunlan.codeloombackend.generation.memory;

import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.generation.config.MemoryProperties;
import com.yeyuchunlan.codeloombackend.generation.message.ToolRoundMessage;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.enums.ChatEventTypeEnum;
import com.yeyuchunlan.codeloombackend.service.ChatEventLogService;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.model.TokenCountEstimator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatMemoryReplayServiceImplTest {

    private ChatMemoryReplayServiceImpl service;
    private ChatEventLogService eventService;
    private MemoryProperties properties;
    private TokenCountEstimator estimator;
    private ToolResultMicroCompactor microCompactor;
    private ChatMemory chatMemory;

    @BeforeEach
    void setUp() {
        service = new ChatMemoryReplayServiceImpl();
        eventService = mock(ChatEventLogService.class);
        properties = new MemoryProperties();
        properties.setMaxTokens(100000);
        estimator = mock(TokenCountEstimator.class);
        microCompactor = mock(ToolResultMicroCompactor.class);
        chatMemory = mock(ChatMemory.class);
        when(estimator.estimateTokenCountInText(anyString()))
                .thenAnswer(invocation -> ((String) invocation.getArgument(0)).isEmpty() ? 0 : 1);
        when(estimator.estimateTokenCountInMessages(any())).thenAnswer(invocation -> {
            int count = 0;
            Iterable<?> messages = invocation.getArgument(0);
            for (Object ignored : messages) {
                count++;
            }
            return count;
        });
        when(microCompactor.compactIfNeeded(any())).thenAnswer(invocation -> invocation.getArgument(0));

        ReflectionTestUtils.setField(service, "chatEventLogService", eventService);
        ReflectionTestUtils.setField(service, "memoryProperties", properties);
        ReflectionTestUtils.setField(service, "tokenCountEstimator", estimator);
        ReflectionTestUtils.setField(service, "toolResultMicroCompactor", microCompactor);
    }

    private static ChatEventLog event(long id, String type, String content) {
        return ChatEventLog.builder()
                .id(id)
                .appId(10L)
                .turnId("turn-" + id)
                .eventType(type)
                .content(content)
                .build();
    }

    private static ChatEventLog user(long id, String content) {
        return event(id, ChatEventTypeEnum.USER_MESSAGE.getValue(), content);
    }

    private static ChatEventLog finalEvent(long id, String content) {
        return event(id, ChatEventTypeEnum.ASSISTANT_FINAL.getValue(), content);
    }

    private static ChatEventLog error(long id) {
        return event(id, ChatEventTypeEnum.ERROR.getValue(), "boom");
    }

    private static ChatEventLog toolRound(long id, String text, String toolCallsJson) {
        ChatEventLog event = event(id, ChatEventTypeEnum.ASSISTANT_TOOL_ROUND.getValue(), text);
        event.setToolCalls(toolCallsJson);
        return event;
    }

    private static ChatEventLog toolResult(long id, String callId, String toolName, String result) {
        ChatEventLog event = event(id, ChatEventTypeEnum.TOOL_RESULT.getValue(), null);
        event.setToolCallId(callId);
        event.setToolName(toolName);
        event.setToolResult(result);
        return event;
    }

    @SuppressWarnings("unchecked")
    private List<ChatMessage> captureMessages() {
        ArgumentCaptor<Iterable<ChatMessage>> captor = ArgumentCaptor.forClass(Iterable.class);
        verify(chatMemory).set(captor.capture());
        List<ChatMessage> messages = new ArrayList<>();
        captor.getValue().forEach(messages::add);
        return messages;
    }

    @Test
    void rebuild_无事件_返回0且不设置记忆() {
        when(eventService.getLatestSummary(10L)).thenReturn(null);
        when(eventService.listForReplayDesc(eq(10L), isNull(), isNull(), anyInt())).thenReturn(List.of());

        int count = service.rebuild(10, chatMemory, 100);

        assertThat(count).isZero();
        verify(chatMemory, never()).set(any(Iterable.class));
    }

    @Test
    void rebuild_正常对话_重建用户与AI消息() {
        when(eventService.getLatestSummary(10L)).thenReturn(null);
        ChatEventLog ai = finalEvent(2, "a1");
        ai.setReasoningContent("think");
        when(eventService.listForReplayDesc(eq(10L), isNull(), isNull(), anyInt()))
                .thenReturn(List.of(ai, user(1, "u1")));

        int count = service.rebuild(10, chatMemory, 100);

        assertThat(count).isEqualTo(2);
        List<ChatMessage> messages = captureMessages();
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0)).isInstanceOf(UserMessage.class);
        assertThat(((UserMessage) messages.get(0)).singleText()).isEqualTo("u1");
        AiMessage aiMessage = (AiMessage) messages.get(1);
        assertThat(aiMessage.text()).isEqualTo("a1");
        assertThat(aiMessage.thinking()).isEqualTo("think");
    }

    @Test
    void rebuild_首个用户消息前的事件被丢弃() {
        when(eventService.getLatestSummary(10L)).thenReturn(null);
        when(eventService.listForReplayDesc(eq(10L), isNull(), isNull(), anyInt()))
                .thenReturn(List.of(finalEvent(3, "a1"), user(2, "u1"), finalEvent(1, "pre")));

        int count = service.rebuild(10, chatMemory, 100);

        assertThat(count).isEqualTo(2);
        List<ChatMessage> messages = captureMessages();
        assertThat(((UserMessage) messages.get(0)).singleText()).isEqualTo("u1");
        assertThat(((AiMessage) messages.get(1)).text()).isEqualTo("a1");
    }

    @Test
    void rebuild_没有用户消息事件_返回0() {
        when(eventService.getLatestSummary(10L)).thenReturn(null);
        when(eventService.listForReplayDesc(eq(10L), isNull(), isNull(), anyInt()))
                .thenReturn(List.of(finalEvent(1, "a1")));

        assertThat(service.rebuild(10, chatMemory, 100)).isZero();
        verify(chatMemory, never()).set(any(Iterable.class));
    }

    @Test
    void rebuild_含ERROR的轮次整轮跳过() {
        when(eventService.getLatestSummary(10L)).thenReturn(null);
        when(eventService.listForReplayDesc(eq(10L), isNull(), isNull(), anyInt()))
                .thenReturn(List.of(
                        finalEvent(7, "a3"), user(6, "u3"),
                        finalEvent(5, "a2"), error(4), user(3, "u2"),
                        finalEvent(2, "a1"), user(1, "u1")));

        int count = service.rebuild(10, chatMemory, 100);

        assertThat(count).isEqualTo(4);
        List<ChatMessage> messages = captureMessages();
        assertThat(messages).extracting(m -> m instanceof UserMessage u ? u.singleText() : ((AiMessage) m).text())
                .containsExactly("u1", "a1", "u3", "a3");
    }

    @Test
    void rebuild_工具轮完整_配对重建AI工具调用与结果() {
        when(eventService.getLatestSummary(10L)).thenReturn(null);
        String calls = JSONUtil.toJsonStr(List.of(
                new ToolRoundMessage.ToolCallItem("c1", "readFile", "{\"relativeFilePath\":\"a\"}"),
                new ToolRoundMessage.ToolCallItem("c2", "listFiles", "{}")));
        ChatEventLog round = toolRound(2, "轮文本", calls);
        round.setReasoningContent("轮思考");
        when(eventService.listForReplayDesc(eq(10L), isNull(), isNull(), anyInt()))
                .thenReturn(List.of(
                        finalEvent(6, "done"),
                        toolResult(5, "c2", "listFiles", "r2"),
                        toolResult(4, "c1", "readFile", "r1"),
                        round,
                        user(1, "u1")));

        int count = service.rebuild(10, chatMemory, 100);

        assertThat(count).isEqualTo(5);
        List<ChatMessage> messages = captureMessages();
        assertThat(messages.get(0)).isInstanceOf(UserMessage.class);
        AiMessage toolAi = (AiMessage) messages.get(1);
        assertThat(toolAi.text()).isEqualTo("轮文本");
        assertThat(toolAi.thinking()).isEqualTo("轮思考");
        assertThat(toolAi.toolExecutionRequests()).hasSize(2);
        assertThat(toolAi.toolExecutionRequests().get(0).id()).isEqualTo("c1");
        assertThat(toolAi.toolExecutionRequests().get(0).name()).isEqualTo("readFile");
        assertThat(toolAi.toolExecutionRequests().get(0).arguments()).isEqualTo("{\"relativeFilePath\":\"a\"}");
        ToolExecutionResultMessage r1 = (ToolExecutionResultMessage) messages.get(2);
        assertThat(r1.id()).isEqualTo("c1");
        assertThat(r1.toolName()).isEqualTo("readFile");
        assertThat(r1.text()).isEqualTo("r1");
        ToolExecutionResultMessage r2 = (ToolExecutionResultMessage) messages.get(3);
        assertThat(r2.id()).isEqualTo("c2");
        assertThat(r2.text()).isEqualTo("r2");
        assertThat(((AiMessage) messages.get(4)).text()).isEqualTo("done");
    }

    @Test
    void rebuild_工具轮缺少结果_丢弃工具轮但保留最终回复() {
        when(eventService.getLatestSummary(10L)).thenReturn(null);
        String calls = JSONUtil.toJsonStr(List.of(
                new ToolRoundMessage.ToolCallItem("c1", "readFile", "{}"),
                new ToolRoundMessage.ToolCallItem("c2", "listFiles", "{}")));
        when(eventService.listForReplayDesc(eq(10L), isNull(), isNull(), anyInt()))
                .thenReturn(List.of(
                        finalEvent(4, "done"),
                        toolResult(3, "c1", "readFile", "r1"),
                        toolRound(2, "轮文本", calls),
                        user(1, "u1")));

        int count = service.rebuild(10, chatMemory, 100);

        assertThat(count).isEqualTo(2);
        List<ChatMessage> messages = captureMessages();
        assertThat(((UserMessage) messages.get(0)).singleText()).isEqualTo("u1");
        assertThat(((AiMessage) messages.get(1)).text()).isEqualTo("done");
        assertThat(((AiMessage) messages.get(1)).hasToolExecutionRequests()).isFalse();
    }

    @Test
    void rebuild_工具轮调用列表为空_跳过该轮但保留后续() {
        when(eventService.getLatestSummary(10L)).thenReturn(null);
        when(eventService.listForReplayDesc(eq(10L), isNull(), isNull(), anyInt()))
                .thenReturn(List.of(
                        finalEvent(3, "done"),
                        toolRound(2, "轮文本", ""),
                        user(1, "u1")));

        int count = service.rebuild(10, chatMemory, 100);

        assertThat(count).isEqualTo(2);
        List<ChatMessage> messages = captureMessages();
        assertThat(((UserMessage) messages.get(0)).singleText()).isEqualTo("u1");
        assertThat(((AiMessage) messages.get(1)).text()).isEqualTo("done");
    }

    @Test
    void rebuild_工具调用参数与结果为空_补空字符串() {
        when(eventService.getLatestSummary(10L)).thenReturn(null);
        String calls = JSONUtil.toJsonStr(List.of(new ToolRoundMessage.ToolCallItem("c1", "readFile", null)));
        when(eventService.listForReplayDesc(eq(10L), isNull(), isNull(), anyInt()))
                .thenReturn(List.of(
                        toolResult(3, "c1", "readFile", null),
                        toolRound(2, null, calls),
                        user(1, "u1")));

        int count = service.rebuild(10, chatMemory, 100);

        assertThat(count).isEqualTo(3);
        List<ChatMessage> messages = captureMessages();
        AiMessage toolAi = (AiMessage) messages.get(1);
        assertThat(toolAi.toolExecutionRequests().get(0).arguments()).isEmpty();
        ToolExecutionResultMessage result = (ToolExecutionResultMessage) messages.get(2);
        assertThat(result.text()).isEmpty();
    }

    @Test
    void rebuild_孤立工具结果_被跳过() {
        when(eventService.getLatestSummary(10L)).thenReturn(null);
        when(eventService.listForReplayDesc(eq(10L), isNull(), isNull(), anyInt()))
                .thenReturn(List.of(
                        finalEvent(3, "done"),
                        toolResult(2, "orphan", "readFile", "x"),
                        user(1, "u1")));

        int count = service.rebuild(10, chatMemory, 100);

        assertThat(count).isEqualTo(2);
        List<ChatMessage> messages = captureMessages();
        assertThat(messages).hasSize(2);
        assertThat(messages.get(1)).isInstanceOf(AiMessage.class);
    }

    @Test
    void rebuild_有摘要_摘要作为首条消息并从summaryUpToId后回放() {
        ChatEventLog summary = ChatEventLog.builder()
                .id(50L).appId(10L).eventType(ChatEventTypeEnum.CONTEXT_SUMMARY.getValue())
                .content("old summary").summaryUpToId(30L).build();
        when(eventService.getLatestSummary(10L)).thenReturn(summary);
        when(eventService.listForReplayDesc(eq(10L), eq(30L), isNull(), anyInt()))
                .thenReturn(List.of(finalEvent(32, "a1"), user(31, "u1")));

        int count = service.rebuild(10, chatMemory, 100);

        assertThat(count).isEqualTo(3);
        verify(eventService).listForReplayDesc(10L, 30L, null, 100);
        List<ChatMessage> messages = captureMessages();
        assertThat(messages.get(0)).isInstanceOf(UserMessage.class);
        assertThat(((UserMessage) messages.get(0)).singleText())
                .isEqualTo(ContextCompactionService.SUMMARY_MARKER + "\n\nold summary");
        assertThat(((UserMessage) messages.get(1)).singleText()).isEqualTo("u1");
    }

    @Test
    void rebuild_摘要无summaryUpToId_使用摘要自身id作为边界() {
        ChatEventLog summary = ChatEventLog.builder()
                .id(50L).appId(10L).eventType(ChatEventTypeEnum.CONTEXT_SUMMARY.getValue())
                .content("old summary").build();
        when(eventService.getLatestSummary(10L)).thenReturn(summary);
        when(eventService.listForReplayDesc(eq(10L), eq(50L), isNull(), anyInt())).thenReturn(List.of());

        int count = service.rebuild(10, chatMemory, 100);

        assertThat(count).isEqualTo(1);
        verify(eventService).listForReplayDesc(10L, 50L, null, 100);
        List<ChatMessage> messages = captureMessages();
        assertThat(messages).hasSize(1);
        assertThat(((UserMessage) messages.get(0)).singleText()).contains("old summary");
    }

    @Test
    void rebuild_摘要内容为空白_忽略摘要() {
        ChatEventLog summary = ChatEventLog.builder()
                .id(50L).appId(10L).eventType(ChatEventTypeEnum.CONTEXT_SUMMARY.getValue())
                .content("   ").summaryUpToId(30L).build();
        when(eventService.getLatestSummary(10L)).thenReturn(summary);
        when(eventService.listForReplayDesc(eq(10L), isNull(), isNull(), anyInt()))
                .thenReturn(List.of(finalEvent(2, "a1"), user(1, "u1")));

        int count = service.rebuild(10, chatMemory, 100);

        assertThat(count).isEqualTo(2);
        verify(eventService).listForReplayDesc(10L, null, null, 100);
    }

    @Test
    void rebuild_摘要占用预算_预算耗尽时只回放最新事件() {
        properties.setMaxTokens(3);
        ChatEventLog summary = ChatEventLog.builder()
                .id(50L).appId(10L).eventType(ChatEventTypeEnum.CONTEXT_SUMMARY.getValue())
                .content("old summary").summaryUpToId(0L).build();
        when(eventService.getLatestSummary(10L)).thenReturn(summary);
        when(estimator.estimateTokenCountInText(org.mockito.ArgumentMatchers.contains("old summary"))).thenReturn(0);
        when(eventService.listForReplayDesc(eq(10L), eq(0L), isNull(), anyInt()))
                .thenReturn(List.of(finalEvent(3, "a2"), user(2, "u2"), finalEvent(1, "a1")));

        int count = service.rebuild(10, chatMemory, 100);

        assertThat(count).isEqualTo(3);
        List<ChatMessage> messages = captureMessages();
        assertThat(((UserMessage) messages.get(0)).singleText()).contains("old summary");
        assertThat(((UserMessage) messages.get(1)).singleText()).isEqualTo("u2");
        assertThat(((AiMessage) messages.get(2)).text()).isEqualTo("a2");
    }

    @Test
    void rebuild_超过单页大小_按beforeId继续分页() {
        properties.setMaxTokens(100000);
        List<ChatEventLog> page1 = new ArrayList<>();
        for (long id = 200; id >= 101; id--) {
            page1.add(user(id, "u" + id));
        }
        List<ChatEventLog> page2 = new ArrayList<>();
        for (long id = 100; id >= 51; id--) {
            page2.add(user(id, "u" + id));
        }
        when(eventService.getLatestSummary(10L)).thenReturn(null);
        when(eventService.listForReplayDesc(10L, null, null, 100)).thenReturn(page1);
        when(eventService.listForReplayDesc(10L, null, 101L, 50)).thenReturn(page2);

        int count = service.rebuild(10, chatMemory, 150);

        assertThat(count).isEqualTo(150);
        verify(eventService).listForReplayDesc(10L, null, null, 100);
        verify(eventService).listForReplayDesc(10L, null, 101L, 50);
        verify(eventService, times(2)).listForReplayDesc(anyLong(), any(), any(), anyInt());
    }

    @Test
    void rebuild_达到maxEvents上限_停止分页() {
        List<ChatEventLog> page = new ArrayList<>();
        for (long id = 5; id >= 1; id--) {
            page.add(user(id, "u" + id));
        }
        when(eventService.getLatestSummary(10L)).thenReturn(null);
        when(eventService.listForReplayDesc(10L, null, null, 5)).thenReturn(page);

        int count = service.rebuild(10, chatMemory, 5);

        assertThat(count).isEqualTo(5);
        verify(eventService, times(1)).listForReplayDesc(anyLong(), any(), any(), anyInt());
    }

    @Test
    void rebuild_超出预算时先微压缩并继续回放更早完整轮次() {
        properties.setMaxTokens(80);
        properties.setCompactTriggerRatio(0.5);
        properties.setKeepRecentTurns(1);
        properties.setMicroCompactMinChars(10);
        ToolResultMicroCompactor realCompactor = new ToolResultMicroCompactor();
        ReflectionTestUtils.setField(realCompactor, "memoryProperties", properties);
        ReflectionTestUtils.setField(realCompactor, "tokenCountEstimator", estimator);
        ReflectionTestUtils.setField(service, "toolResultMicroCompactor", realCompactor);
        doAnswer(invocation -> {
            int tokens = 0;
            Iterable<ChatMessage> messages = invocation.getArgument(0);
            for (ChatMessage message : messages) {
                if (message instanceof ToolExecutionResultMessage result
                        && "readFile".equals(result.toolName())) {
                    tokens += result.text().length() / 10;
                } else {
                    tokens++;
                }
            }
            return tokens;
        }).when(estimator).estimateTokenCountInMessages(any());
        String toolCalls = "[{\"id\":\"c1\",\"name\":\"readFile\","
                + "\"arguments\":\"{\\\"relativeFilePath\\\":\\\"src/App.vue\\\"}\"}]";
        String largeResult = "[文件 src/App.vue，共 400 行，本次 1-200 行]\n" + "代码\n".repeat(1000);
        when(eventService.getLatestSummary(10L)).thenReturn(null);
        when(eventService.listForReplayDesc(eq(10L), isNull(), isNull(), anyInt()))
                .thenReturn(List.of(
                        finalEvent(8, "最新完成"),
                        user(7, "最新需求"),
                        finalEvent(6, "工具轮完成"),
                        toolResult(5, "c1", "readFile", largeResult),
                        toolRound(4, "", toolCalls),
                        user(3, "较早工具需求"),
                        finalEvent(2, "早期完成"),
                        user(1, "早期需求")));

        int count = service.rebuild(10, chatMemory, 100);

        assertThat(count).isEqualTo(8);
        List<ChatMessage> messages = captureMessages();
        assertThat(((UserMessage) messages.get(0)).singleText()).isEqualTo("早期需求");
        ToolExecutionResultMessage compactedResult = messages.stream()
                .filter(ToolExecutionResultMessage.class::isInstance)
                .map(ToolExecutionResultMessage.class::cast)
                .findFirst()
                .orElseThrow();
        assertThat(compactedResult.text())
                .contains("src/App.vue")
                .contains("正文已省略");
    }

    @Test
    void rebuild_查询异常_返回0且不抛出() {
        when(eventService.getLatestSummary(10L)).thenThrow(new RuntimeException("db down"));

        assertThat(service.rebuild(10, chatMemory, 100)).isZero();
        verify(chatMemory, never()).set(any(Iterable.class));
    }

    @Test
    void rebuild_空白用户消息被跳过() {
        when(eventService.getLatestSummary(10L)).thenReturn(null);
        when(eventService.listForReplayDesc(eq(10L), isNull(), isNull(), anyInt()))
                .thenReturn(List.of(finalEvent(2, "a1"), user(1, "   ")));

        int count = service.rebuild(10, chatMemory, 100);

        assertThat(count).isEqualTo(1);
        List<ChatMessage> messages = captureMessages();
        assertThat(messages).hasSize(1);
        assertThat(messages.get(0)).isInstanceOf(AiMessage.class);
    }

    @Test
    void rebuild_最终回复内容为null_被跳过() {
        when(eventService.getLatestSummary(10L)).thenReturn(null);
        when(eventService.listForReplayDesc(eq(10L), isNull(), isNull(), anyInt()))
                .thenReturn(List.of(finalEvent(2, null), user(1, "u1")));

        int count = service.rebuild(10, chatMemory, 100);

        assertThat(count).isEqualTo(1);
        List<ChatMessage> messages = captureMessages();
        assertThat(((UserMessage) messages.get(0)).singleText()).isEqualTo("u1");
    }
}
