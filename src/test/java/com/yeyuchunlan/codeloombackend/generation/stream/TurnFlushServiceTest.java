package com.yeyuchunlan.codeloombackend.generation.stream;

import com.yeyuchunlan.codeloombackend.generation.config.MemoryProperties;
import com.yeyuchunlan.codeloombackend.generation.message.ToolRoundMessage;
import com.yeyuchunlan.codeloombackend.mapper.AppMapper;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.enums.ChatEventTypeEnum;
import com.yeyuchunlan.codeloombackend.model.enums.ChatHistoryMessageTypeEnum;
import com.yeyuchunlan.codeloombackend.service.ChatEventLogService;
import com.yeyuchunlan.codeloombackend.service.ChatHistoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TurnFlushServiceTest {

    private TurnFlushService service;
    private ChatHistoryService chatHistoryService;
    private ChatEventLogService eventService;
    private AppMapper appMapper;
    private MemoryProperties properties;

    @BeforeEach
    void setUp() {
        service = new TurnFlushService();
        chatHistoryService = mock(ChatHistoryService.class);
        eventService = mock(ChatEventLogService.class);
        appMapper = mock(AppMapper.class);
        properties = new MemoryProperties();
        properties.setToolResultMaxChars(100);
        ReflectionTestUtils.setField(service, "chatHistoryService", chatHistoryService);
        ReflectionTestUtils.setField(service, "chatEventLogService", eventService);
        ReflectionTestUtils.setField(service, "appMapper", appMapper);
        ReflectionTestUtils.setField(service, "memoryProperties", properties);
        when(appMapper.selectCountByQuery(any())).thenReturn(1L);
        when(eventService.saveBatchEvents(anyList())).thenReturn(true);
    }

    private static TurnAccumulator accumulator() {
        return new TurnAccumulator(10L, 20L, "turn-1", "html", "用户需求");
    }

    @Test
    void stoppedText_空白只返回标记_非空追加标记() {
        assertThat(TurnFlushService.stoppedText(null)).isEqualTo(TurnFlushService.STOPPED_MARK);
        assertThat(TurnFlushService.stoppedText("   ")).isEqualTo(TurnFlushService.STOPPED_MARK);
        assertThat(TurnFlushService.stoppedText("内容"))
                .isEqualTo("内容\n\n" + TurnFlushService.STOPPED_MARK);
    }

    @Test
    void flushSuccess_正常轮_写AI历史与结构化事件() {
        TurnAccumulator acc = accumulator();
        acc.appendDisplay("展示文本");
        acc.appendModelText("模型文本");
        acc.appendThinking("思考");
        acc.setFinalText("最终");
        acc.setFinalThinking("最终思考");
        acc.addRound("轮文本", List.of(new ToolRoundMessage.ToolCallItem("c1", "readFile", "{}")), "轮思考");
        acc.addResult("c1", "readFile", "结果");

        service.flushSuccess(acc);

        verify(chatHistoryService).addChatMessage(10L, "展示文本",
                ChatHistoryMessageTypeEnum.AI.getValue(), 20L, "思考");
        List<ChatEventLog> events = captureEvents();
        assertThat(events).hasSize(4);
        ChatEventLog userEvent = events.get(0);
        assertThat(userEvent.getSeq()).isZero();
        assertThat(userEvent.getRound()).isZero();
        assertThat(userEvent.getRole()).isEqualTo("user");
        assertThat(userEvent.getEventType()).isEqualTo(ChatEventTypeEnum.USER_MESSAGE.getValue());
        assertThat(userEvent.getContent()).isEqualTo("用户需求");
        ChatEventLog roundEvent = events.get(1);
        assertThat(roundEvent.getSeq()).isEqualTo(1);
        assertThat(roundEvent.getRound()).isEqualTo(1);
        assertThat(roundEvent.getRole()).isEqualTo("assistant");
        assertThat(roundEvent.getEventType()).isEqualTo(ChatEventTypeEnum.ASSISTANT_TOOL_ROUND.getValue());
        assertThat(roundEvent.getContent()).isEqualTo("轮文本");
        assertThat(roundEvent.getReasoningContent()).isEqualTo("轮思考");
        assertThat(roundEvent.getToolCalls()).contains("\"id\":\"c1\"").contains("\"name\":\"readFile\"");
        ChatEventLog resultEvent = events.get(2);
        assertThat(resultEvent.getSeq()).isEqualTo(2);
        assertThat(resultEvent.getRound()).isEqualTo(1);
        assertThat(resultEvent.getRole()).isEqualTo("tool");
        assertThat(resultEvent.getEventType()).isEqualTo(ChatEventTypeEnum.TOOL_RESULT.getValue());
        assertThat(resultEvent.getToolCallId()).isEqualTo("c1");
        assertThat(resultEvent.getToolName()).isEqualTo("readFile");
        assertThat(resultEvent.getToolResult()).isEqualTo("结果");
        ChatEventLog finalEvent = events.get(3);
        assertThat(finalEvent.getSeq()).isEqualTo(3);
        assertThat(finalEvent.getRound()).isZero();
        assertThat(finalEvent.getRole()).isEqualTo("assistant");
        assertThat(finalEvent.getEventType()).isEqualTo(ChatEventTypeEnum.ASSISTANT_FINAL.getValue());
        assertThat(finalEvent.getContent()).isEqualTo("最终");
        assertThat(finalEvent.getReasoningContent()).isEqualTo("最终思考");
        assertThat(events).allSatisfy(event -> {
            assertThat(event.getAppId()).isEqualTo(10L);
            assertThat(event.getTurnId()).isEqualTo("turn-1");
            assertThat(event.getCodeGenType()).isEqualTo("html");
            assertThat(event.getUserId()).isEqualTo(20L);
        });
    }

    @Test
    void flushSuccess_应用已删除_跳过全部落库() {
        when(appMapper.selectCountByQuery(any())).thenReturn(0L);
        TurnAccumulator acc = accumulator();
        acc.appendDisplay("文本");

        service.flushSuccess(acc);

        verify(chatHistoryService, never()).addChatMessage(any(), any(), any(), any(), any());
        verify(eventService, never()).saveBatchEvents(anyList());
    }

    @Test
    void flushSuccess_展示文本为空_不写历史但事件仍落库() {
        TurnAccumulator acc = accumulator();
        acc.setFinalText("最终");

        service.flushSuccess(acc);

        verify(chatHistoryService, never()).addChatMessage(any(), any(), any(), any(), any());
        List<ChatEventLog> events = captureEvents();
        assertThat(events).hasSize(2);
        assertThat(events.get(1).getContent()).isEqualTo("最终");
    }

    @Test
    void flushSuccess_思考为空_历史与事件中的思考为null() {
        TurnAccumulator acc = accumulator();
        acc.appendDisplay("文本");
        acc.appendThinking("");
        acc.addRound("", List.of(), "");
        acc.setFinalText("最终");
        acc.setFinalThinking("");

        service.flushSuccess(acc);

        verify(chatHistoryService).addChatMessage(10L, "文本",
                ChatHistoryMessageTypeEnum.AI.getValue(), 20L, null);
        List<ChatEventLog> events = captureEvents();
        assertThat(events.get(1).getContent()).isNull();
        assertThat(events.get(1).getReasoningContent()).isNull();
        assertThat(events.get(2).getReasoningContent()).isNull();
    }

    @Test
    void flushError_写错误文案与ERROR事件() {
        TurnAccumulator acc = accumulator();
        acc.appendDisplay("部分输出");
        acc.appendThinking("思考");
        acc.setFinalText("final");

        service.flushError(acc, "boom");

        verify(chatHistoryService).addChatMessage(10L, "AI回复失败: boom",
                ChatHistoryMessageTypeEnum.AI.getValue(), 20L, "思考");
        List<ChatEventLog> events = captureEvents();
        ChatEventLog finalEvent = events.get(events.size() - 1);
        assertThat(finalEvent.getEventType()).isEqualTo(ChatEventTypeEnum.ERROR.getValue());
        assertThat(finalEvent.getContent()).isEqualTo("boom");
        assertThat(finalEvent.getReasoningContent()).isNull();
    }

    @Test
    void flushError_错误信息为空白_使用unknownError() {
        TurnAccumulator acc = accumulator();

        service.flushError(acc, "   ");

        verify(chatHistoryService).addChatMessage(10L, "AI回复失败: unknown error",
                ChatHistoryMessageTypeEnum.AI.getValue(), 20L, null);
        List<ChatEventLog> events = captureEvents();
        assertThat(events.get(events.size() - 1).getContent()).isEqualTo("unknown error");
    }

    @Test
    void flushCancelled_首次写停止文案_重复调用幂等() {
        TurnAccumulator acc = accumulator();
        acc.appendDisplay("展示");
        acc.appendModelText("模型");
        acc.appendThinking("思考");
        acc.setFinalThinking("最终思考");

        boolean first = service.flushCancelled(acc);
        boolean second = service.flushCancelled(acc);

        assertThat(first).isTrue();
        assertThat(second).isFalse();
        verify(chatHistoryService, times(1)).addChatMessage(10L,
                "展示\n\n" + TurnFlushService.STOPPED_MARK,
                ChatHistoryMessageTypeEnum.AI.getValue(), 20L, "思考");
        List<ChatEventLog> events = captureEvents();
        ChatEventLog finalEvent = events.get(events.size() - 1);
        assertThat(finalEvent.getEventType()).isEqualTo(ChatEventTypeEnum.ASSISTANT_FINAL.getValue());
        assertThat(finalEvent.getContent()).isEqualTo("模型\n\n" + TurnFlushService.STOPPED_MARK);
        assertThat(finalEvent.getReasoningContent()).isNull();
    }

    @Test
    void flushCancelled_文本为空_只写停止标记() {
        TurnAccumulator acc = accumulator();

        assertThat(service.flushCancelled(acc)).isTrue();

        verify(chatHistoryService).addChatMessage(10L, TurnFlushService.STOPPED_MARK,
                ChatHistoryMessageTypeEnum.AI.getValue(), 20L, null);
        List<ChatEventLog> events = captureEvents();
        assertThat(events.get(events.size() - 1).getContent()).isEqualTo(TurnFlushService.STOPPED_MARK);
    }

    @Test
    void flush_工具结果超长_按配置截断并提示() {
        properties.setToolResultMaxChars(10);
        TurnAccumulator acc = accumulator();
        acc.addRound("t", List.of(), null);
        acc.addResult("c1", "readFile", "1234567890ABC");
        acc.addResult("c2", "readFile", null);

        service.flushSuccess(acc);

        List<ChatEventLog> events = captureEvents();
        assertThat(events.get(2).getToolResult())
                .isEqualTo("1234567890\n...[内容过长已截断，如需完整内容请重新调用 readFile 读取该文件]");
        assertThat(events.get(3).getToolResult()).isNull();
    }

    @Test
    void flush_多轮工具结果_只关联对应轮次() {
        TurnAccumulator acc = accumulator();
        acc.addRound("t1", List.of(), null);
        acc.addResult("c1", "readFile", "r1");
        acc.addRound("t2", List.of(), null);
        acc.addResult("c2", "listFiles", "r2");

        service.flushSuccess(acc);

        List<ChatEventLog> events = captureEvents();
        assertThat(events).extracting(ChatEventLog::getEventType).containsExactly(
                ChatEventTypeEnum.USER_MESSAGE.getValue(),
                ChatEventTypeEnum.ASSISTANT_TOOL_ROUND.getValue(),
                ChatEventTypeEnum.TOOL_RESULT.getValue(),
                ChatEventTypeEnum.ASSISTANT_TOOL_ROUND.getValue(),
                ChatEventTypeEnum.TOOL_RESULT.getValue(),
                ChatEventTypeEnum.ASSISTANT_FINAL.getValue());
        assertThat(events.get(2).getToolCallId()).isEqualTo("c1");
        assertThat(events.get(2).getRound()).isEqualTo(1);
        assertThat(events.get(4).getToolCallId()).isEqualTo("c2");
        assertThat(events.get(4).getRound()).isEqualTo(2);
        assertThat(events).extracting(ChatEventLog::getSeq).containsExactly(0, 1, 2, 3, 4, 5);
    }

    @Test
    void flush_事件批量写入失败_抛出运行时异常() {
        when(eventService.saveBatchEvents(anyList())).thenReturn(false);
        TurnAccumulator acc = accumulator();

        assertThatThrownBy(() -> service.flushSuccess(acc))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("turn-1");
    }

    @Test
    void flush_用户消息为空_仍写入空内容事件() {
        TurnAccumulator acc = new TurnAccumulator(10L, 20L, "turn-2", "vue_project", null);

        service.flushSuccess(acc);

        List<ChatEventLog> events = captureEvents();
        assertThat(events.get(0).getContent()).isNull();
        assertThat(events.get(0).getEventType()).isEqualTo(ChatEventTypeEnum.USER_MESSAGE.getValue());
    }

    @SuppressWarnings("unchecked")
    private List<ChatEventLog> captureEvents() {
        ArgumentCaptor<List<ChatEventLog>> captor = ArgumentCaptor.forClass(List.class);
        verify(eventService).saveBatchEvents(captor.capture());
        return captor.getValue();
    }
}
