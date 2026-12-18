package com.yeyuchunlan.codeloombackend.generation.memory;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 记忆配对修复：在 AiServices 构建前对 Redis 中的消息列表做一次性修复。
 * <p>
 * 注意：不得放进 {@link ChatMemoryStore} 装饰器。ChatMemory.add 每条消息都会 get+update，
 * store 层修剪会把"尚未产生结果的 AI(tool_calls)"当场删掉，反而制造 400。
 */
@Slf4j
@Component
public class MemoryPairingRepair {

    /**
     * 读 Redis → 修复 → 有变化才写回。
     *
     * @param memoryId 记忆 id（当前为 appId）
     * @param store    Redis 记忆存储
     * @return 是否发生修复
     */
    public boolean repairAndPersist(Object memoryId, ChatMemoryStore store) {
        List<ChatMessage> messages = store.getMessages(memoryId);
        if (messages == null || messages.isEmpty()) {
            return false;
        }
        List<ChatMessage> repaired = repair(messages);
        if (repaired.size() == messages.size()) {
            return false;
        }
        if (repaired.isEmpty()) {
            // 全部是孤立消息：直接删 key（RedisChatMemoryStore 不接受空列表写入）
            store.deleteMessages(memoryId);
        } else {
            store.updateMessages(memoryId, repaired);
        }
        log.warn("记忆配对修复：memoryId={}, 删除 {} 条消息", memoryId, messages.size() - repaired.size());
        return true;
    }

    /**
     * 修复规则：
     * 1. 丢弃没有前置 tool_calls 的孤立 TOOL_EXECUTION_RESULT；
     * 2. 对带 tool_calls 的 AiMessage，若任一 toolCallId 缺结果，删除该 AI 消息及其已出现的部分结果；
     * 3. 正常轮保持原样；
     * 4. 丢弃尾部没有 AI 应答的 UserMessage（停止/断连残留）。
     */
    public List<ChatMessage> repair(List<ChatMessage> messages) {
        List<ChatMessage> result = new ArrayList<>(messages.size());
        int index = 0;
        while (index < messages.size()) {
            ChatMessage message = messages.get(index);
            if (message instanceof ToolExecutionResultMessage) {
                index++;
                continue;
            }
            if (message instanceof AiMessage aiMessage && aiMessage.hasToolExecutionRequests()) {
                Set<String> requestedIds = new HashSet<>();
                for (ToolExecutionRequest request : aiMessage.toolExecutionRequests()) {
                    requestedIds.add(request.id());
                }
                int next = index + 1;
                List<ToolExecutionResultMessage> followingResults = new ArrayList<>();
                Set<String> answeredIds = new HashSet<>();
                while (next < messages.size() && messages.get(next) instanceof ToolExecutionResultMessage resultMessage) {
                    if (requestedIds.contains(resultMessage.id())) {
                        followingResults.add(resultMessage);
                        answeredIds.add(resultMessage.id());
                    }
                    next++;
                }
                if (requestedIds.stream().allMatch(answeredIds::contains)) {
                    result.add(aiMessage);
                    result.addAll(followingResults);
                } else {
                    log.debug("丢弃未应答完整的工具轮: requested={}, answered={}", requestedIds, answeredIds);
                }
                index = next;
                continue;
            }
            result.add(message);
            index++;
        }
        if (!result.isEmpty() && result.get(result.size() - 1) instanceof UserMessage) {
            result.remove(result.size() - 1);
        }
        return result;
    }
}
