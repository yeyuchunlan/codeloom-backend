package com.yeyuchunlan.codeloombackend.generation.tool;

import com.yeyuchunlan.codeloombackend.generation.project.AppProjectContext;

import cn.hutool.json.JSONObject;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 文件读取工具
 * 支持 AI 通过工具调用的方式读取文件内容。
 */
@Slf4j
@Component
public class FileReadTool extends BaseTool {

    /**
     * 未指定 limit 时单次返回的最大行数
     */
    private static final int DEFAULT_LINE_LIMIT = 200;

    /**
     * 单次返回的最大行数上限
     */
    private static final int MAX_LINE_LIMIT = 400;

    /**
     * 单次返回的最大字符数。行数上限挡不住二进制或压缩产物（几乎无换行符），故再加字符维度。
     */
    private static final int MAX_RESULT_CHARS = 16000;

    /**
     * 超过此大小的文件直接拒绝读取，避免把依赖或构建产物加载进内存。
     */
    private static final long MAX_FILE_BYTES = 20L * 1024 * 1024;

    @Tool("读取指定路径的文件内容，返回带行号的文本（行号前缀仅供定位，不属于文件内容）；默认返回 200 行，超长文件按返回提示用 offset 继续读取后续行")
    public String readFile(
            @P("文件的相对路径")
            String relativeFilePath,
            @P(value = "起始行号，从 1 开始；不传则从头读", required = false)
            Integer offset,
            @P(value = "本次最多读取的行数，最大 400；不传默认 200", required = false)
            Integer limit,
            @ToolMemoryId String memoryId
    ) {
        try {
            Path path = AppProjectContext.fromMemoryId(memoryId).resolvePath(relativeFilePath);
            if (!Files.exists(path) || !Files.isRegularFile(path)) {
                return "错误：文件不存在或不是文件 - " + relativeFilePath;
            }
            long size = Files.size(path);
            if (size > MAX_FILE_BYTES) {
                return "错误：文件过大（" + size + " 字节），可能是依赖或构建产物，未读取。请只读取项目源码文件。";
            }
            String content = Files.readString(path);
            if (content.indexOf('\0') >= 0) {
                return "错误：文件包含二进制内容，未读取 - " + relativeFilePath;
            }
            return sliceByLines(relativeFilePath, content, offset, limit);
        } catch (Exception e) {
            String errorMessage = "读取文件失败: " + relativeFilePath + ", 错误: " + e.getMessage();
            log.error(errorMessage, e);
            return errorMessage;
        }
    }

    /**
     * 按行切片并加行号；行号前缀不属于文件内容，editFile 的 oldString 不得携带。
     * 字符超限时优先停在行边界；仅当单行本身超限才硬截断该行。
     */
    static String sliceByLines(String filePath, String content, Integer offset, Integer limit) {
        if (content.isEmpty()) {
            return "[文件 " + filePath + " 为空]";
        }
        // 在每个换行符之后切分，行尾的 \n 或 \r\n 保留在各自行内
        String[] lines = content.split("(?<=\n)", -1);
        int total = lines.length;
        if (lines[total - 1].isEmpty()) {
            total--;
        }
        if (total == 0) {
            return "[文件 " + filePath + " 为空]";
        }
        int from = offset == null || offset < 1 ? 1 : offset;
        if (from > total) {
            return "[文件 " + filePath + " 共 " + total + " 行，offset=" + from + " 超出范围]";
        }
        int max = limit == null || limit < 1 ? DEFAULT_LINE_LIMIT : Math.min(limit, MAX_LINE_LIMIT);
        int lineEnd = Math.min(from + max - 1, total);

        StringBuilder body = new StringBuilder();
        int end = from - 1;
        for (int i = from - 1; i < lineEnd; i++) {
            String line = stripLineEnding(lines[i]);
            String numbered = (i + 1) + ": " + line + "\n";
            if (body.length() + numbered.length() > MAX_RESULT_CHARS) {
                if (body.length() == 0) {
                    body.append(numbered, 0, MAX_RESULT_CHARS);
                    end = i + 1;
                    body.append("\n[文件 ").append(filePath).append(" 共 ").append(total).append(" 行，第 ").append(from)
                            .append(" 行超过 ").append(MAX_RESULT_CHARS)
                            .append(" 字符，已截断该行。该文件可能是压缩或构建产物，不建议继续读取]");
                    return body.toString();
                }
                break;
            }
            body.append(numbered);
            end = i + 1;
        }
        String header = "[文件 " + filePath + "，共 " + total + " 行，本次 " + from + "-" + end + " 行]\n";
        if (end < total) {
            return header + body + "\n[未读完，继续读取请传 offset=" + (end + 1) + "]";
        }
        return header + body;
    }

    private static String stripLineEnding(String line) {
        if (line.endsWith("\r\n")) {
            return line.substring(0, line.length() - 2);
        }
        if (line.endsWith("\n")) {
            return line.substring(0, line.length() - 1);
        }
        return line;
    }

    @Override
    public String getToolName() {
        return "readFile";
    }

    @Override
    public String getDisplayName() {
        return "读取文件";
    }

    @Override
    public String generateToolExecutedResult(JSONObject arguments) {
        String relativeFilePath = arguments.getStr("relativeFilePath");
        return String.format("[工具调用] %s %s", getDisplayName(), relativeFilePath);
    }
}