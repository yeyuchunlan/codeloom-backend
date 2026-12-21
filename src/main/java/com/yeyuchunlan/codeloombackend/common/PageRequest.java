package com.yeyuchunlan.codeloombackend.common;

import cn.hutool.core.util.StrUtil;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.exception.ThrowUtils;
import lombok.Data;

import java.util.Set;

/**
 * 分页请求参数。
 */
@Data
public class PageRequest {

    /**
     * 当前页号
     */
    private int pageNum = 1;

    /**
     * 页面大小
     */
    private int pageSize = 10;

    /**
     * 排序字段
     */
    private String sortField;

    /**
     * 排序顺序（默认降序）
     */
    private String sortOrder = "descend";

    /**
     * 管理端分页护栏：pageSize 限 1~50，sortField 限白名单（空值放行，由端点给默认排序）。
     *
     * @param allowedSortFields 允许的排序字段白名单
     */
    public void checkAdminPage(Set<String> allowedSortFields) {
        ThrowUtils.throwIf(pageNum < 1 || pageSize < 1 || pageSize > 50,
                ErrorCode.PARAMS_ERROR, "分页参数不合法（每页最多 50 条）");
        ThrowUtils.throwIf(StrUtil.isNotBlank(sortField) && !allowedSortFields.contains(sortField),
                ErrorCode.PARAMS_ERROR, "不支持的排序字段");
    }
}
