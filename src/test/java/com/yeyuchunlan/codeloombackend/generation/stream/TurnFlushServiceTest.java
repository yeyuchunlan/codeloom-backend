package com.yeyuchunlan.codeloombackend.generation.stream;

import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.generation.message.ToolRoundMessage;
import com.yeyuchunlan.codeloombackend.mapper.AppMapper;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.entity.ChatTurnUsage;
import com.yeyuchunlan.codeloombackend.model.enums.ChatEventTypeEnum;
import com.yeyuchunlan.codeloombackend.model.enums.ChatTurnUsageStatusEnum;
import com.yeyuchunlan.codeloombackend.model.vo.ChatHistorySegmentVO;
import com.yeyuchunlan.codeloombackend.service.ChatEventLogService;
import com.yeyuchunlan.codeloombackend.service.ChatHistoryService;
import com.yeyuchunlan.codeloombackend.service.ChatTurnUsageService;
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
import static org.mockito.ArgumentMatchers.anyString;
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
    private ChatTurnUsageService usageService;
    private AppMapper appMapper;
    @BeforeEach
    void setUp() {
        service = new TurnFlushService();
        chatHistoryService = mock(ChatHistoryService.class);
        eventService = mock(ChatEventLogService.class);
        usageService = mock(ChatTurnUsageService.class);
        appMapper = mock(AppMapper.class);
        ReflectionTestUtils.setField(service, "chatHistoryService", chatHistoryService);
        ReflectionTestUtils.setField(service, "chatEventLogService", eventService);
        ReflectionTestUtils.setField(service, "chatTurnUsageService", usageService);
        ReflectionTestUtils.setField(service, "appMapper", appMapper);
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
        acc.appendSegmentText("展示文本");
        acc.appendModelText("模型文本");
        acc.appendSegmentThinking("思考");
        acc.setFinalText("最终");
        acc.setFinalThinking("最终思考");
        acc.addRound("轮文本", List.of(new ToolRoundMessage.ToolCallItem("c1", "readFile", "{}")), "轮思考");
        acc.addResult("c1", "readFile", "结果");

        service.flushSuccess(acc);

        ArgumentCaptor<String> segmentsCaptor = ArgumentCaptor.forClass(String.class);
        verify(chatHistoryService).addAiMessage(eq(10L), eq("展示文本"), eq(20L),
                eq("turn-1"), segmentsCaptor.capture());
        List<ChatHistorySegmentVO> segments = JSONUtil.toList(segmentsCaptor.getValue(), ChatHistorySegmentVO.class);
        assertThat(segments).hasSize(2);
        assertThat(segments.get(0).getKind()).isEqualTo("text");
        assertThat(segments.get(0).getText()).isEqualTo("展示文本");
        assertThat(segments.get(1).getKind()).isEqualTo("thinking");
        assertThat(segments.get(1).getText()).isEqualTo("思考");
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

        verify(chatHistoryService, never()).addAiMessage(any(), any(), any(), any(), any());
        verify(eventService, never()).saveBatchEvents(anyList());
    }

    @Test
    void flushSuccess_展示文本为空_不写历史但事件仍落库() {
        TurnAccumulator acc = accumulator();
        acc.setFinalText("最终");

        service.flushSuccess(acc);

        verify(chatHistoryService, never()).addAiMessage(any(), any(), any(), any(), any());
        List<ChatEventLog> events = captureEvents();
        assertThat(events).hasSize(2);
        assertThat(events.get(1).getContent()).isEqualTo("最终");
    }

    @Test
    void flushSuccess_思考为空_历史与事件中的思考为null() {
        TurnAccumulator acc = accumulator();
        acc.appendDisplay("文本");
        acc.appendSegmentText("文本");
        acc.appendSegmentThinking("");
        acc.addRound("", List.of(), "");
        acc.setFinalText("最终");
        acc.setFinalThinking("");

        service.flushSuccess(acc);

        verify(chatHistoryService).addAiMessage(eq(10L), eq("文本"), eq(20L),
                eq("turn-1"), anyString());
        List<ChatEventLog> events = captureEvents();
        assertThat(events.get(1).getContent()).isNull();
        assertThat(events.get(1).getReasoningContent()).isNull();
        assertThat(events.get(2).getReasoningContent()).isNull();
    }

    @Test
    void flushError_写错误文案与ERROR事件() {
        TurnAccumulator acc = accumulator();
        acc.appendDisplay("部分输出");
        acc.appendSegmentText("部分输出");
        acc.appendSegmentThinking("思考");
        acc.setFinalText("final");

        service.flushError(acc, "boom");

        ArgumentCaptor<String> segmentsCaptor = ArgumentCaptor.forClass(String.class);
        verify(chatHistoryService).addAiMessage(eq(10L), eq("AI回复失败: boom"), eq(20L),
                eq("turn-1"), segmentsCaptor.capture());
        List<ChatHistorySegmentVO> segments = JSONUtil.toList(segmentsCaptor.getValue(), ChatHistorySegmentVO.class);
        assertThat(segments).hasSize(3);
        assertThat(segments.get(0).getText()).isEqualTo("部分输出");
        assertThat(segments.get(1).getKind()).isEqualTo("thinking");
        assertThat(segments.get(1).getText()).isEqualTo("思考");
        assertThat(segments.get(2).getText()).isEqualTo("\n\nAI回复失败: boom");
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

        verify(chatHistoryService).addAiMessage(eq(10L), eq("AI回复失败: unknown error"), eq(20L),
                eq("turn-1"), anyString());
        List<ChatEventLog> events = captureEvents();
        assertThat(events.get(events.size() - 1).getContent()).isEqualTo("unknown error");
    }

    @Test
    void flushCancelled_首次写停止文案_重复调用幂等() {
        TurnAccumulator acc = accumulator();
        acc.appendDisplay("展示");
        acc.appendSegmentText("展示");
        acc.appendModelText("模型");
        acc.appendSegmentThinking("思考");
        acc.setFinalThinking("最终思考");

        boolean first = service.flushCancelled(acc);
        boolean second = service.flushCancelled(acc);

        assertThat(first).isTrue();
        assertThat(second).isFalse();
        ArgumentCaptor<String> segmentsCaptor = ArgumentCaptor.forClass(String.class);
        verify(chatHistoryService, times(1)).addAiMessage(eq(10L),
                eq("展示\n\n" + TurnFlushService.STOPPED_MARK), eq(20L), eq("turn-1"),
                segmentsCaptor.capture());
        List<ChatHistorySegmentVO> segments = JSONUtil.toList(segmentsCaptor.getValue(), ChatHistorySegmentVO.class);
        assertThat(segments).hasSize(3);
        assertThat(segments.get(0).getText()).isEqualTo("展示");
        assertThat(segments.get(1).getKind()).isEqualTo("thinking");
        assertThat(segments.get(1).getText()).isEqualTo("思考");
        assertThat(segments.get(2).getText()).isEqualTo("\n\n" + TurnFlushService.STOPPED_MARK);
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

        verify(chatHistoryService).addAiMessage(eq(10L), eq(TurnFlushService.STOPPED_MARK), eq(20L),
                eq("turn-1"), anyString());
        List<ChatEventLog> events = captureEvents();
        assertThat(events.get(events.size() - 1).getContent()).isEqualTo(TurnFlushService.STOPPED_MARK);
    }

    @Test
    void flush_工具结果超长_完整写入事件() {
        TurnAccumulator acc = accumulator();
        acc.addRound("t", List.of(), null);
        String result = "1234567890".repeat(1000);
        acc.addResult("c1", "readFile", result);
        acc.addResult("c2", "readFile", null);

        service.flushSuccess(acc);

        List<ChatEventLog> events = captureEvents();
        assertThat(events.get(2).getToolResult()).isEqualTo(result);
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
    void flushSuccess_保存提供商累计用量和真实调用次数() {
        TurnAccumulator acc = accumulator();
        acc.appendDisplay("文本");
        acc.addRound("工具轮", List.of(), null);
        acc.addResult("c1", "readFile", "结果");
        acc.recordTerminalUsage(120L, 30L, 150L, 2, "deepseek-chat");

        service.flushSuccess(acc);

        ArgumentCaptor<ChatTurnUsage> captor = ArgumentCaptor.forClass(ChatTurnUsage.class);
        verify(usageService).saveIfAbsent(captor.capture());
        ChatTurnUsage usage = captor.getValue();
        assertThat(usage.getTurnId()).isEqualTo("turn-1");
        assertThat(usage.getAppId()).isEqualTo(10L);
        assertThat(usage.getUserId()).isEqualTo(20L);
        assertThat(usage.getInputTokens()).isEqualTo(120L);
        assertThat(usage.getOutputTokens()).isEqualTo(30L);
        assertThat(usage.getTotalTokens()).isEqualTo(150L);
        assertThat(usage.getModelCallCount()).isEqualTo(2);
        assertThat(usage.getToolCallCount()).isEqualTo(1);
        assertThat(usage.getModelName()).isEqualTo("deepseek-chat");
        assertThat(usage.getDurationMs()).isNotNegative();
        assertThat(usage.getStatus()).isEqualTo(ChatTurnUsageStatusEnum.SUCCESS.getValue());
    }

    @Test
    void flush_停止与失败_用量状态不冒充成功且缺失Token保持空() {
        TurnAccumulator cancelled = accumulator();
        service.flushCancelled(cancelled);
        TurnAccumulator failed = new TurnAccumulator(10L, 20L, "turn-2", "html", "用户需求");
        service.flushError(failed, "boom");

        ArgumentCaptor<ChatTurnUsage> captor = ArgumentCaptor.forClass(ChatTurnUsage.class);
        verify(usageService, times(2)).saveIfAbsent(captor.capture());
        assertThat(captor.getAllValues())
                .extracting(ChatTurnUsage::getStatus)
                .containsExactly(ChatTurnUsageStatusEnum.CANCELLED.getValue(),
                        ChatTurnUsageStatusEnum.FAILED.getValue());
        assertThat(captor.getAllValues()).allSatisfy(usage -> {
            assertThat(usage.getInputTokens()).isNull();
            assertThat(usage.getOutputTokens()).isNull();
            assertThat(usage.getTotalTokens()).isNull();
        });
    }

    @Test
    void flushSuccess_没有终态响应_标记记录不完整() {
        TurnAccumulator acc = accumulator();

        service.flushSuccess(acc);

        ArgumentCaptor<ChatTurnUsage> captor = ArgumentCaptor.forClass(ChatTurnUsage.class);
        verify(usageService).saveIfAbsent(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(ChatTurnUsageStatusEnum.INCOMPLETE.getValue());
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
