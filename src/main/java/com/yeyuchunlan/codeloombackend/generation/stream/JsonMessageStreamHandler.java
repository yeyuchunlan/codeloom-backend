package com.yeyuchunlan.codeloombackend.generation.stream;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.generation.session.AppGenerationRegistry;
import com.yeyuchunlan.codeloombackend.generation.message.AiResponseMessage;
import com.yeyuchunlan.codeloombackend.generation.message.FinalTextMessage;
import com.yeyuchunlan.codeloombackend.generation.message.StreamMessage;
import com.yeyuchunlan.codeloombackend.generation.message.StreamMessageTypeEnum;
import com.yeyuchunlan.codeloombackend.generation.message.ThinkingMessage;
import com.yeyuchunlan.codeloombackend.generation.message.ToolExecutedMessage;
import com.yeyuchunlan.codeloombackend.generation.message.ToolRequestMessage;
import com.yeyuchunlan.codeloombackend.generation.message.ToolRoundMessage;
import com.yeyuchunlan.codeloombackend.generation.message.TurnUsageMessage;
import com.yeyuchunlan.codeloombackend.generation.tool.BaseTool;
import com.yeyuchunlan.codeloombackend.generation.tool.FileDeleteTool;
import com.yeyuchunlan.codeloombackend.generation.tool.EditFileTool;
import com.yeyuchunlan.codeloombackend.generation.tool.FileWriteTool;
import com.yeyuchunlan.codeloombackend.generation.tool.ToolManager;
import com.yeyuchunlan.codeloombackend.generation.config.MemoryProperties;
import com.yeyuchunlan.codeloombackend.generation.stream.TurnFlushService;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.vo.ChatHistorySegmentVO;
import com.yeyuchunlan.codeloombackend.service.ChatEventLogService;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * JSON 消息流处理器
 * 处理流式响应：解析工具事件、聚合落库内容、生成前端动作标签数据；轮末统一落库。
 */
@Slf4j
@Component
public class JsonMessageStreamHandler {

    @Resource
    private ToolManager toolManager;

    @Resource
    private TurnFlushService turnFlushService;

    @Resource
    private ChatEventLogService chatEventLogService;

    @Resource
    private MemoryProperties memoryProperties;

    @Resource
    private AppGenerationRegistry appGenerationRegistry;

    @Resource
    private ChatMemoryStore redisChatMemoryStore;

    /**
     * 处理 TokenStream
     *
     * @param originFlux   原始流
     * @param appId        应用ID
     * @param codeGenType  代码生成类型
     * @param loginUser    登录用户
     * @param turnId       本轮对话标识
     * @param userMessage  用户消息
     * @param codeChanged  是否执行过改动项目文件的工具
     * @return 处理后的流
     */
    public Flux<String> handle(Flux<String> originFlux, long appId, String codeGenType, User loginUser,
                               String turnId, String userMessage, AtomicBoolean codeChanged) {
        TurnAccumulator accumulator = new TurnAccumulator(appId, loginUser.getId(), turnId, codeGenType, userMessage);
        // 用于跟踪已经见过的工具ID，判断是否是第一次调用
        Set<String> seenToolIds = new HashSet<>();
        return originFlux
                .map(chunk -> handleJsonMessageChunk(chunk, accumulator, seenToolIds, codeChanged))
                .filter(StrUtil::isNotEmpty)
                .doOnComplete(() -> {
                    if (appGenerationRegistry.isCancelled(turnId)) {
                        flushCancelled(accumulator);
                        return;
                    }
                    try {
                        turnFlushService.flushSuccess(accumulator);
                    } catch (Exception e) {
                        log.error("轮次落库失败, turnId={}", turnId, e);
                        return;
                    }
                    try {
                        chatEventLogService.softDeleteOlderThan(appId, memoryProperties.getKeepEvents());
                    } catch (Exception e) {
                        log.warn("事件日志清理失败, appId={}", appId, e);
                    }
                })
                .doOnError(error -> {
                    try {
                        turnFlushService.flushError(accumulator, error.getMessage());
                    } catch (Exception e) {
                        log.error("失败轮次落库失败, turnId={}", turnId, e);
                    }
                })
                // 订阅被取消（主动停止或心跳探测到断连）一律按停止收尾
                .doOnCancel(() -> {
                    appGenerationRegistry.requestCancel(appId);
                    flushCancelled(accumulator);
                });
    }

