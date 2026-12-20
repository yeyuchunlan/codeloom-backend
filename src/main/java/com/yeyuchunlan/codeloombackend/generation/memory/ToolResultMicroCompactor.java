package com.yeyuchunlan.codeloombackend.generation.memory;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.generation.config.MemoryProperties;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 工具结果微压缩（P1）：把较早、可从磁盘重读的工具结果替换为占位符。
 * <p>
 * 一次性读改写，不做 ChatMemoryStore 装饰器（原因见 {@link MemoryPairingRepair} 注释）。
 * 只替换结果文本，保留 toolCallId 与工具名，不破坏 tool_calls 配对。
 */
@Slf4j
@Component
public class ToolResultMicroCompactor {

    @Resource
    private MemoryProperties memoryProperties;

    /**
     * 读取工作上下文，压缩旧工具结果，有变化才写回。
     *
     * @return true 表示本次实际写回了压缩后的消息
     */
    public boolean compactAndPersist(Object memoryId, ChatMemoryStore store) {
        if (!memoryProperties.isMicroCompactEnabled()) {
            return false;
        }
        List<ChatMessage> messages = store.getMessages(memoryId);
        if (messages == null || messages.isEmpty()) {
            return false;
        }
        CompactionResult result = compact(messages);
        if (result.compactedCount() == 0) {
            return false;
        }
        store.updateMessages(memoryId, result.messages());
        log.info("工具结果微压缩完成，memoryId={}，压缩 {} 条", memoryId, result.compactedCount());
        return true;
    }

    private CompactionResult compact(List<ChatMessage> messages) {
        Set<String> tools = Set.copyOf(memoryProperties.getMicroCompactTools());
        Map<String, ToolExecutionRequest> requestsById = new HashMap<>();
        List<Integer> resultIndices = new ArrayList<>();
        for (int i = 0; i < messages.size(); i++) {
            ChatMessage message = messages.get(i);
            if (message instanceof AiMessage aiMessage && aiMessage.hasToolExecutionRequests()) {
                for (ToolExecutionRequest request : aiMessage.toolExecutionRequests()) {
                    requestsById.put(request.id(), request);
                }
            } else if (message instanceof ToolExecutionResultMessage) {
                resultIndices.add(i);
            }
        }
        int keep = memoryProperties.getKeepRecentToolResults();
        if (resultIndices.size() <= keep) {
            return new CompactionResult(messages, 0);
        }
        int minChars = memoryProperties.getMicroCompactMinChars();
        Set<Integer> toCompact = Set.copyOf(resultIndices.subList(0, resultIndices.size() - keep));
        List<ChatMessage> compacted = new ArrayList<>(messages.size());
        int compactedCount = 0;
        for (int i = 0; i < messages.size(); i++) {
            ChatMessage message = messages.get(i);
            if (toCompact.contains(i) && message instanceof ToolExecutionResultMessage toolResult) {
                String text = toolResult.text();
                if (text != null && text.length() > minChars && tools.contains(toolResult.toolName())) {
                    compacted.add(ToolExecutionResultMessage.from(
                            toolResult.id(), toolResult.toolName(),
                            placeholder(toolResult.toolName(), requestsById.get(toolResult.id()))));
                    compactedCount++;
                    continue;
                }
            }
            compacted.add(message);
        }
        return new CompactionResult(compacted, compactedCount);
    }

    private String placeholder(String toolName, ToolExecutionRequest request) {
        String path = extractPath(request);
        if ("readFile".equals(toolName)) {
            return StrUtil.isBlank(path)
                    ? "[已读取文件，内容已省略；如需内容请重新调用 readFile]"
                    : "[已读取文件 " + path + "，内容已省略；如需内容请重新调用 readFile]";
        }
        // readDir/searchPhotos 为旧工具名，保留以兼容历史记忆中的工具结果
        if ("listFiles".equals(toolName) || "readDir".equals(toolName)) {
            return StrUtil.isBlank(path)
                    ? "[已列出目录文件清单，内容已省略；可重新调用 listFiles]"
                    : "[已列出目录 " + path + " 的文件清单，内容已省略；可重新调用 listFiles]";
        }
        if ("searchFiles".equals(toolName)) {
            return "[已搜索文件内容，结果已省略；如需结果请重新调用 searchFiles]";
        }
        if ("searchImages".equals(toolName) || "searchPhotos".equals(toolName)) {
            return "[已搜索图片，结果已省略；如需图片请重新调用 searchImages]";
        }
        if ("readUrl".equals(toolName)) {
            return "[已阅读网页，正文已省略；如需内容请重新调用 readUrl]";
        }
        return "[已执行 " + toolName + "，结果已省略]";
    }

    private String extractPath(ToolExecutionRequest request) {
        if (request == null || StrUtil.isBlank(request.arguments())) {
            return null;
        }
        try {
            JSONObject arguments = JSONUtil.parseObj(request.arguments());
            String path = arguments.getStr("relativeFilePath");
            if (StrUtil.isNotBlank(path)) {
                return path;
            }
            path = arguments.getStr("relativeDirPath");
            return StrUtil.isNotBlank(path) ? path : arguments.getStr("path");
        } catch (Exception e) {
            return null;
        }
    }

    private record CompactionResult(List<ChatMessage> messages, int compactedCount) {
    }
}
