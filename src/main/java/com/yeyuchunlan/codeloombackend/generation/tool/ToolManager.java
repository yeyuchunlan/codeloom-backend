package com.yeyuchunlan.codeloombackend.generation.tool;

import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * 工具管理器
 * 统一管理所有工具，提供根据名称获取工具的功能。
 */
@Slf4j
@Component
public class ToolManager {

    /**
     * 通用工具：所有生成类型注入
     */
    private static final Set<String> COMMON_TOOLS = Set.of(
            "readFile", "writeFile", "editFile", "searchImages", "searchWeb", "readUrl");

    /**
     * Vue 专属工具：HTML/MULTI 可写文件固定，列目录/搜内容/删文件对它们没有实际价值
     */
    private static final Set<String> VUE_TOOLS = Set.of("listFiles", "searchFiles", "deleteFile");

    /**
     * 工具名称到工具实例的映射
     */
    private final Map<String, BaseTool> toolMap = new HashMap<>();

    /**
     * 自动注入所有工具
     */
    @Resource
    private BaseTool[] tools;

    /**
     * 初始化工具映射
     */
    @PostConstruct
    public void initTools() {
        for (BaseTool tool : tools) {
            toolMap.put(tool.getToolName(), tool);
            log.info("注册工具: {} -> {}", tool.getToolName(), tool.getDisplayName());
        }
        log.info("工具管理器初始化完成，共注册 {} 个工具", toolMap.size());
    }

    /**
     * 根据工具名称获取工具实例
     *
     * @param toolName 工具英文名称
     * @return 工具实例
     */
    public BaseTool getTool(String toolName) {
        return toolMap.get(toolName);
    }

    /**
     * 按生成类型获取注入的工具集合：通用 6 个，Vue 另加 listFiles/searchFiles/deleteFile
     */
    public BaseTool[] getToolsFor(CodeGenTypeEnum type) {
        return Arrays.stream(tools)
                .filter(tool -> COMMON_TOOLS.contains(tool.getToolName())
                        || (type == CodeGenTypeEnum.VUE_PROJECT && VUE_TOOLS.contains(tool.getToolName())))
                .toArray(BaseTool[]::new);
    }
}

