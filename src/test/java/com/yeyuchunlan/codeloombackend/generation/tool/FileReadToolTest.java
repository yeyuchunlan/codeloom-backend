package com.yeyuchunlan.codeloombackend.generation.tool;

import cn.hutool.core.io.FileUtil;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.generation.project.AppProjectContext;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FileReadToolTest {

    private static final long APP_ID = 810003L;

    private final FileReadTool tool = new FileReadTool();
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
    void sliceByLines_空内容_返回空文件提示() {
        assertThat(FileReadTool.sliceByLines("f.txt", "", null, null)).isEqualTo("[文件 f.txt 为空]");
    }

    @Test
    void sliceByLines_默认返回带行号内容与总行数头() {
        String result = FileReadTool.sliceByLines("f.txt", "a\nb\n", null, null);

        assertThat(result).isEqualTo("[文件 f.txt，共 2 行，本次 1-2 行]\n1: a\n2: b\n");
    }

    @Test
    void sliceByLines_CRLF行尾被去掉() {
        String result = FileReadTool.sliceByLines("f.txt", "a\r\nb\r\n", null, null);

        assertThat(result).contains("1: a\n").contains("2: b\n").doesNotContain("\r");
    }

    @Test
    void sliceByLines_offset与limit切片并提示继续读取() {
        String content = "a\nb\nc\nd\ne\n";

        String result = FileReadTool.sliceByLines("f.txt", content, 2, 2);

        assertThat(result).startsWith("[文件 f.txt，共 5 行，本次 2-3 行]\n")
                .contains("2: b\n")
                .contains("3: c\n")
                .endsWith("\n[未读完，继续读取请传 offset=4]");
        assertThat(result).doesNotContain("1: a");
    }

    @Test
    void sliceByLines_offset超出范围_返回提示() {
        String result = FileReadTool.sliceByLines("f.txt", "a\nb\n", 5, 10);

        assertThat(result).isEqualTo("[文件 f.txt 共 2 行，offset=5 超出范围]");
    }

    @Test
    void sliceByLines_limit超过400_按400截断() {
        String content = lines(450);

        String result = FileReadTool.sliceByLines("f.txt", content, null, 999);

        assertThat(result).startsWith("[文件 f.txt，共 450 行，本次 1-400 行]\n");
        assertThat(result).endsWith("\n[未读完，继续读取请传 offset=401]");
    }

    @Test
    void sliceByLines_limit非正_使用默认200行() {
        String result = FileReadTool.sliceByLines("f.txt", lines(250), null, 0);

        assertThat(result).startsWith("[文件 f.txt，共 250 行，本次 1-200 行]\n");
        assertThat(result).endsWith("offset=201]");
    }

    @Test
    void sliceByLines_offset非正_从第一行开始() {
        String result = FileReadTool.sliceByLines("f.txt", "a\nb\n", 0, 1);

        assertThat(result).startsWith("[文件 f.txt，共 2 行，本次 1-1 行]\n1: a\n");
    }

    @Test
    void sliceByLines_单行超过字符上限_硬截断并提示() {
        String result = FileReadTool.sliceByLines("big.min.js", "x".repeat(20000), null, null);

        assertThat(result).contains("已截断该行")
                .contains("共 1 行，第 1 行超过 16000 字符")
                .contains("该文件可能是压缩或构建产物");
        assertThat(result.length()).isLessThan(16500);
    }

    @Test
    void sliceByLines_多行累计超过字符上限_停在行边界并提示继续() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            sb.append("x".repeat(200)).append('\n');
        }

        String result = FileReadTool.sliceByLines("many.txt", sb.toString(), null, null);

        assertThat(result).contains("未读完，继续读取请传 offset=");
        assertThat(result).doesNotContain("已截断该行");
        String body = result.substring(result.indexOf('\n') + 1);
        for (String line : body.split("\n")) {
            if (line.isEmpty() || line.startsWith("[")) {
                continue;
            }
            assertThat(line).matches("\\d+: x{200}");
        }
    }

    @Test
    void readFile_正常读取_返回带行号内容() throws IOException {
        Files.writeString(root.resolve("f.txt"), "a\nb\n");

        String result = tool.readFile("f.txt", null, null, context.memoryId());

        assertThat(result).startsWith("[文件 f.txt，共 2 行，本次 1-2 行]\n")
                .contains("1: a\n2: b\n");
    }

    @Test
    void readFile_文件不存在_返回错误() {
        String result = tool.readFile("missing.txt", null, null, context.memoryId());

        assertThat(result).isEqualTo("错误：文件不存在或不是文件 - missing.txt");
    }

    @Test
    void readFile_路径是目录_返回错误() throws IOException {
        Files.createDirectories(root.resolve("sub"));

        String result = tool.readFile("sub", null, null, context.memoryId());

        assertThat(result).isEqualTo("错误：文件不存在或不是文件 - sub");
    }

    @Test
    void readFile_二进制文件_拒绝读取() throws IOException {
        Files.write(root.resolve("bin.dat"), new byte[]{1, 2, 0, 3});

        String result = tool.readFile("bin.dat", null, null, context.memoryId());

        assertThat(result).isEqualTo("错误：文件包含二进制内容，未读取 - bin.dat");
    }

    @Test
    void readFile_超过20MB_拒绝读取() throws IOException {
        Path big = root.resolve("big.bin");
        try (RandomAccessFile raf = new RandomAccessFile(big.toFile(), "rw")) {
            raf.setLength(20L * 1024 * 1024 + 1);
        }

        String result = tool.readFile("big.bin", null, null, context.memoryId());

        assertThat(result).contains("错误：文件过大").contains("未读取").contains("请只读取项目源码文件");
    }

    @Test
    void readFile_路径穿越_返回失败信息() {
        String result = tool.readFile("../outside.txt", null, null, context.memoryId());

        assertThat(result).contains("读取文件失败: ../outside.txt").contains("只允许操作当前项目内的相对路径");
    }

    @Test
    void generateToolExecutedResult_包含显示名与路径() {
        String result = tool.generateToolExecutedResult(JSONUtil.createObj().set("relativeFilePath", "src/A.vue"));

        assertThat(result).isEqualTo("[工具调用] 读取文件 src/A.vue");
    }

    @Test
    void 工具名称与显示名() {
        assertThat(tool.getToolName()).isEqualTo("readFile");
        assertThat(tool.getDisplayName()).isEqualTo("读取文件");
    }

    private static String lines(int count) {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= count; i++) {
            sb.append("line").append(i).append('\n');
        }
        return sb.toString();
    }
}
