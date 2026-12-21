package com.yeyuchunlan.codeloombackend.mapper;

import com.mybatisflex.core.BaseMapper;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.vo.UserStatsVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;

/**
 * 用户 Mapper。
 *
 * @author yeyuchunlan
 */
public interface UserMapper extends BaseMapper<User> {

    /**
     * 批量统计用户的应用数量。
     */
    @Select("<script>"
            + "SELECT userId, COUNT(*) AS appCount FROM app "
            + "WHERE isDelete = 0 AND userId IN "
            + "<foreach collection=\"userIds\" item=\"userId\" open=\"(\" separator=\",\" close=\")\">"
            + "#{userId}"
            + "</foreach> "
            + "GROUP BY userId"
            + "</script>")
    List<UserStatsVO> selectUserAppCounts(@Param("userIds") Collection<Long> userIds);

    /**
     * 批量统计用户的轮次数与最近活跃时间（chat_history 口径）。
     */
    @Select("<script>"
            + "SELECT a.userId AS userId, "
            + "COUNT(CASE WHEN h.messageType = 'user' THEN 1 END) AS turnCount, "
            + "MAX(h.createTime) AS lastActiveTime "
            + "FROM app a LEFT JOIN chat_history h ON h.appId = a.id AND h.isDelete = 0 "
            + "WHERE a.isDelete = 0 AND a.userId IN "
            + "<foreach collection=\"userIds\" item=\"userId\" open=\"(\" separator=\",\" close=\")\">"
            + "#{userId}"
            + "</foreach> "
            + "GROUP BY a.userId"
            + "</script>")
    List<UserStatsVO> selectUserTurnStats(@Param("userIds") Collection<Long> userIds);
}
