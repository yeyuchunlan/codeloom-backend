package com.yeyuchunlan.codeloombackend.model.dto.event;

import com.yeyuchunlan.codeloombackend.common.PageRequest;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;
import java.io.Serializable;

/**
 * 管理端事件应用列表查询请求。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class ChatEventAppQueryRequest extends PageRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 应用 ID 或应用名称关键字
     */
    private String keyword;
}
