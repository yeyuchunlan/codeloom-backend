package com.yeyuchunlan.codeloombackend.mapper;

import com.mybatisflex.core.BaseMapper;
import com.yeyuchunlan.codeloombackend.model.entity.ChatTurnUsage;
import org.apache.ibatis.annotations.Insert;

/**
 * 对话轮次用量 Mapper。
 */
public interface ChatTurnUsageMapper extends BaseMapper<ChatTurnUsage> {

    /**
     * 按唯一 turnId 幂等写入；重复收尾时保留首次记录，不覆盖已落入账事实。
     */
    @Insert("""
            INSERT INTO chat_turn_usage (
                turnId, appId, userId, inputTokens, outputTokens, totalTokens, cachedInputTokens,
                modelCallCount, toolCallCount, modelName, durationMs, status
            ) VALUES (
                #{turnId}, #{appId}, #{userId}, #{inputTokens}, #{outputTokens}, #{totalTokens},
                #{cachedInputTokens}, #{modelCallCount}, #{toolCallCount}, #{modelName}, #{durationMs}, #{status}
            )
            ON DUPLICATE KEY UPDATE turnId = chat_turn_usage.turnId
            """)
    int insertIfAbsent(ChatTurnUsage usage);
}
