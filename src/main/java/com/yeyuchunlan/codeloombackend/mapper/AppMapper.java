package com.yeyuchunlan.codeloombackend.mapper;

import com.mybatisflex.core.BaseMapper;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 应用 映射层。
 *
 * @author yeyuchunlan
 */
public interface AppMapper extends BaseMapper<App> {

    @Select("SELECT id, codeGenType, deployKey FROM app WHERE isDelete = 1 AND updateTime < #{cutoff}")
    List<App> selectPurgeCandidates(@Param("cutoff") LocalDateTime cutoff);

    @Delete("DELETE FROM app WHERE id = #{id}")
    int deleteByIdPhysical(@Param("id") Long id);
}
