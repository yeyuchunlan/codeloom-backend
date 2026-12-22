# 数据库初始化

create database if not exists code_loom;

use code_loom;

-- 用户表
create table if not exists user
(
    id           bigint auto_increment comment 'id' primary key,
    userAccount  varchar(256)                           not null comment '账号',
    userPassword varchar(512)                           not null comment '密码',
    userName     varchar(256)                           null comment '用户昵称',
    userAvatar   varchar(1024)                          null comment '用户头像',
    userProfile  varchar(512)                           null comment '用户简介',
    userRole     varchar(256) default 'user'            not null comment '用户角色：user/admin',
    editTime     datetime     default CURRENT_TIMESTAMP not null comment '编辑时间',
    createTime   datetime     default CURRENT_TIMESTAMP not null comment '创建时间',
    updateTime   datetime     default CURRENT_TIMESTAMP not null on update CURRENT_TIMESTAMP comment '更新时间',
    isDelete     tinyint      default 0                 not null comment '是否删除',
    UNIQUE KEY uk_userAccount (userAccount),
    INDEX idx_userName (userName)
) comment '用户' collate = utf8mb4_unicode_ci;

-- 应用表
create table if not exists app
(
    id           bigint auto_increment comment 'id' primary key,
    appName      varchar(256)                       null comment '应用名称',
    cover        varchar(512)                       null comment '应用封面',
    initPrompt   text                               null comment '应用初始化的 prompt',
    codeGenType  varchar(64)                        null comment '代码生成类型（枚举）',
    deployKey    varchar(64)                        null comment '部署标识',
    deployedTime datetime                           null comment '部署时间',
    priority     int      default 0                 not null comment '优先级',
    userId       bigint                             not null comment '创建用户id',
    editTime     datetime default CURRENT_TIMESTAMP not null comment '编辑时间',
    createTime   datetime default CURRENT_TIMESTAMP not null comment '创建时间',
    updateTime   datetime default CURRENT_TIMESTAMP not null on update CURRENT_TIMESTAMP comment '更新时间',
    isDelete     tinyint  default 0                 not null comment '是否删除',
    UNIQUE KEY uk_deployKey (deployKey),
    INDEX idx_appName (appName),
    INDEX idx_userId (userId)
) comment '应用' collate = utf8mb4_unicode_ci;

-- 对话历史表
create table if not exists chat_history
(
    id          bigint auto_increment comment 'id' primary key,
    message     mediumtext                         not null comment '消息',
    displaySegments longtext                       null comment 'AI 回复展示时间线 JSON',
    messageType varchar(32)                        not null comment 'user/ai',
    turnId      varchar(64)                        null comment '一轮对话标识（user/ai 两行共享）',
    appId       bigint                             not null comment '应用id',
    userId      bigint                             not null comment '创建用户id',
    createTime  datetime default CURRENT_TIMESTAMP not null comment '创建时间',
    updateTime  datetime default CURRENT_TIMESTAMP not null on update CURRENT_TIMESTAMP comment '更新时间',
    isDelete    tinyint  default 0                 not null comment '是否删除',
    INDEX idx_appId (appId),
    INDEX idx_createTime (createTime),
    INDEX idx_appId_createTime (appId, createTime), -- 游标分页查询
    INDEX idx_turnId (turnId)
) comment '对话历史' collate = utf8mb4_unicode_ci;

-- 聊天事件日志表（记忆回放的结构化事实源；chat_history 仍为展示历史）
create table if not exists chat_event_log
(
    id               bigint auto_increment comment 'id' primary key,
    appId            bigint       not null comment '应用 id',
    turnId           varchar(64)  not null comment '一轮对话标识',
    seq              int          not null comment '同一轮内事件顺序，从 0 开始',
    round            int          not null default 0 comment '工具轮序号（0=非工具事件）',
    codeGenType      varchar(32)  not null comment '代码生成类型',
    role             varchar(16)  not null comment 'user/assistant/tool',
    eventType        varchar(32)  not null comment 'USER_MESSAGE/ASSISTANT_TOOL_ROUND/TOOL_RESULT/ASSISTANT_FINAL/ERROR/CONTEXT_SUMMARY',
    content          longtext     null comment '用户原文/轮内原文/最终模型原文/错误信息/上下文摘要',
    reasoningContent longtext     null comment '深度思考：TOOL_ROUND=该轮分段；FINAL=最终段',
    toolCalls        longtext     null comment 'TOOL_ROUND：整轮工具调用 JSON 数组 [{id,name,arguments}]',
    toolCallId       varchar(64)  null comment 'TOOL_RESULT：工具调用 id',
    toolName         varchar(64)  null comment 'TOOL_RESULT：工具名称',
    toolResult       longtext     null comment 'TOOL_RESULT：工具返回完整结果',
    summaryUpToId    bigint       null comment 'CONTEXT_SUMMARY：摘要覆盖到的最大事件 id（回放边界）',
    userId           bigint       not null comment '用户 id',
    createTime       datetime default CURRENT_TIMESTAMP not null comment '创建时间',
    updateTime       datetime default CURRENT_TIMESTAMP not null on update CURRENT_TIMESTAMP comment '更新时间',
    isDelete         tinyint  default 0 not null comment '是否删除',
    index idx_appId_id (appId, id),
    index idx_isDelete_updateTime (isDelete, updateTime)
) comment '聊天事件日志' collate = utf8mb4_unicode_ci;

-- 每轮用量事实表（不随对话内容清理，供展示、额度与后续计费使用）
create table if not exists chat_turn_usage
(
    id                 bigint auto_increment comment 'id' primary key,
    turnId             varchar(64)  not null comment '一轮对话标识',
    appId              bigint       not null comment '应用 id',
    userId             bigint       not null comment '用户 id',
    inputTokens        bigint       null comment '提供商报告的本轮累计输入 token',
    outputTokens       bigint       null comment '提供商报告的本轮累计输出 token',
    totalTokens        bigint       null comment '提供商报告的本轮累计 token',
    cachedInputTokens  bigint       null comment '提供商报告的缓存命中输入 token',
    modelCallCount     int          not null default 0 comment '本轮完成的模型调用次数',
    toolCallCount      int          not null default 0 comment '本轮完成的工具调用次数',
    modelName          varchar(128) null comment '实际响应的模型名',
    durationMs         bigint       not null default 0 comment '从用户发送到落库的耗时（毫秒）',
    status             varchar(16)  not null comment 'success/cancelled/failed/incomplete',
    createTime         datetime     default CURRENT_TIMESTAMP not null comment '创建时间',
    unique key uk_turnId (turnId),
    index idx_appId_createTime (appId, createTime),
    index idx_userId_createTime (userId, createTime)
) comment '对话轮次用量' collate = utf8mb4_unicode_ci;
