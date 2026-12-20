package com.yeyuchunlan.codeloombackend.generation.tool;

import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ToolManagerTest {

    private ToolManager toolManager;
    private Map<String, BaseTool> toolsByName;

    @BeforeEach
    void setUp() {
        toolManager = new ToolManager();
        String[] names = {
                "readFile", "writeFile", "editFile", "searchImages", "searchWeb", "readUrl",
                "listFiles", "searchFiles", "deleteFile"
        };
        BaseTool[] tools = new BaseTool[names.length];
        for (int i = 0; i < names.length; i++) {
            BaseTool tool = mock(BaseTool.class);
            when(tool.getToolName()).thenReturn(names[i]);
            when(tool.getDisplayName()).thenReturn("显示-" + names[i]);
            tools[i] = tool;
        }
        toolsByName = Arrays.stream(tools).collect(java.util.stream.Collectors.toMap(BaseTool::getToolName, t -> t));
        ReflectionTestUtils.setField(toolManager, "tools", tools);
        toolManager.initTools();
    }

    @Test
    void getTool_按名称返回已注册工具_未知名称返回null() {
        assertThat(toolManager.getTool("readFile")).isSameAs(toolsByName.get("readFile"));
        assertThat(toolManager.getTool("writeFile")).isSameAs(toolsByName.get("writeFile"));
        assertThat(toolManager.getTool("notExist")).isNull();
        assertThat(toolManager.getTool(null)).isNull();
    }

    @Test
    void getToolsFor_HTML_仅返回通用工具() {
        BaseTool[] tools = toolManager.getToolsFor(CodeGenTypeEnum.HTML);

        assertThat(tools).extracting(BaseTool::getToolName)
                .containsExactlyInAnyOrder("readFile", "writeFile", "editFile", "searchImages", "searchWeb", "readUrl");
    }

    @Test
    void getToolsFor_多文件_仅返回通用工具() {
        BaseTool[] tools = toolManager.getToolsFor(CodeGenTypeEnum.MULTI_FILE);

        assertThat(tools).extracting(BaseTool::getToolName)
                .containsExactlyInAnyOrder("readFile", "writeFile", "editFile", "searchImages", "searchWeb", "readUrl");
    }

    @Test
    void getToolsFor_Vue工程_额外包含列目录搜索内容与删除文件() {
        BaseTool[] tools = toolManager.getToolsFor(CodeGenTypeEnum.VUE_PROJECT);

        assertThat(tools).extracting(BaseTool::getToolName)
                .containsExactlyInAnyOrder(
                        "readFile", "writeFile", "editFile", "searchImages", "searchWeb", "readUrl",
                        "listFiles", "searchFiles", "deleteFile");
    }
}
