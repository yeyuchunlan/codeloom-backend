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

import java.io.File;
import java.nio.file.Path;
import java.util.List;

/**
 * 文件列表工具（目录按名称剪枝，遍历由共享扫描器实现）。
 */
@Slf4j
@Component
public class ListFilesTool extends BaseTool {

    /**
     * 单次返回的最大文件条数
     */
    private static final int MAX_ENTRIES = 200;

    @Tool("递归列出指定目录下所有文件的相对路径，每行一个；不知道文件在哪时用本工具，知道关键词找内容用 searchFiles")
    public String listFiles(
            @P("目录的相对路径，为空则列出整个项目结构")
            String relativeDirPath,
            @ToolMemoryId String memoryId
    ) {
        try {
            Path path = AppProjectContext.fromMemoryId(memoryId)
                    .resolvePath(relativeDirPath == null ? "" : relativeDirPath);
            File targetDir = path.toFile();
            if (!targetDir.exists() || !targetDir.isDirectory()) {
                return "错误：目录不存在或不是目录 - " + relativeDirPath;
            }
            List<Path> files = ProjectFileScanner.listFiles(path);
            StringBuilder structure = new StringBuilder("项目文件列表:\n");
            int count = Math.min(files.size(), MAX_ENTRIES);
            for (int i = 0; i < count; i++) {
                structure.append(path.relativize(files.get(i)).toString().replace('\\', '/')).append('\n');
            }
            if (files.size() > MAX_ENTRIES) {
                structure.append("[共 ").append(files.size()).append(" 个文件，仅显示前 ").append(MAX_ENTRIES)
                        .append(" 个；请缩小目录范围，或用 searchFiles 按内容定位]");
            }
            return structure.toString();
        } catch (Exception e) {
            String errorMessage = "读取目录结构失败: " + relativeDirPath + ", 错误: " + e.getMessage();
            log.error(errorMessage, e);
            return errorMessage;
        }
    }

    @Override
    public String getToolName() {
        return "listFiles";
    }

    @Override
    public String getDisplayName() {
        return "列出文件";
    }

    @Override
    public String generateToolExecutedResult(JSONObject arguments) {
        String relativeDirPath = arguments.getStr("relativeDirPath");
        if (StrUtil.isEmpty(relativeDirPath)) {
            relativeDirPath = "根目录";
        }
        return String.format("[工具调用] %s %s", getDisplayName(), relativeDirPath);
    }
}