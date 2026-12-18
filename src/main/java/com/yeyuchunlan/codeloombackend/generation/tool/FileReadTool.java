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
 * 支持 AI 通过工具调用的方式读取文件内容
 */
@Slf4j
@Component
public class FileReadTool extends BaseTool {

    /**
     * 未指定 limit 时单次返回的最大行数。实测源码最多 1160 行，留足余量，仅作兜底。
     */
    private static final int DEFAULT_LINE_LIMIT = 10000;

    /**
     * 单次返回的最大字符数。行数上限挡不住二进制或压缩产物（几乎无换行符），故再加字符维度。
     * 实测最大源码约 35000 字符；取值刻意低于 tool-result-max-chars，避免落库时二次截断。
     */
    private static final int MAX_RESULT_CHARS = 120000;

    /**
     * 超过此大小的文件直接拒绝读取，避免把依赖或构建产物加载进内存。
     * 实测最大源码 38KB，此值仅作兜底；二进制另有嗅探拦截。
     */
    private static final long MAX_FILE_BYTES = 20L * 1024 * 1024;

    @Tool("读取指定路径的文件内容；超长文件按返回提示用 offset 继续读取后续行")
    public String readFile(
            @P("文件的相对路径")
            String relativeFilePath,
            @P(value = "起始行号，从 1 开始；不传则从头读", required = false)
            Integer offset,
            @P(value = "本次最多读取的行数；不传则用默认上限", required = false)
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
            return sliceByLines(content, offset, limit);
        } catch (Exception e) {
            String errorMessage = "读取文件失败: " + relativeFilePath + ", 错误: " + e.getMessage();
            log.error(errorMessage, e);
            return errorMessage;
        }
    }

    /**
     * 按行切片，保留原始换行符，避免 modifyFile 的精确匹配因换行归一化而失配。
     * 字符超限时优先停在行边界；仅当单行本身超限才硬截断该行。
     */
    static String sliceByLines(String content, Integer offset, Integer limit) {
        if (content.isEmpty()) {
            return "";
        }
        // 在每个换行符之后切分，行尾的 \n 或 \r\n 保留在各自行内
        String[] lines = content.split("(?<=\n)", -1);
        int total = lines.length;
        if (lines[total - 1].isEmpty()) {
            total--;
        }
        if (total == 0) {
            return "";
        }
        int from = offset == null || offset < 1 ? 1 : offset;
        if (from > total) {
            return "[文件共 " + total + " 行，offset=" + from + " 超出范围]";
        }
        int max = limit == null || limit < 1 ? DEFAULT_LINE_LIMIT : limit;
        int lineEnd = Math.min(from + max - 1, total);

        StringBuilder body = new StringBuilder();
        int end = from - 1;
        for (int i = from - 1; i < lineEnd; i++) {
            String line = lines[i];
            if (body.length() + line.length() > MAX_RESULT_CHARS) {
                if (body.length() == 0) {
                    body.append(line, 0, MAX_RESULT_CHARS);
                    return body + "\n\n[文件共 " + total + " 行，第 " + from + " 行超过 " + MAX_RESULT_CHARS
                            + " 字符，已截断该行。该文件可能是压缩或构建产物，不建议继续读取]";
                }
                break;
            }
            body.append(line);
            end = i + 1;
        }
        if (end < total) {
            body.append("\n\n[文件共 ").append(total).append(" 行，本次显示第 ").append(from).append('-').append(end)
                    .append(" 行。如需后续内容，调用 readFile 并传 offset=").append(end + 1).append(']');
        }
        return body.toString();
    }

    // 核心方法不变，此处省略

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

