package com.yeyuchunlan.codeloombackend.generation.memory;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MemoryPairingRepairTest {

    private MemoryPairingRepair repair;

    @BeforeEach
    void setUp() {
        repair = new MemoryPairingRepair();
    }

    private static ToolExecutionRequest request(String id, String name) {
        return ToolExecutionRequest.builder().id(id).name(name).arguments("{}").build();
    }

    private static ToolExecutionResultMessage result(String id, String name, String text) {
        return ToolExecutionResultMessage.from(id, name, text);
    }

    private static AiMessage aiToolCall(ToolExecutionRequest... requests) {
        return AiMessage.from(List.of(requests));
    }

    @Test
    void repair_空列表_返回空列表() {
        assertThat(repair.repair(List.of())).isEmpty();
    }

    @Test
    void repair_正常对话_原样保留() {
        List<ChatMessage> messages = List.of(UserMessage.from("你好"), AiMessage.from("你好，有什么可以帮你"));

        List<ChatMessage> repaired = repair.repair(messages);

        assertThat(repaired).containsExactlyElementsOf(messages);
    }

    @Test
    void repair_尾部没有应答的用户消息_被丢弃() {
        ChatMessage user1 = UserMessage.from("u1");
        ChatMessage ai1 = AiMessage.from("a1");
        ChatMessage user2 = UserMessage.from("u2");

        List<ChatMessage> repaired = repair.repair(List.of(user1, ai1, user2));

        assertThat(repaired).containsExactly(user1, ai1);
    }

    @Test
    void repair_仅有孤立用户消息_返回空列表() {
        assertThat(repair.repair(List.of(UserMessage.from("u")))).isEmpty();
    }

    @Test
    void repair_孤立工具结果_被丢弃() {
        ChatMessage orphan = result("orphan", "readFile", "content");
        ChatMessage user = UserMessage.from("u");
        ChatMessage ai = AiMessage.from("a");

        List<ChatMessage> repaired = repair.repair(List.of(orphan, user, ai));

        assertThat(repaired).containsExactly(user, ai);
    }

    @Test
    void repair_工具轮完整_保留AI消息与全部结果() {
        ChatMessage user = UserMessage.from("u");
        ChatMessage ai = aiToolCall(request("r1", "readFile"), request("r2", "listFiles"));
        ChatMessage res1 = result("r1", "readFile", "a");
        ChatMessage res2 = result("r2", "listFiles", "b");
        ChatMessage aiFinal = AiMessage.from("done");

        List<ChatMessage> repaired = repair.repair(List.of(user, ai, res1, res2, aiFinal));

        assertThat(repaired).containsExactly(user, ai, res1, res2, aiFinal);
    }

    @Test
    void repair_工具轮缺少任一结果_整轮丢弃() {
        ChatMessage user = UserMessage.from("u");
        ChatMessage ai = aiToolCall(request("r1", "readFile"), request("r2", "listFiles"));
        ChatMessage res1 = result("r1", "readFile", "a");
        ChatMessage aiFinal = AiMessage.from("done");

        List<ChatMessage> repaired = repair.repair(List.of(user, ai, res1, aiFinal));

        assertThat(repaired).containsExactly(user, aiFinal);
    }

    @Test
    void repair_工具轮完全没有结果_整轮丢弃() {
        ChatMessage user = UserMessage.from("u");
        ChatMessage ai = aiToolCall(request("r1", "readFile"));
        ChatMessage user2 = UserMessage.from("u2");
        ChatMessage ai2 = AiMessage.from("a2");

        List<ChatMessage> repaired = repair.repair(List.of(user, ai, user2, ai2));

        assertThat(repaired).containsExactly(user, user2, ai2);
    }

    @Test
    void repair_未请求的额外工具结果_被忽略() {
        ChatMessage ai = aiToolCall(request("r1", "readFile"));
        ChatMessage other = result("other", "readFile", "x");
        ChatMessage res1 = result("r1", "readFile", "a");

        List<ChatMessage> repaired = repair.repair(List.of(ai, other, res1));

        assertThat(repaired).containsExactly(ai, res1);
    }

    @Test
    void repairAndPersist_无消息_不访问存储() {
        ChatMemoryStore store = mock(ChatMemoryStore.class);
        when(store.getMessages(1L)).thenReturn(null);

        boolean changed = repair.repairAndPersist(1L, store);

        assertThat(changed).isFalse();
        verify(store, never()).updateMessages(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(store, never()).deleteMessages(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void repairAndPersist_无需修复_不写回存储() {
        ChatMemoryStore store = mock(ChatMemoryStore.class);
        when(store.getMessages(1L)).thenReturn(List.of(UserMessage.from("u"), AiMessage.from("a")));

        boolean changed = repair.repairAndPersist(1L, store);

        assertThat(changed).isFalse();
        verify(store, never()).updateMessages(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(store, never()).deleteMessages(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void repairAndPersist_有修复_写回并返回true() {
        ChatMemoryStore store = mock(ChatMemoryStore.class);
        List<ChatMessage> original = List.of(UserMessage.from("u"), AiMessage.from("a"), UserMessage.from("tail"));
        when(store.getMessages(1L)).thenReturn(original);

        boolean changed = repair.repairAndPersist(1L, store);

        assertThat(changed).isTrue();
        verify(store).updateMessages(1L, List.of(original.get(0), original.get(1)));
        verify(store, never()).deleteMessages(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void repairAndPersist_全部是孤立消息_删除存储键并返回true() {
        ChatMemoryStore store = mock(ChatMemoryStore.class);
        when(store.getMessages("html:1")).thenReturn(List.of(result("orphan", "readFile", "x")));

        boolean changed = repair.repairAndPersist("html:1", store);

        assertThat(changed).isTrue();
        verify(store).deleteMessages("html:1");
        verify(store, never()).updateMessages(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void repairAndPersist_空列表_返回false() {
        ChatMemoryStore store = mock(ChatMemoryStore.class);
        when(store.getMessages(1L)).thenReturn(List.of());

        assertThat(repair.repairAndPersist(1L, store)).isFalse();
        verify(store).getMessages(1L);
        verify(store, never()).updateMessages(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(store, never()).deleteMessages(org.mockito.ArgumentMatchers.any());
    }
}
