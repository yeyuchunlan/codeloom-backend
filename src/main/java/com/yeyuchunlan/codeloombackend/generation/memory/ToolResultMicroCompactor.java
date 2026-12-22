package com.yeyuchunlan.codeloombackend.generation.memory;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.generation.config.MemoryProperties;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.TokenCountEstimator;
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
 * 工具上下文微压缩（P1）：上下文达到水位后，压缩较早完整轮次中的工具参数和结果。
 * <p>
 * 只修改 Redis 工作上下文，不修改数据库事件。保留最近完整轮次和工具调用配对。
 */
@Slf4j
@Component
public class ToolResultMicroCompactor {

    private static final Set<String> ARGUMENT_COMPACT_TOOLS = Set.of("writeFile", "editFile");

    private static final String RESULT_COMPACTED_PREFIX = "[历史工具结果已压缩] ";

    private static final String WRITE_CONTENT_PLACEHOLDER_PREFIX = "[历史写入内容已省略：";

    private static final String EDIT_OLD_PLACEHOLDER_PREFIX = "[历史旧片段已省略：";

    private static final String EDIT_NEW_PLACEHOLDER_PREFIX = "[历史新片段已省略：";

    private static final int RESULT_PREVIEW_LINES = 5;

    private static final int RESULT_PREVIEW_CHARS = 120;

    @Resource
    private MemoryProperties memoryProperties;

    @Resource
    private TokenCountEstimator tokenCountEstimator;

    /**
     * 读取工作上下文，达到压缩水位后批量压缩较早完整轮次，有变化才写回。
     */
    public boolean compactAndPersist(Object memoryId, ChatMemoryStore store) {
        if (!memoryProperties.isMicroCompactEnabled()) {
            return false;
        }
        List<ChatMessage> messages = store.getMessages(memoryId);
        if (messages == null || messages.isEmpty()) {
            return false;
        }
        List<ChatMessage> compacted = compactIfNeeded(messages);
        if (compacted == messages) {
            return false;
        }
        store.updateMessages(memoryId, compacted);
        log.info("工具上下文微压缩完成，memoryId={}，消息数={}", memoryId, compacted.size());
        return true;
    }

    /**
     * 未达到触发水位或不足可压缩轮次时返回原列表；否则返回压缩后的新列表。
     */
    public List<ChatMessage> compactIfNeeded(List<ChatMessage> messages) {
        if (!memoryProperties.isMicroCompactEnabled() || messages == null || messages.isEmpty()) {
            return messages;
        }
        int triggerTokens = (int) (memoryProperties.getMaxTokens() * memoryProperties.getCompactTriggerRatio());
        if (tokenCountEstimator.estimateTokenCountInMessages(messages) <= triggerTokens) {
            return messages;
        }
        return compact(messages).messages();
    }

    private CompactionResult compact(List<ChatMessage> messages) {
        int boundary = findBoundary(messages);
        if (boundary <= 0) {
            return new CompactionResult(messages, 0);
        }
        Set<String> resultTools = Set.copyOf(memoryProperties.getMicroCompactTools());
        Map<String, ToolExecutionRequest> originalRequests = collectRequests(messages);
        int minSavedChars = Math.max(1, memoryProperties.getMicroCompactMinChars());
        List<ChatMessage> compacted = new ArrayList<>(messages.size());
        int changedCount = 0;
        for (int i = 0; i < messages.size(); i++) {
            ChatMessage message = messages.get(i);
            if (i >= boundary) {
                compacted.add(message);
                continue;
            }
            if (message instanceof AiMessage aiMessage && aiMessage.hasToolExecutionRequests()) {
                List<ToolExecutionRequest> requests = compactRequests(aiMessage.toolExecutionRequests(), minSavedChars);
                if (requests != aiMessage.toolExecutionRequests()) {
                    AiMessage.Builder builder = AiMessage.builder()
                            .text(aiMessage.text())
                            .toolExecutionRequests(requests);
                    if (aiMessage.thinking() != null) {
                        builder.thinking(aiMessage.thinking());
                    }
                    compacted.add(builder.build());
                    changedCount++;
                } else {
                    compacted.add(aiMessage);
                }
                continue;
            }
            if (message instanceof ToolExecutionResultMessage resultMessage) {
                String text = resultMessage.text();
                if (resultTools.contains(resultMessage.toolName()) && text != null) {
                    String summary = summarizeResult(resultMessage.toolName(), text,
                            originalRequests.get(resultMessage.id()), minSavedChars);
                    if (!summary.equals(text)) {
                        compacted.add(ToolExecutionResultMessage.from(
                                resultMessage.id(), resultMessage.toolName(), summary));
                        changedCount++;
                        continue;
                    }
                }
            }
            compacted.add(message);
        }
        return changedCount == 0 ? new CompactionResult(messages, 0) : new CompactionResult(compacted, changedCount);
    }

