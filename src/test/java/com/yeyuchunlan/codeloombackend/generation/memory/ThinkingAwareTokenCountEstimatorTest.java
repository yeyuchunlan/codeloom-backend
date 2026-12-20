package com.yeyuchunlan.codeloombackend.generation.memory;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.TokenCountEstimator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ThinkingAwareTokenCountEstimatorTest {

    private TokenCountEstimator delegate;
    private ThinkingAwareTokenCountEstimator estimator;

    @BeforeEach
    void setUp() {
        delegate = mock(TokenCountEstimator.class);
        estimator = new ThinkingAwareTokenCountEstimator(delegate);
    }

    @Test
    void estimateTokenCountInText_直接委托() {
        when(delegate.estimateTokenCountInText("hello")).thenReturn(3);

        assertThat(estimator.estimateTokenCountInText("hello")).isEqualTo(3);
    }

    @Test
    void estimateTokenCountInMessage_非AI消息_仅使用委托值() {
        UserMessage message = UserMessage.from("hi");
        when(delegate.estimateTokenCountInMessage(message)).thenReturn(5);

        assertThat(estimator.estimateTokenCountInMessage(message)).isEqualTo(5);
        verify(delegate, never()).estimateTokenCountInText(anyString());
    }

    @Test
    void estimateTokenCountInMessage_AI带思考_额外计入思考token() {
        AiMessage message = AiMessage.builder().text("answer").thinking("deep thinking").build();
        when(delegate.estimateTokenCountInMessage(message)).thenReturn(10);
        when(delegate.estimateTokenCountInText("deep thinking")).thenReturn(4);

        assertThat(estimator.estimateTokenCountInMessage(message)).isEqualTo(14);
    }

    @Test
    void estimateTokenCountInMessage_AI无思考或思考为空白_不额外计数() {
        AiMessage noThinking = AiMessage.from("answer");
        AiMessage blankThinking = AiMessage.builder().text("answer").thinking("   ").build();
        when(delegate.estimateTokenCountInMessage(noThinking)).thenReturn(6);
        when(delegate.estimateTokenCountInMessage(blankThinking)).thenReturn(7);

        assertThat(estimator.estimateTokenCountInMessage(noThinking)).isEqualTo(6);
        assertThat(estimator.estimateTokenCountInMessage(blankThinking)).isEqualTo(7);
        verify(delegate, never()).estimateTokenCountInText(anyString());
    }

    @Test
    void estimateTokenCountInMessages_累加所有AI消息的思考token() {
        ChatMessage user = UserMessage.from("u");
        ChatMessage ai1 = AiMessage.builder().text("a1").thinking("t1").build();
        ChatMessage ai2 = AiMessage.from("a2");
        ChatMessage ai3 = AiMessage.builder().text("a3").thinking("t3").build();
        List<ChatMessage> messages = List.of(user, ai1, ai2, ai3);
        when(delegate.estimateTokenCountInMessages(messages)).thenReturn(20);
        when(delegate.estimateTokenCountInText("t1")).thenReturn(3);
        when(delegate.estimateTokenCountInText("t3")).thenReturn(5);

        assertThat(estimator.estimateTokenCountInMessages(messages)).isEqualTo(28);
        verify(delegate).estimateTokenCountInText("t1");
        verify(delegate).estimateTokenCountInText("t3");
    }

    @Test
    void estimateTokenCountInMessages_空列表_返回委托值() {
        List<ChatMessage> empty = List.of();
        when(delegate.estimateTokenCountInMessages(empty)).thenReturn(0);

        assertThat(estimator.estimateTokenCountInMessages(empty)).isZero();
        verify(delegate, never()).estimateTokenCountInMessage(any());
    }
}
