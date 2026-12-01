package com.yeyuchunlan.codeloombackend.model.dto.event;

import com.yeyuchunlan.codeloombackend.common.PageRequest;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;
import java.io.Serializable;

/**
 * 管理端事件查询请求。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class ChatEventQueryRequest extends PageRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 应用 id
     */
    private Long appId;

    /**
     * 本轮对话标识（可选，按轮过滤）
     */
    private String turnId;
}
