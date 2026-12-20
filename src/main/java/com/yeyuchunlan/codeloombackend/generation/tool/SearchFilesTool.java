package com.yeyuchunlan.codeloombackend.generation.tool;

import com.yeyuchunlan.codeloombackend.generation.project.AppProjectContext;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import com.yeyuchunlan.codeloombackend.utils.ProjectFileScanner;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * 文件内容搜索工具（grep）：按正则在项目文本文件中逐行匹配，返回 路径:行号: 内容。
 */
@Slf4j
@Component
public class SearchFilesTool extends BaseTool {

    /**
     * 单次最多搜索的文件数
     */
    private static final int MAX_FILES = 200;

    /**
     * 超过此大小的文件跳过（可能是依赖或构建产物）
     */
    private static final long MAX_FILE_BYTES = 1024 * 1024;

    /**
     * 返回内容的最大字符数
     */
    private static final int MAX_RESULT_CHARS = 4000;

    /**
     * 默认最大命中条数
     */
    private static final int DEFAULT_MAX_RESULTS = 30;

    @Tool("按正则在项目文件中搜索内容，返回 路径:行号: 内容；找文件位置用 listFiles，读完整文件用 readFile")
    public String searchFiles(
            @P("Java 正则表达式，例如：fetchData|handleSubmit；注意转义")
            String pattern,
            @P(value = "搜索范围：目录或文件的相对路径，为空则搜整个项目", required = false)
            String path,
            @P(value = "文件名 glob 过滤，例如：*.vue、*.js", required = false)
            String filePattern,
            @P(value = "每个命中附带的上下文行数，0 到 2，默认 0", required = false)
            Integer contextLines,
            @P(value = "最大命中条数，默认 30", required = false)
            Integer maxResults,
            @ToolMemoryId String memoryId
    ) {
        if (StrUtil.isBlank(pattern)) {
            return "错误：pattern 不能为空";
        }
        Pattern regex;
        try {
            regex = Pattern.compile(pattern);
        } catch (PatternSyntaxException e) {
            return "错误：正则表达式不合法 - " + e.getDescription() + "。请修正后重试（字面量中的 . ( ) [ ] { } * + ? ^ $ | \\ 需转义）";
        }
        PathMatcher nameMatcher = null;
        if (StrUtil.isNotBlank(filePattern)) {
            try {
                nameMatcher = FileSystems.getDefault().getPathMatcher("glob:" + filePattern);
            } catch (Exception e) {
                return "错误：filePattern 不合法 - " + filePattern + "，请使用 glob 语法（如 *.vue）";
            }
        }
        int context = contextLines == null ? 0 : Math.max(0, Math.min(contextLines, 2));
        int maxHits = maxResults == null || maxResults < 1 ? DEFAULT_MAX_RESULTS : maxResults;
        try {
            AppProjectContext project = AppProjectContext.fromMemoryId(memoryId);
            Path root = project.resolvePath(StrUtil.isBlank(path) ? "" : path);
            if (!Files.exists(root)) {
                return "错误：路径不存在 - " + path;
            }
            List<Path> files = Files.isRegularFile(root)
                    ? List.of(root)
                    : ProjectFileScanner.listFiles(root);
            StringBuilder out = new StringBuilder();
            int hits = 0;
            int searched = 0;
            boolean truncated = false;
            for (Path file : files) {
                if (searched >= MAX_FILES) {
                    truncated = true;
                    break;
                }
                if (nameMatcher != null && !nameMatcher.matches(file.getFileName())) {
                    continue;
                }
                if (!Files.isRegularFile(file) || Files.size(file) > MAX_FILE_BYTES) {
                    continue;
                }
                String content = Files.readString(file);
                if (content.indexOf('\0') >= 0) {
                    continue;
                }
                searched++;
                String relPath = project.projectRoot().relativize(file).toString().replace('\\', '/');
                String[] lines = content.split("\n", -1);
                int lastPrinted = -1;
                for (int i = 0; i < lines.length; i++) {
                    if (!regex.matcher(lines[i]).find()) {
                        continue;
                    }
                    hits++;
                    int from = Math.max(lastPrinted + 1, i - context);
                    int to = Math.min(lines.length - 1, i + context);
                    for (int j = from; j <= to; j++) {
                        String line = relPath + ":" + (j + 1) + (j == i ? ": " : "- ") + stripCr(lines[j]) + "\n";
                        if (out.length() + line.length() > MAX_RESULT_CHARS) {
                            truncated = true;
                            break;
                        }
                        out.append(line);
                    }
                    lastPrinted = to;
                    if (hits >= maxHits || truncated) {
                        break;
                    }
                }
                if (hits >= maxHits || truncated) {
                    break;
                }
            }
            if (hits == 0) {
                return "没有命中。请检查正则是否正确转义、关键词是否存在；可放宽 pattern、去掉 filePattern 或扩大 path 范围后重试";
            }
            if (truncated) {
                out.append("[结果已截断（命中 ").append(hits).append(" 条或超出长度上限），请缩小 path 范围或细化 pattern]");
            }
            return out.toString();
        } catch (Exception e) {
            String errorMessage = "搜索文件内容失败: " + e.getMessage();
            log.error(errorMessage, e);
            return errorMessage;
        }
    }

    private String stripCr(String line) {
        return line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
    }

    @Override
    public String getToolName() {
        return "searchFiles";
    }

    @Override
    public String getDisplayName() {
        return "搜索文件内容";
    }

    @Override
    public String generateToolExecutedResult(JSONObject arguments) {
        return String.format("[工具调用] %s %s", getDisplayName(), arguments.getStr("pattern"));
    }
}