    private int findBoundary(List<ChatMessage> messages) {
        List<Integer> turnStarts = new ArrayList<>();
        for (int i = 0; i < messages.size(); i++) {
            if (messages.get(i) instanceof UserMessage userMessage
                    && !userMessage.singleText().startsWith(ContextCompactionService.SUMMARY_MARKER)) {
                turnStarts.add(i);
            }
        }
        int keepTurns = Math.max(0, memoryProperties.getKeepRecentTurns());
        if (turnStarts.size() <= keepTurns) {
            return -1;
        }
        return turnStarts.get(keepTurns == 0 ? 0 : turnStarts.size() - keepTurns);
    }

    private Map<String, ToolExecutionRequest> collectRequests(List<ChatMessage> messages) {
        Map<String, ToolExecutionRequest> requests = new HashMap<>();
        for (ChatMessage message : messages) {
            if (message instanceof AiMessage aiMessage && aiMessage.hasToolExecutionRequests()) {
                for (ToolExecutionRequest request : aiMessage.toolExecutionRequests()) {
                    requests.put(request.id(), request);
                }
            }
        }
        return requests;
    }

    private List<ToolExecutionRequest> compactRequests(List<ToolExecutionRequest> requests, int minSavedChars) {
        List<ToolExecutionRequest> compacted = new ArrayList<>(requests.size());
        boolean changed = false;
        for (ToolExecutionRequest request : requests) {
            ToolExecutionRequest replacement = compactRequest(request, minSavedChars);
            compacted.add(replacement);
            changed |= replacement != request;
        }
        return changed ? compacted : requests;
    }

    private ToolExecutionRequest compactRequest(ToolExecutionRequest request, int minSavedChars) {
        if (!ARGUMENT_COMPACT_TOOLS.contains(request.name())) {
            return request;
        }
        JSONObject arguments = parseArguments(request);
        if (arguments == null) {
            return request;
        }
        if ("writeFile".equals(request.name())) {
            String content = arguments.getStr("content");
            if (StrUtil.isEmpty(content) || content.startsWith(WRITE_CONTENT_PLACEHOLDER_PREFIX)) {
                return request;
            }
            arguments.set("content", WRITE_CONTENT_PLACEHOLDER_PREFIX + lineCount(content) + " 行，"
                    + content.length() + " 字符；数据库保留完整内容]");
        } else {
            String oldString = arguments.getStr("oldString");
            String newString = arguments.getStr("newString");
            boolean oldCompacted = oldString == null || oldString.startsWith(EDIT_OLD_PLACEHOLDER_PREFIX);
            boolean newCompacted = newString == null || newString.startsWith(EDIT_NEW_PLACEHOLDER_PREFIX);
            if (oldCompacted && newCompacted) {
                return request;
            }
            if (!oldCompacted && StrUtil.isNotEmpty(oldString)) {
                arguments.set("oldString", EDIT_OLD_PLACEHOLDER_PREFIX + lineCount(oldString) + " 行，"
                        + oldString.length() + " 字符]");
            }
            if (!newCompacted && StrUtil.isNotEmpty(newString)) {
                arguments.set("newString", EDIT_NEW_PLACEHOLDER_PREFIX + lineCount(newString) + " 行，"
                        + newString.length() + " 字符]");
            }
        }
        String compactedArguments = arguments.toString();
        if (request.arguments().length() - compactedArguments.length() < minSavedChars) {
            return request;
        }
        return ToolExecutionRequest.builder()
                .id(request.id())
                .name(request.name())
                .arguments(compactedArguments)
                .build();
    }

    private String summarizeResult(String toolName, String original, ToolExecutionRequest request, int minSavedChars) {
        if (original.startsWith(RESULT_COMPACTED_PREFIX) || isErrorResult(original)) {
            return original;
        }
        String summary = switch (toolName) {
            case "readFile" -> summarizeReadFile(original, request);
            case "listFiles" -> summarizeListFiles(original, request);
            case "searchFiles" -> summarizeSearchFiles(original, request);
            case "searchImages" -> summarizeSearchImages(original, request);
            case "readUrl" -> summarizeReadUrl(original, request);
            default -> "[已执行 " + toolName + "，结果已省略]";
        };
        if (summary == null) {
            return original;
        }
        summary = RESULT_COMPACTED_PREFIX + summary;
        if (original.length() - summary.length() < minSavedChars) {
            return original;
        }
        return summary;
    }

