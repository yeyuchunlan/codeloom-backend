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
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * 文件编辑工具
 * 精确匹配替换文件片段：默认要求 oldString 全文件唯一，多处命中须显式 replaceAll。
 */
@Slf4j
@Component
public class EditFileTool extends BaseTool {

    @Tool("精确替换文件中的一段内容；oldString 必须与文件原文完全一致（不含 readFile 返回的行号前缀）。局部修改用本工具，整文件重写用 writeFile")
    public String editFile(
            @P("文件的相对路径")
            String relativeFilePath,
            @P("要替换的旧内容，必须与文件原文逐字符一致，包含足够上下文使其全文件唯一")
            String oldString,
            @P("替换后的新内容")
            String newString,
            @P(value = "oldString 多处命中时是否全部替换，默认 false；false 时多处命中会报错", required = false)
            Boolean replaceAll,
            @ToolMemoryId String memoryId
    ) {
        AppProjectContext context = AppProjectContext.fromMemoryId(memoryId);
        if (oldString == null || oldString.isEmpty()) {
            return "错误：oldString 不能为空；新增内容请把插入点原文作为 oldString，或改用 writeFile";
        }
        if (!context.allowsWrite(relativeFilePath)) {
            return "错误：当前应用类型不允许修改该文件 - " + relativeFilePath
                    + "（只允许：" + context.allowedWriteFiles() + "）";
        }
        try {
            Path path = context.resolvePath(relativeFilePath);
            if (!Files.exists(path) || !Files.isRegularFile(path)) {
                return "错误：文件不存在或不是文件 - " + relativeFilePath;
            }
            String originalContent = Files.readString(path);
            List<Integer> hitLines = matchLines(originalContent, oldString);
            if (hitLines.isEmpty()) {
                return "错误：文件中未找到与 oldString 完全一致的内容，文件未修改。请先调用 readFile 核对原文（注意空格、换行与缩进），不要带行号前缀 - " + relativeFilePath;
            }
            boolean all = Boolean.TRUE.equals(replaceAll);
            if (hitLines.size() > 1 && !all) {
                return "错误：oldString 命中 " + hitLines.size() + " 处（行号 " + joinLines(hitLines)
                        + "），未修改。请补充上下文使其唯一，或传 replaceAll=true 全部替换 - " + relativeFilePath;
            }
            String modifiedContent = all
                    ? originalContent.replace(oldString, newString)
                    : replaceFirst(originalContent, oldString, newString);
            if (originalContent.equals(modifiedContent)) {
                return "信息：替换后文件内容未发生变化 - " + relativeFilePath;
            }
            Files.writeString(path, modifiedContent, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            log.info("成功修改文件: {}，替换 {} 处", path.toAbsolutePath(), all ? hitLines.size() : 1);
            return "文件修改成功: " + relativeFilePath + "（替换 " + (all ? hitLines.size() : 1) + " 处）";
        } catch (Exception e) {
            String errorMessage = "修改文件失败: " + relativeFilePath + ", 错误: " + e.getMessage();
            log.error(errorMessage, e);
            return errorMessage;
        }
    }

    /**
     * oldString 每次命中的起始行号（从 1 开始）；跨行片段记首行
     */
    private List<Integer> matchLines(String content, String oldString) {
        List<Integer> lines = new ArrayList<>();
        int index = content.indexOf(oldString);
        while (index >= 0) {
            lines.add(1 + (int) content.substring(0, index).chars().filter(c -> c == '\n').count());
            index = content.indexOf(oldString, index + oldString.length());
        }
        return lines;
    }

    private String joinLines(List<Integer> lines) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(lines.get(i));
        }
        return sb.toString();
    }

    private String replaceFirst(String content, String oldString, String newString) {
        int index = content.indexOf(oldString);
        return content.substring(0, index) + newString + content.substring(index + oldString.length());
    }

    @Override
    public String getToolName() {
        return "editFile";
    }

    @Override
    public String getDisplayName() {
        return "编辑文件";
    }

    @Override
    public String generateToolExecutedResult(JSONObject arguments) {
        return String.format("[工具调用] %s %s", getDisplayName(), arguments.getStr("relativeFilePath"));
    }
}