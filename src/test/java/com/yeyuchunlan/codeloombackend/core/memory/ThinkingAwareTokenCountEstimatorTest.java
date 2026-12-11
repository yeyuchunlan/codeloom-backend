package com.yeyuchunlan.codeloombackend.core.memory;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.TokenCountEstimator;
import dev.langchain4j.model.openai.OpenAiTokenCountEstimator;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThinkingAwareTokenCountEstimatorTest {

    private static final String THINKING = "分析需求并决定实现方式。".repeat(60);

    private final TokenCountEstimator base = new OpenAiTokenCountEstimator("gpt-4o");
    private final ThinkingAwareTokenCountEstimator estimator = new ThinkingAwareTokenCountEstimator(base);

    @Test
    void addsThinkingTokensToAiMessage() {
        AiMessage message = AiMessage.builder().text("短回复").thinking(THINKING).build();

        int expected = base.estimateTokenCountInMessage(message) + base.estimateTokenCountInText(THINKING);
        assertEquals(expected, estimator.estimateTokenCountInMessage(message));
        assertTrue(estimator.estimateTokenCountInMessage(message) > base.estimateTokenCountInMessage(message));
    }

    @Test
    void ignoresNullAndBlankThinking() {
        AiMessage withoutThinking = AiMessage.from("短回复");
        AiMessage blankThinking = AiMessage.builder().text("短回复").thinking("   ").build();

        assertEquals(base.estimateTokenCountInMessage(withoutThinking),
                estimator.estimateTokenCountInMessage(withoutThinking));
        assertEquals(base.estimateTokenCountInMessage(blankThinking),
                estimator.estimateTokenCountInMessage(blankThinking));
    }

    @Test
    void leavesNonAiMessagesUnchanged() {
        UserMessage user = UserMessage.from("用户消息");
        SystemMessage system = SystemMessage.from("系统提示");
        ToolExecutionResultMessage tool = ToolExecutionResultMessage.from("id", "readFile", "文件内容");

        assertEquals(base.estimateTokenCountInMessage(user), estimator.estimateTokenCountInMessage(user));
        assertEquals(base.estimateTokenCountInMessage(system), estimator.estimateTokenCountInMessage(system));
        assertEquals(base.estimateTokenCountInMessage(tool), estimator.estimateTokenCountInMessage(tool));
    }

    @Test
    void aggregateAddsThinkingOnce() {
        List<ChatMessage> messages = List.of(
                SystemMessage.from("系统提示"),
                UserMessage.from("用户消息"),
                AiMessage.builder().text("短回复").thinking(THINKING).build());

        int expected = base.estimateTokenCountInMessages(messages) + base.estimateTokenCountInText(THINKING);
        assertEquals(expected, estimator.estimateTokenCountInMessages(messages));
    }

    @Test
    void delegatesPlainTextCounting() {
        assertEquals(base.estimateTokenCountInText(THINKING), estimator.estimateTokenCountInText(THINKING));
    }
}
