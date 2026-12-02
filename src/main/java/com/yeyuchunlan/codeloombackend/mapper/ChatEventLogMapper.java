package com.yeyuchunlan.codeloombackend.mapper;

import com.mybatisflex.core.BaseMapper;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.vo.ChatEventAppSummaryVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatEventSummaryVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatTurnSummaryVO;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 聊天事件日志 映射层。
 */
public interface ChatEventLogMapper extends BaseMapper<ChatEventLog> {

    /**
     * 按应用聚合的事件摘要分页（只取有事件的应用）。
     */
    @Select("<script>"
            + "SELECT e.appId AS appId, COUNT(DISTINCT e.turnId) AS turnCount, COUNT(*) AS eventCount, "
            + "COUNT(CASE WHEN e.eventType = 'ERROR' THEN 1 END) AS errorCount, "
            + "MAX(e.createTime) AS lastEventTime "
            + "FROM chat_event_log e JOIN app a ON a.id = e.appId AND a.isDelete = 0 "
            + "<where>"
            + "AND e.isDelete = 0 "
            + "<if test=\"keyword != null and keyword != ''\">"
            + "AND (a.appName LIKE CONCAT('%', #{keyword}, '%') "
            + "OR CAST(e.appId AS CHAR) LIKE CONCAT('%', #{keyword}, '%')) "
            + "</if>"
            + "</where>"
            + "GROUP BY e.appId ORDER BY MAX(e.id) DESC LIMIT #{offset}, #{limit}"
            + "</script>")
    List<ChatEventAppSummaryVO> selectAppSummaryPage(@Param("keyword") String keyword,
                                                     @Param("offset") long offset,
                                                     @Param("limit") long limit);

    /**
     * 统计有事件的应用数量（支持关键字）。
     */
    @Select("<script>"
            + "SELECT COUNT(DISTINCT e.appId) "
            + "FROM chat_event_log e JOIN app a ON a.id = e.appId AND a.isDelete = 0 "
            + "<where>"
            + "AND e.isDelete = 0 "
            + "<if test=\"keyword != null and keyword != ''\">"
            + "AND (a.appName LIKE CONCAT('%', #{keyword}, '%') "
            + "OR CAST(e.appId AS CHAR) LIKE CONCAT('%', #{keyword}, '%')) "
            + "</if>"
            + "</where>"
            + "</script>")
    long countAppSummary(@Param("keyword") String keyword);

    /**
     * 按 turnId 聚合的轮次摘要分页，状态由事件推导。
     */
    @Select("SELECT turnId, MIN(createTime) AS startTime, MAX(createTime) AS endTime, "
            + "MAX(round) AS toolRounds, COUNT(*) AS eventCount, "
            + "COUNT(CASE WHEN eventType = 'TOOL_RESULT' THEN 1 END) AS toolCount, "
            + "CASE "
            + "WHEN MAX(CASE WHEN eventType = 'ERROR' THEN 1 ELSE 0 END) = 1 THEN 'failed' "
            + "WHEN MAX(CASE WHEN eventType = 'ASSISTANT_FINAL' THEN 1 ELSE 0 END) = 0 THEN 'stopped' "
            + "WHEN MAX(CASE WHEN eventType = 'ASSISTANT_FINAL' "
            + "AND content LIKE '%（已停止生成）%' THEN 1 ELSE 0 END) = 1 THEN 'stopped' "
            + "ELSE 'completed' END AS status "
            + "FROM chat_event_log WHERE appId = #{appId} AND isDelete = 0 "
            + "GROUP BY turnId ORDER BY MAX(id) DESC LIMIT #{offset}, #{limit}")
    List<ChatTurnSummaryVO> selectTurnSummaryPage(@Param("appId") Long appId,
                                                  @Param("offset") long offset,
                                                  @Param("limit") long limit);

    /**
     * 统计某应用的轮次数量。
     */
    @Select("SELECT COUNT(DISTINCT turnId) FROM chat_event_log WHERE appId = #{appId} AND isDelete = 0")
    long countTurns(@Param("appId") Long appId);

    /**
     * 批量取当前页轮次的首条用户消息摘要。
     */
    @Select("<script>"
            + "SELECT turnId, LEFT(content, 120) AS userPreview FROM chat_event_log "
            + "WHERE appId = #{appId} AND isDelete = 0 AND eventType = 'USER_MESSAGE' AND turnId IN "
            + "<foreach collection=\"turnIds\" item=\"turnId\" open=\"(\" separator=\",\" close=\")\">"
            + "#{turnId}"
            + "</foreach> "
            + "ORDER BY id"
            + "</script>")
    List<ChatTurnSummaryVO> selectUserPreviews(@Param("appId") Long appId,
                                               @Param("turnIds") List<String> turnIds);

    /**
     * 某轮的事件时间线（按 seq 升序，只取短列与内容摘要）。
     */
    @Select("SELECT id, turnId, seq, round, eventType, role, toolName, createTime, "
            + "CHAR_LENGTH(content) AS contentLength, "
            + "CHAR_LENGTH(reasoningContent) AS reasoningLength, "
            + "CHAR_LENGTH(toolResult) AS toolResultLength, "
            + "LEFT(content, 200) AS contentPreview "
            + "FROM chat_event_log WHERE appId = #{appId} AND turnId = #{turnId} AND isDelete = 0 "
            + "ORDER BY seq ASC, id ASC LIMIT 500")
    List<ChatEventSummaryVO> selectTurnEvents(@Param("appId") Long appId,
                                              @Param("turnId") String turnId);

    /**
     * 物理删除某应用的全部事件（清理任务使用，绕过逻辑删）。
     */
    @Delete("DELETE FROM chat_event_log WHERE appId = #{appId}")
    int deleteByAppIdPhysical(@Param("appId") Long appId);
}