    /**
     * 停止收尾：落库后追加 Redis 记忆（DB 事务已提交），失败只记日志。
     */
    private void flushCancelled(TurnAccumulator accumulator) {
        try {
            if (!turnFlushService.flushCancelled(accumulator)) {
                return;
            }
        } catch (Exception e) {
            log.error("停止轮次落库失败, turnId={}", accumulator.getTurnId(), e);
            return;
        }
        if (accumulator.getFinalText() != null) {
            // 模型其实已完成，框架已把最终回复写入记忆
            return;
        }
        try {
            List<ChatMessage> messages = new ArrayList<>(redisChatMemoryStore.getMessages(accumulator.getAppId()));
            messages.add(AiMessage.from(TurnFlushService.stoppedText(accumulator.getModelText())));
            redisChatMemoryStore.updateMessages(accumulator.getAppId(), messages);
        } catch (Exception e) {
            log.warn("停止轮次写入记忆失败, appId={}", accumulator.getAppId(), e);
        }
    }

    /**
     * 解析并收集 TokenStream 数据
     */
    private String handleJsonMessageChunk(String chunk, TurnAccumulator accumulator,
                                          Set<String> seenToolIds, AtomicBoolean codeChanged) {
        StreamMessage streamMessage = JSONUtil.toBean(chunk, StreamMessage.class);
        StreamMessageTypeEnum typeEnum = StreamMessageTypeEnum.getEnumByValue(streamMessage.getType());
        if (typeEnum == null) {
            log.error("不支持的消息类型: {}", streamMessage.getType());
            return "";
        }
        switch (typeEnum) {
            case AI_RESPONSE -> {
                AiResponseMessage aiMessage = JSONUtil.toBean(chunk, AiResponseMessage.class);
                String data = aiMessage.getData();
                accumulator.appendDisplay(data);
                accumulator.appendModelText(data);
                accumulator.appendSegmentText(data);
                return data;
            }
            case THINKING -> {
                // 深度思考进入展示分段，同时原样转发给前端
                ThinkingMessage thinkingMessage = JSONUtil.toBean(chunk, ThinkingMessage.class);
                String data = thinkingMessage.getData();
                accumulator.appendSegmentThinking(data);
                return chunk;
            }
            case FILE_STREAM -> {
                // 写文件参数增量：只透传给前端实时展示，不进累加器、不落库
                return chunk;
            }
            case TOOL_ROUND -> {
                // 内部消息：整轮工具调用，只进累加器，不转发前端
                ToolRoundMessage roundMessage = JSONUtil.toBean(chunk, ToolRoundMessage.class);
                accumulator.addRound(roundMessage.getText(), roundMessage.getToolCalls(), roundMessage.getThinking());
                return "";
            }
            case FINAL_TEXT -> {
                // 内部消息：模型最终回复原文，只进累加器，不转发前端
                FinalTextMessage finalTextMessage = JSONUtil.toBean(chunk, FinalTextMessage.class);
                accumulator.setFinalText(finalTextMessage.getText());
                accumulator.setFinalThinking(finalTextMessage.getThinking());
                return "";
            }
            case TURN_USAGE -> {
                TurnUsageMessage usage = JSONUtil.toBean(chunk, TurnUsageMessage.class);
                accumulator.recordTerminalUsage(usage.getInputTokens(), usage.getOutputTokens(),
                        usage.getTotalTokens(), usage.getModelCallCount(), usage.getModelName());
                JSONObject json = JSONUtil.createObj()
                        .set("type", StreamMessageTypeEnum.TURN_USAGE.getValue())
                        .set("turnId", accumulator.getTurnId())
                        .set("inputTokens", usage.getInputTokens())
                        .set("outputTokens", usage.getOutputTokens())
                        .set("totalTokens", usage.getTotalTokens())
                        .set("modelCallCount", accumulator.getCompletedModelCallCount())
                        .set("toolCallCount", accumulator.getResults().size())
                        .set("modelName", usage.getModelName())
                        .set("durationMs", accumulator.getDurationMs())
                        .set("status", appGenerationRegistry.isCancelled(accumulator.getTurnId())
                                ? "cancelled" : "success");
                return json.toString();
            }
            case TOOL_REQUEST -> {
                ToolRequestMessage toolRequestMessage = JSONUtil.toBean(chunk, ToolRequestMessage.class);
                String toolId = toolRequestMessage.getId();
                String toolName = toolRequestMessage.getName();
                if (toolId == null || seenToolIds.contains(toolId)) {
                    return "";
                }
                seenToolIds.add(toolId);
                ToolAction action = resolveAction(toolName, parseArguments(toolRequestMessage.getArguments()));
                accumulator.upsertSegmentAction(displayActionSegment(toolId, toolName, "pending", action));
                return toolActionJson(toolId, toolName, "pending", action, "正在" + action.summary());
            }
            case TOOL_EXECUTED -> {
                ToolExecutedMessage toolExecutedMessage = JSONUtil.toBean(chunk, ToolExecutedMessage.class);
                String toolName = toolExecutedMessage.getName();
                JSONObject arguments = parseArguments(toolExecutedMessage.getArguments());
                BaseTool tool = toolManager.getTool(toolName);
                // 写文件、改文件、删文件都意味着项目代码发生变化
                if (tool instanceof FileWriteTool || tool instanceof EditFileTool || tool instanceof FileDeleteTool) {
                    codeChanged.set(true);
                }
                ToolAction action = resolveAction(toolName, arguments);
                accumulator.appendDisplay(String.format("\n\n%s\n\n", action.summary()));
                accumulator.addResult(toolExecutedMessage.getId(), toolName, toolExecutedMessage.getResult());
                accumulator.upsertSegmentAction(
                        displayActionSegment(toolExecutedMessage.getId(), toolName, "done", action));
                return toolActionJson(toolExecutedMessage.getId(), toolName, "done", action, action.summary());
            }
            default -> {
                log.error("不支持的消息类型: {}", typeEnum);
                return "";
            }
        }
    }