    private String summarizeReadFile(String original, ToolExecutionRequest request) {
        String header = firstLine(original);
        if (header.startsWith("[文件 ")) {
            return truncate(header, 300) + "\n[正文已省略，原结果 " + original.length()
                    + " 字符；数据库保留完整内容]";
        }
        String path = argument(request, "relativeFilePath");
        return "[已读取文件" + (path == null ? "" : " " + path) + "，正文已省略，原结果 "
                + original.length() + " 字符；数据库保留完整内容]";
    }

    private String summarizeListFiles(String original, ToolExecutionRequest request) {
        List<String> preview = new ArrayList<>();
        int count = 0;
        for (String line : original.split("\n")) {
            if (StrUtil.isBlank(line) || line.startsWith("[")) {
                continue;
            }
            count++;
            if (preview.size() < RESULT_PREVIEW_LINES) {
                preview.add(truncate(line, RESULT_PREVIEW_CHARS));
            }
        }
        if (count == 0) {
            return null;
        }
        String dir = argument(request, "relativeDirPath");
        return "[已列出目录" + (dir == null ? "" : " " + dir) + "：共 " + count + " 个路径"
                + (preview.isEmpty() ? "" : "，示例 " + String.join("、", preview)) + "；完整清单已省略]";
    }

    private String summarizeSearchFiles(String original, ToolExecutionRequest request) {
        List<String> preview = new ArrayList<>();
        int count = 0;
        for (String line : original.split("\n")) {
            if (StrUtil.isBlank(line) || line.startsWith("[")) {
                continue;
            }
            count++;
            if (preview.size() < RESULT_PREVIEW_LINES) {
                preview.add(truncate(line, RESULT_PREVIEW_CHARS));
            }
        }
        if (count == 0) {
            return null;
        }
        String pattern = truncate(StrUtil.nullToEmpty(argument(request, "pattern")), 80);
        return "[已搜索文件内容 pattern=" + pattern + "：结果 " + count + " 行"
                + (preview.isEmpty() ? "" : "，示例 " + String.join("、", preview)) + "；完整结果已省略]";
    }

    private String summarizeSearchImages(String original, ToolExecutionRequest request) {
        JSONArray items;
        try {
            items = JSONUtil.parseArray(original);
        } catch (Exception e) {
            return null;
        }
        if (items.isEmpty()) {
            return null;
        }
        List<String> preview = new ArrayList<>();
        for (int i = 0; i < Math.min(3, items.size()); i++) {
            JSONObject item = items.getJSONObject(i);
            preview.add(truncate(StrUtil.nullToEmpty(item.getStr("title")), 60)
                    + " " + truncate(StrUtil.nullToEmpty(item.getStr("url")), 140));
        }
        String query = truncate(StrUtil.nullToEmpty(argument(request, "query")), 80);
        return "[已搜索图片 query=" + query + "：共 " + items.size() + " 条，示例 "
                + String.join("；", preview) + "；完整结果已省略]";
    }

    private String summarizeReadUrl(String original, ToolExecutionRequest request) {
        String title = firstLine(original);
        if (title.startsWith("标题：")) {
            title = title.substring("标题：".length());
        } else {
            title = "";
        }
        String url = StrUtil.nullToEmpty(argument(request, "url"));
        return "[已阅读网页 " + url + (title.isBlank() ? "" : "，标题：" + truncate(title, 200))
                + "；正文已省略，原结果 " + original.length() + " 字符；数据库保留完整内容]";
    }

    private boolean isErrorResult(String text) {
        String firstLine = firstLine(text);
        return firstLine.startsWith("错误")
                || firstLine.startsWith("没有命中")
                || firstLine.contains("搜索失败")
                || firstLine.contains("调用次数达到上限");
    }

    private JSONObject parseArguments(ToolExecutionRequest request) {
        if (StrUtil.isBlank(request.arguments())) {
            return null;
        }
        try {
            return JSONUtil.parseObj(request.arguments());
        } catch (Exception e) {
            return null;
        }
    }

    private String argument(ToolExecutionRequest request, String name) {
        if (request == null) {
            return null;
        }
        JSONObject arguments = parseArguments(request);
        return arguments == null ? null : arguments.getStr(name);
    }

    private String firstLine(String text) {
        int newline = text.indexOf('\n');
        return newline < 0 ? text : text.substring(0, newline);
    }

    private String truncate(String text, int maxChars) {
        if (text == null || text.length() <= maxChars) {
            return StrUtil.nullToEmpty(text);
        }
        return text.substring(0, maxChars) + "…";
    }

    private int lineCount(String text) {
        int lines = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                lines++;
            }
        }
        return lines;
    }

    private record CompactionResult(List<ChatMessage> messages, int changedCount) {
    }
}
