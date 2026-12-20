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

/**
 * 文件写入工具
 * 支持 AI 通过工具调用的方式写入文件
 */
@Slf4j
@Component
public class FileWriteTool  extends  BaseTool{

    @Tool("创建新文件，或用 content 完整覆盖已有文件（整写）；局部修改不要使用本工具，改用 editFile")
    public String writeFile(
            @P("文件的相对路径")
            String relativeFilePath,
            @P("要写入文件的内容")
            String content,
            @ToolMemoryId String memoryId
    ) {
        AppProjectContext context = AppProjectContext.fromMemoryId(memoryId);
        if (!context.allowsWrite(relativeFilePath)) {
            return "错误：当前应用类型不允许写入该文件 - " + relativeFilePath
                    + "（只允许：" + context.allowedWriteFiles() + "）";
        }
        try {
            Path path = context.resolvePath(relativeFilePath);
            // 创建父目录（如果不存在）
            Path parentDir = path.getParent();
            if (parentDir != null) {
                Files.createDirectories(parentDir);
            }
            // 写入文件内容
            Files.write(path, content.getBytes(),
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING);
            log.info("成功写入文件: {}", path.toAbsolutePath());
            // 注意要返回相对路径，不能让 AI 把文件绝对路径返回给用户
            return "文件写入成功: " + relativeFilePath;
        } catch (Exception e) {
            String errorMessage = "文件写入失败: " + relativeFilePath + ", 错误: " + e.getMessage();
            log.error(errorMessage, e);
            return errorMessage;
        }
    }


    @Override
    public String getToolName() {
        return "writeFile";
    }

    @Override
    public String getDisplayName() {
        return "写入文件";
    }

    @Override
    public String generateToolExecutedResult(JSONObject arguments) {
        String relativeFilePath = arguments.getStr("relativeFilePath");
        String content = arguments.getStr("content");
        int lines = content == null || content.isEmpty() ? 0 : content.split("\n", -1).length;
        String preview = content == null ? "" : content.substring(0, Math.min(content.length(), 200));
        return String.format("[工具调用] %s %s（%d 行）\n%s%s", getDisplayName(), relativeFilePath, lines,
                preview, content != null && content.length() > 200 ? "…" : "");
    }
}



