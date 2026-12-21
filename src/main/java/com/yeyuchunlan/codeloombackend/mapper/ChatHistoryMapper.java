package com.yeyuchunlan.codeloombackend.mapper;

import com.mybatisflex.core.BaseMapper;
import com.yeyuchunlan.codeloombackend.model.dto.chathistory.ChatHistoryQueryRequest;
import com.yeyuchunlan.codeloombackend.model.entity.ChatHistory;
import com.yeyuchunlan.codeloombackend.model.vo.AppStatsVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatHistoryAdminVO;
import com.yeyuchunlan.codeloombackend.model.vo.MyTurnVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 对话历史 Mapper。
 *
 * @author yeyuchunlan
 */
public interface ChatHistoryMapper extends BaseMapper<ChatHistory> {

    /**
     * 批量统计应用的轮次数与最近生成时间。
     */
    @Select("<script>"
            + "SELECT appId, "
            + "COUNT(CASE WHEN messageType = 'user' THEN 1 END) AS turnCount, "
            + "MAX(CASE WHEN messageType = 'user' THEN createTime END) AS lastGenTime "
            + "FROM chat_history WHERE isDelete = 0 AND appId IN "
            + "<foreach collection=\"appIds\" item=\"appId\" open=\"(\" separator=\",\" close=\")\">"
            + "#{appId}"
            + "</foreach> "
            + "GROUP BY appId"
            + "</script>")
    List<AppStatsVO> selectAppTurnStats(@Param("appIds") Collection<Long> appIds);

    /**
     * 管理端对话历史分页查询（仅取预览短列）。
     */
    @Select("<script>"
            + "SELECT id, messageType, appId, userId, createTime, LEFT(message, 200) AS messagePreview "
            + "FROM chat_history WHERE isDelete = 0 "
            + "<if test=\"query.id != null\">AND id = #{query.id} </if>"
            + "<if test=\"query.messageType != null and query.messageType != ''\">AND messageType = #{query.messageType} </if>"
            + "<if test=\"query.appId != null\">AND appId = #{query.appId} </if>"
            + "<if test=\"query.userId != null\">AND userId = #{query.userId} </if>"
            + "<if test=\"query.message != null and query.message != ''\">AND message LIKE CONCAT('%', #{query.message}, '%') </if>"
            + "<if test=\"query.startTime != null\">AND createTime &gt;= #{query.startTime} </if>"
            + "<if test=\"query.endTime != null\">AND createTime &lt;= #{query.endTime} </if>"
            + "<if test=\"query.lastCreateTime != null\">AND createTime &lt; #{query.lastCreateTime} </if>"
            + "ORDER BY "
            + "<choose><when test=\"sortField == 'id'\">id</when><otherwise>createTime</otherwise></choose> "
            + "<choose><when test=\"sortDirection == 'ASC'\">ASC</when><otherwise>DESC</otherwise></choose>"
            + " LIMIT #{offset}, #{limit}"
            + "</script>")
    List<ChatHistoryAdminVO> selectAdminHistoryPage(@Param("query") ChatHistoryQueryRequest query,
                                                    @Param("sortField") String sortField,
                                                    @Param("sortDirection") String sortDirection,
                                                    @Param("offset") long offset,
                                                    @Param("limit") long limit);

    /**
     * 统计管理端对话历史总数。
     */
    @Select("<script>"
            + "SELECT COUNT(*) FROM chat_history WHERE isDelete = 0 "
            + "<if test=\"query.id != null\">AND id = #{query.id} </if>"
            + "<if test=\"query.messageType != null and query.messageType != ''\">AND messageType = #{query.messageType} </if>"
            + "<if test=\"query.appId != null\">AND appId = #{query.appId} </if>"
            + "<if test=\"query.userId != null\">AND userId = #{query.userId} </if>"
            + "<if test=\"query.message != null and query.message != ''\">AND message LIKE CONCAT('%', #{query.message}, '%') </if>"
            + "<if test=\"query.startTime != null\">AND createTime &gt;= #{query.startTime} </if>"
            + "<if test=\"query.endTime != null\">AND createTime &lt;= #{query.endTime} </if>"
            + "<if test=\"query.lastCreateTime != null\">AND createTime &lt; #{query.lastCreateTime} </if>"
            + "</script>")
    long countAdminHistory(@Param("query") ChatHistoryQueryRequest query);

    /**
     * 用户生成历史（本人应用下的 user 消息，游标分页）。
     */
    @Select("<script>"
            + "SELECT id, appId, LEFT(message, 200) AS messagePreview, createTime "
            + "FROM chat_history "
            + "WHERE isDelete = 0 AND messageType = 'user' AND appId IN "
            + "<foreach collection=\"appIds\" item=\"appId\" open=\"(\" separator=\",\" close=\")\">"
            + "#{appId}"
            + "</foreach> "
            + "<if test=\"lastCreateTime != null\">AND createTime &lt; #{lastCreateTime} </if>"
            + "ORDER BY createTime DESC, id DESC LIMIT #{limit}"
            + "</script>")
    List<MyTurnVO> selectMyTurns(@Param("appIds") Collection<Long> appIds,
                                 @Param("lastCreateTime") LocalDateTime lastCreateTime,
                                 @Param("limit") int limit);
}
