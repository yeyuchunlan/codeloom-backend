package com.yeyuchunlan.codeloombackend.generation.memory;

import dev.langchain4j.memory.ChatMemory;

/**
 * 基于 chat_event_log 的记忆回放服务。
 */
public interface ChatMemoryReplayService {

    /**
     * 从事件表回放最近事件，重建结构化的记忆窗口。
     *
     * @param appId     应用 id
     * @param chatMemory 待填充的记忆
     * @param maxEvents 事件条数上限
     * @return 重建的消息条数
     */
    int rebuild(long appId, ChatMemory chatMemory, int maxEvents);
}
