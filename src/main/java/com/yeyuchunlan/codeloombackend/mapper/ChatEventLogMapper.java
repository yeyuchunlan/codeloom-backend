package com.yeyuchunlan.codeloombackend.mapper;

import com.mybatisflex.core.BaseMapper;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.vo.ChatEventSummaryVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 聊天事件日志 映射层。
 */
public interface ChatEventLogMapper extends BaseMapper<ChatEventLog> {

    /**
     * 管理端摘要分页：只取短列与内容长度，不拉 longtext。
     *
     * @param appId  应用 id
     * @param offset 偏移量
     * @param limit  条数
     * @return 事件摘要
     */
    @Select("SELECT id, turnId, seq, round, eventType, role, toolName, createTime, "
            + "CHAR_LENGTH(content) AS contentLength, CHAR_LENGTH(reasoningContent) AS reasoningLength "
            + "FROM chat_event_log WHERE appId = #{appId} ORDER BY id DESC LIMIT #{offset}, #{limit}")
    List<ChatEventSummaryVO> selectSummaryPage(@Param("appId") Long appId,
                                               @Param("offset") long offset,
                                               @Param("limit") long limit);
}
