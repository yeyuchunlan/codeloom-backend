package com.yeyuchunlan.codeloombackend.mapper;

import com.mybatisflex.core.BaseMapper;
import com.yeyuchunlan.codeloombackend.model.entity.ChatHistory;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;

/**
 * 对话历史 映射层。
 *
 * @author yeyuchunlan
 */
public interface ChatHistoryMapper extends BaseMapper<ChatHistory> {

    @Delete("DELETE FROM chat_history WHERE appId = #{appId}")
    int deleteByAppIdPhysical(@Param("appId") Long appId);
}