    /**
     * 工具动作视图：action 供前端选图标/跳转，summary 供展示与历史。
     */
    private record ToolAction(String action, String path, Long size, String summary) {
    }

    private JSONObject parseArguments(String arguments) {
        if (StrUtil.isBlank(arguments)) {
            return null;
        }
        try {
            return JSONUtil.parseObj(arguments);
        } catch (Exception e) {
            log.debug("工具参数解析失败: {}", arguments);
            return null;
        }
    }

    private ToolAction resolveAction(String toolName, JSONObject arguments) {
        if (toolName == null) {
            return fallback(null);
        }
        String path = arguments == null ? null : arguments.getStr("relativeFilePath");
        switch (toolName) {
            case "writeFile" -> {
                if (StrUtil.isBlank(path)) {
                    return fallback(toolName);
                }
                String content = arguments.getStr("content");
                long size = content == null ? 0 : content.getBytes(StandardCharsets.UTF_8).length;
                return new ToolAction("write", path, size, String.format("写入文件 %s（%s）", path, formatSize(size)));
            }
            case "editFile" -> {
                return StrUtil.isBlank(path) ? fallback(toolName)
                        : new ToolAction("modify", path, null, "修改文件 " + path);
            }
            case "deleteFile" -> {
                return StrUtil.isBlank(path) ? fallback(toolName)
                        : new ToolAction("delete", path, null, "删除文件 " + path);
            }
            case "readFile" -> {
                return StrUtil.isBlank(path) ? fallback(toolName)
                        : new ToolAction("read", path, null, "读取文件 " + path);
            }
            case "listFiles" -> {
                String dir = arguments == null ? null : arguments.getStr("relativeDirPath");
                if (StrUtil.isBlank(dir)) {
                    dir = ".";
                }
                return new ToolAction("list", dir, null, "列出文件 " + dir);
            }
            case "searchFiles" -> {
                return new ToolAction("search", null, null, "搜索文件内容 " + arg(arguments, "pattern"));
            }
            case "searchImages" -> {
                return new ToolAction("image", null, null, "搜索图片 " + arg(arguments, "query"));
            }
            case "searchWeb" -> {
                return new ToolAction("search", null, null, "联网搜索 " + arg(arguments, "query"));
            }
            case "readUrl" -> {
                return new ToolAction("fetch", null, null, "阅读网页 " + arg(arguments, "url"));
            }
            default -> {
                return fallback(toolName);
            }
        }
    }

    private ToolAction fallback(String toolName) {
        return new ToolAction("other", null, null, "调用工具 " + StrUtil.blankToDefault(toolName, "unknown"));
    }

    private String arg(JSONObject arguments, String key) {
        String value = arguments == null ? null : arguments.getStr(key);
        return StrUtil.blankToDefault(value, "-");
    }

    private String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        return String.format("%.1f KB", bytes / 1024.0);
    }

    private String toolActionJson(String id, String name, String state, ToolAction action, String summary) {
        JSONObject json = JSONUtil.createObj()
                .set("type", "tool_action")
                .set("id", id)
                .set("name", name)
                .set("action", action.action())
                .set("state", state)
                .set("summary", summary);
        if (action.path() != null) {
            json.set("path", action.path());
        }
        if (action.size() != null) {
            json.set("size", action.size());
        }
        return json.toString();
    }

    private ChatHistorySegmentVO displayActionSegment(String id, String name, String state, ToolAction action) {
        return ChatHistorySegmentVO.builder()
                .kind("action")
                .id(id)
                .name(name)
                .action(action.action())
                .path(action.path())
                .size(action.size())
                .summary(action.summary())
                .state(state)
                .build();
    }
}
