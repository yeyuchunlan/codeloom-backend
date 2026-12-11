# 数据库初始化

-- 创建库
create database if not exists code_loom;

-- 切换库
use code_loom;

-- 用户表
-- 以下是建表语句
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
    UNIQUE KEY uk_deployKey (deployKey), -- 确保部署标识唯一
    INDEX idx_appName (appName),         -- 提升基于应用名称的查询性能
    INDEX idx_userId (userId)            -- 提升基于用户 ID 的查询性能
) comment '应用' collate = utf8mb4_unicode_ci;
-- 对话历史表
create table if not exists chat_history
(
    id          bigint auto_increment comment 'id' primary key,
    message     mediumtext                         not null comment '消息',
    reasoningContent longtext                      null comment '深度思考（仅 AI 行有值）',
    messageType varchar(32)                        not null comment 'user/ai',
    appId       bigint                             not null comment '应用id',
    userId      bigint                             not null comment '创建用户id',
    createTime  datetime default CURRENT_TIMESTAMP not null comment '创建时间',
    updateTime  datetime default CURRENT_TIMESTAMP not null on update CURRENT_TIMESTAMP comment '更新时间',
    isDelete    tinyint  default 0                 not null comment '是否删除',
    INDEX idx_appId (appId),                       -- 提升基于应用的查询性能
    INDEX idx_createTime (createTime),             -- 提升基于时间的查询性能
    INDEX idx_appId_createTime (appId, createTime) -- 游标查询核心索引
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
    toolResult       longtext     null comment 'TOOL_RESULT：结果（写库前截断 32KB）',
    summaryUpToId    bigint       null comment 'CONTEXT_SUMMARY：摘要覆盖到的最大事件 id（回放边界）',
    userId           bigint       not null comment '用户 id',
    createTime       datetime default CURRENT_TIMESTAMP not null comment '创建时间',
    updateTime       datetime default CURRENT_TIMESTAMP not null on update CURRENT_TIMESTAMP comment '更新时间',
    isDelete         tinyint  default 0 not null comment '是否删除',
    index idx_appId_id (appId, id)
) comment '聊天事件日志' collate = utf8mb4_unicode_ci;

-- 上下文摘要压缩（P2）：事件日志表增加摘要回放边界列
-- 执行前请确认目标库为 code_loom；本语句只新增可空列，不影响既有数据
alter table chat_event_log
    add column summaryUpToId bigint null comment 'CONTEXT_SUMMARY：摘要覆盖到的最大事件 id（回放边界）';