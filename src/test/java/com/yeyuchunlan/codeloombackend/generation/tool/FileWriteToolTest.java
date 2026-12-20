package com.yeyuchunlan.codeloombackend.generation.tool;

import cn.hutool.core.io.FileUtil;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.generation.project.AppProjectContext;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileWriteToolTest {

    private static final long APP_ID = 810001L;

    private final FileWriteTool tool = new FileWriteTool();
    private AppProjectContext context;
    private Path root;

    @BeforeEach
    void setUp() throws IOException {
        context = AppProjectContext.of(APP_ID, CodeGenTypeEnum.VUE_PROJECT);
        root = context.projectRoot();
        FileUtil.del(root.toFile());
        Files.createDirectories(root);
    }

    @AfterEach
    void tearDown() {
        FileUtil.del(root.toFile());
    }

    @Test
    void writeFile_新文件_自动创建父目录并写入内容() throws IOException {
        String result = tool.writeFile("src/components/App.vue", "<template></template>", context.memoryId());

        assertThat(result).isEqualTo("文件写入成功: src/components/App.vue");
        assertThat(Files.readString(root.resolve("src/components/App.vue"))).isEqualTo("<template></template>");
    }

    @Test
    void writeFile_覆盖已有文件() throws IOException {
        tool.writeFile("index.html", "old", context.memoryId());

        String result = tool.writeFile("index.html", "new", context.memoryId());

        assertThat(result).isEqualTo("文件写入成功: index.html");
        assertThat(Files.readString(root.resolve("index.html"))).isEqualTo("new");
    }

    @Test
    void writeFile_HTML模式_仅允许写入index_html() throws IOException {
        AppProjectContext htmlContext = AppProjectContext.of(APP_ID, CodeGenTypeEnum.HTML);
        Path htmlRoot = htmlContext.projectRoot();
        try {
            String rejected = tool.writeFile("style.css", "body{}", htmlContext.memoryId());
            assertThat(rejected).startsWith("错误：当前应用类型不允许写入该文件 - style.css")
                    .contains("index.html");
            assertThat(Files.exists(htmlRoot.resolve("style.css"))).isFalse();

            String accepted = tool.writeFile("index.html", "<h1>ok</h1>", htmlContext.memoryId());
            assertThat(accepted).isEqualTo("文件写入成功: index.html");
            assertThat(Files.readString(htmlRoot.resolve("index.html"))).isEqualTo("<h1>ok</h1>");
        } finally {
            FileUtil.del(htmlRoot.toFile());
        }
    }

    @Test
    void writeFile_多文件模式_仅允许三件套() {
        AppProjectContext multiContext = AppProjectContext.of(APP_ID, CodeGenTypeEnum.MULTI_FILE);
        Path multiRoot = multiContext.projectRoot();
        try {
            assertThat(tool.writeFile("app.js", "x", multiContext.memoryId()))
                    .startsWith("错误：当前应用类型不允许写入该文件 - app.js")
                    .contains("index.html、style.css、script.js");
            assertThat(tool.writeFile("script.js", "x", multiContext.memoryId()))
                    .isEqualTo("文件写入成功: script.js");
        } finally {
            FileUtil.del(multiRoot.toFile());
        }
    }

    @Test
    void writeFile_路径穿越_返回失败信息且不写文件() {
        String result = tool.writeFile("../escape.txt", "x", context.memoryId());

        assertThat(result).contains("文件写入失败: ../escape.txt").contains("只允许操作当前项目内的相对路径");
        assertThat(Files.exists(root.getParent().resolve("escape.txt"))).isFalse();
    }

    @Test
    void writeFile_非法memoryId_抛出业务异常() {
        assertThatThrownBy(() -> tool.writeFile("a.txt", "x", "bad-id"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void writeFile_内容为null_返回失败信息() {
        String result = tool.writeFile("a.txt", null, context.memoryId());

        assertThat(result).startsWith("文件写入失败: a.txt");
        assertThat(Files.exists(root.resolve("a.txt"))).isFalse();
    }

    @Test
    void generateToolExecutedResult_包含路径行数与内容预览() {
        String result = tool.generateToolExecutedResult(JSONUtil.createObj()
                .set("relativeFilePath", "a.js")
                .set("content", "line1\nline2"));

        assertThat(result).contains("[工具调用] 写入文件 a.js（2 行）").contains("line1\nline2");
    }

    @Test
    void generateToolExecutedResult_超长内容只预览200字符并加省略号() {
        String content = "a".repeat(250);

        String result = tool.generateToolExecutedResult(JSONUtil.createObj()
                .set("relativeFilePath", "big.js")
                .set("content", content));

        assertThat(result).contains("（1 行）").contains("a".repeat(200) + "…");
        assertThat(result).doesNotContain("a".repeat(201));
    }

    @Test
    void generateToolExecutedResult_内容为空_显示0行() {
        String result = tool.generateToolExecutedResult(JSONUtil.createObj()
                .set("relativeFilePath", "empty.js")
                .set("content", ""));

        assertThat(result).contains("写入文件 empty.js（0 行）");
    }
}
