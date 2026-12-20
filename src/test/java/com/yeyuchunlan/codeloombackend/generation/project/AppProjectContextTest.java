package com.yeyuchunlan.codeloombackend.generation.project;

import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AppProjectContextTest {

    @Test
    void 创建上下文_非法参数_抛出业务异常() {
        assertThatThrownBy(() -> AppProjectContext.of(0, CodeGenTypeEnum.HTML))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.SYSTEM_ERROR.getCode());
        assertThatThrownBy(() -> AppProjectContext.of(-1, CodeGenTypeEnum.HTML))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> AppProjectContext.of(1, null))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void fromMemoryId_合法值_解析出类型与appId() {
        AppProjectContext context = AppProjectContext.fromMemoryId("vue_project:42");

        assertThat(context.appId()).isEqualTo(42);
        assertThat(context.memoryId()).isEqualTo("vue_project:42");
        assertThat(context.projectRoot().getFileName().toString()).isEqualTo("vue_project_42");
    }

    @Test
    void fromMemoryId_非法值_抛出业务异常() {
        String[] invalidValues = {null, "", "html", "html:abc", "unknown:1", "html:1:2", "html:-1"};
        for (String value : invalidValues) {
            assertThatThrownBy(() -> AppProjectContext.fromMemoryId(value))
                    .as("memoryId=%s", value)
                    .isInstanceOf(BusinessException.class)
                    .extracting("code").isEqualTo(ErrorCode.SYSTEM_ERROR.getCode());
        }
    }

    @Test
    void memoryId_格式为类型冒号appId() {
        assertThat(AppProjectContext.of(7, CodeGenTypeEnum.HTML).memoryId()).isEqualTo("html:7");
        assertThat(AppProjectContext.of(8, CodeGenTypeEnum.MULTI_FILE).memoryId()).isEqualTo("multi_file:8");
        assertThat(AppProjectContext.of(9, CodeGenTypeEnum.VUE_PROJECT).memoryId()).isEqualTo("vue_project:9");
    }

    @Test
    void resolvePath_空或空白_返回项目根目录() {
        AppProjectContext context = AppProjectContext.of(5, CodeGenTypeEnum.HTML);
        Path root = context.projectRoot().toAbsolutePath().normalize();

        assertThat(context.resolvePath(null)).isEqualTo(root);
        assertThat(context.resolvePath("")).isEqualTo(root);
        assertThat(context.resolvePath("   ")).isEqualTo(root);
    }

    @Test
    void resolvePath_相对路径_解析到根目录下并规范化() {
        AppProjectContext context = AppProjectContext.of(5, CodeGenTypeEnum.VUE_PROJECT);
        Path root = context.projectRoot().toAbsolutePath().normalize();

        assertThat(context.resolvePath("./src/../index.html")).isEqualTo(root.resolve("index.html"));
        assertThat(context.resolvePath("src/App.vue")).isEqualTo(root.resolve("src").resolve("App.vue"));
    }

    @Test
    void resolvePath_绝对路径_被拒绝() {
        AppProjectContext context = AppProjectContext.of(5, CodeGenTypeEnum.VUE_PROJECT);

        assertThatThrownBy(() -> context.resolvePath("C:\\Windows\\system32"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("相对路径");
    }

    @Test
    void resolvePath_路径穿越_被拒绝() {
        AppProjectContext context = AppProjectContext.of(5, CodeGenTypeEnum.VUE_PROJECT);

        assertThatThrownBy(() -> context.resolvePath("../secret.txt"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> context.resolvePath("a/../../b.txt"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void allowsWrite_HTML_仅允许index点html() {
        AppProjectContext context = AppProjectContext.of(1, CodeGenTypeEnum.HTML);

        assertThat(context.allowsWrite("index.html")).isTrue();
        assertThat(context.allowsWrite("./index.html")).isTrue();
        assertThat(context.allowsWrite("style.css")).isFalse();
        assertThat(context.allowsWrite("src/index.html")).isFalse();
    }

    @Test
    void allowsWrite_多文件_仅允许三件套() {
        AppProjectContext context = AppProjectContext.of(1, CodeGenTypeEnum.MULTI_FILE);

        assertThat(context.allowsWrite("index.html")).isTrue();
        assertThat(context.allowsWrite("style.css")).isTrue();
        assertThat(context.allowsWrite("script.js")).isTrue();
        assertThat(context.allowsWrite("./script.js")).isTrue();
        assertThat(context.allowsWrite("app.js")).isFalse();
        assertThat(context.allowsWrite("src/index.html")).isFalse();
    }

    @Test
    void allowsWrite_Vue工程_允许任意相对路径() {
        AppProjectContext context = AppProjectContext.of(1, CodeGenTypeEnum.VUE_PROJECT);

        assertThat(context.allowsWrite("src/App.vue")).isTrue();
        assertThat(context.allowsWrite("package.json")).isTrue();
    }

    @Test
    void isStaticFileProject_仅Vue为false() {
        assertThat(AppProjectContext.of(1, CodeGenTypeEnum.HTML).isStaticFileProject()).isTrue();
        assertThat(AppProjectContext.of(1, CodeGenTypeEnum.MULTI_FILE).isStaticFileProject()).isTrue();
        assertThat(AppProjectContext.of(1, CodeGenTypeEnum.VUE_PROJECT).isStaticFileProject()).isFalse();
    }

    @Test
    void allowedWriteFiles_按类型返回提示文案() {
        assertThat(AppProjectContext.of(1, CodeGenTypeEnum.HTML).allowedWriteFiles()).isEqualTo("index.html");
        assertThat(AppProjectContext.of(1, CodeGenTypeEnum.MULTI_FILE).allowedWriteFiles())
                .contains("index.html", "style.css", "script.js");
        assertThat(AppProjectContext.of(1, CodeGenTypeEnum.VUE_PROJECT).allowedWriteFiles())
                .isEqualTo("任意项目内相对路径");
    }
}
