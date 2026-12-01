package com.yeyuchunlan.codeloombackend.core.memory;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MemoryPairingRepairTest {

    private final MemoryPairingRepair repair = new MemoryPairingRepair();

    @Test
    void dropsTrailingUserMessageWithoutReply() {
        List<ChatMessage> messages = List.of(
                UserMessage.from("第一轮"),
                AiMessage.from("第一轮回复"),
                UserMessage.from("第二轮（被停止）"));

        List<ChatMessage> result = repair.repair(messages);

        assertThat(result).hasSize(2);
        assertThat(result).noneMatch(message -> message instanceof UserMessage userMessage
                && "第二轮（被停止）".equals(userMessage.singleText()));
    }

    @Test
    void keepsNormalRoundIntact() {
        List<ChatMessage> messages = List.of(
                UserMessage.from("你好"),
                AiMessage.from("你好，有什么可以帮你？"));

        assertThat(repair.repair(messages)).isEqualTo(messages);
    }

    @Test
    void dropsOrphanToolResultAndIncompleteToolRound() {
        ToolExecutionRequest request = ToolExecutionRequest.builder()
                .id("call-1").name("readFile").arguments("{\"relativeFilePath\":\"a.txt\"}").build();
        List<ChatMessage> messages = List.of(
                UserMessage.from("读文件"),
                AiMessage.builder().toolExecutionRequests(List.of(request)).build(),
                ToolExecutionResultMessage.from("call-1", "readFile", "内容"),
                ToolExecutionResultMessage.from("call-orphan", "readFile", "孤立结果"));

        List<ChatMessage> result = repair.repair(messages);

        assertThat(result).hasSize(3);
        assertThat(result.get(1)).isInstanceOf(AiMessage.class);
        assertThat(result.get(2)).isInstanceOf(ToolExecutionResultMessage.class);
    }

    @Test
    void dropsToolRoundWhenResultMissing() {
        ToolExecutionRequest request = ToolExecutionRequest.builder()
                .id("call-1").name("writeFile").arguments("{}").build();
        List<ChatMessage> messages = List.of(
                UserMessage.from("写文件"),
                AiMessage.builder().toolExecutionRequests(List.of(request)).build());

        // 工具轮丢弃后只剩悬空 user，按规则 4 一并清空，避免下一轮带孤立 user
        assertThat(repair.repair(messages)).isEmpty();
    }
}
