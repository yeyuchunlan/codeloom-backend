package com.yeyuchunlan.codeloombackend.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 对话历史展示分段：按生成过程中的真实时间顺序保存文字、思考与工具动作。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatHistorySegmentVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * thinking / text / action
     */
    private String kind;

    private String text;

    private String id;

    private String name;

    private String action;

    private String path;

    private Long size;

    private String summary;

    /**
     * action 状态：pending / done / failed
     */
    private String state;
}
