package com.yeyuchunlan.codeloombackend.model.entity;

import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.mybatisflex.core.keygen.KeyGenerators;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 聊天事件日志实体（记忆回放的结构化事实源）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("chat_event_log")
public class ChatEventLog implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    @Id(keyType = KeyType.Generator, value = KeyGenerators.snowFlakeId)
    private Long id;

    /**
     * 应用 ID
     */
    @Column("appId")
    private Long appId;

    /**
     * 一轮对话标识，同轮事件共享
     */
    @Column("turnId")
    private String turnId;

    /**
     * 同一轮内事件顺序，从 0 开始
     */
    private Integer seq;

    /**
     * 工具轮序号（0 表示非工具事件）
     */
    private Integer round;

    /**
     * 代码生成类型
     */
    @Column("codeGenType")
    private String codeGenType;

    /**
     * 消息角色：user / assistant / tool
     */
    private String role;

    /**
     * 事件类型：USER_MESSAGE / ASSISTANT_TOOL_ROUND / TOOL_RESULT / ASSISTANT_FINAL / ERROR / CONTEXT_SUMMARY
     */
    @Column("eventType")
    private String eventType;

    /**
     * 用户原文、轮内原文、最终模型原文、错误信息或上下文摘要
     */
    private String content;

    /**
     * 深度思考：TOOL_ROUND 为该轮分段，ASSISTANT_FINAL 为最终段
     */
    @Column("reasoningContent")
    private String reasoningContent;

    /**
     * TOOL_ROUND：整轮工具调用 JSON 数组 [{id,name,arguments}]
     */
    @Column("toolCalls")
    private String toolCalls;

    /**
     * TOOL_RESULT：工具调用 ID
     */
    @Column("toolCallId")
    private String toolCallId;

    /**
     * TOOL_RESULT：工具名称
     */
    @Column("toolName")
    private String toolName;

    /**
     * TOOL_RESULT：工具执行结果（写库前按配置截断）
     */
    @Column("toolResult")
    private String toolResult;

    /**
     * CONTEXT_SUMMARY：摘要覆盖到的最大事件 id（回放边界）
     */
    @Column("summaryUpToId")
    private Long summaryUpToId;

    /**
     * 用户 ID
     */
    @Column("userId")
    private Long userId;

    /**
     * 创建时间
     */
    @Column("createTime")
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    @Column("updateTime")
    private LocalDateTime updateTime;

    /**
     * 逻辑删除标记：0 正常，1 已删除
     */
    @Column(value = "isDelete", isLogicDelete = true)
    private Integer isDelete;
}
