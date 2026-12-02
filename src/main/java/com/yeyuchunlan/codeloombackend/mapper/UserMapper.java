package com.yeyuchunlan.codeloombackend.mapper;

import com.mybatisflex.core.BaseMapper;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 用户 映射层。
 *
 * @author yeyuchunlan
 */
public interface UserMapper extends BaseMapper<User> {

    @Select("SELECT id FROM `user` WHERE isDelete = 1 AND updateTime < #{cutoff}")
    List<User> selectPurgeCandidates(@Param("cutoff") LocalDateTime cutoff);

    @Delete("DELETE FROM `user` WHERE id = #{id}")
    int deleteByIdPhysical(@Param("id") Long id);
}
