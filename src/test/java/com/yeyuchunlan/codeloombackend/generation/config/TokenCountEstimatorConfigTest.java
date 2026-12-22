package com.yeyuchunlan.codeloombackend.generation.config;

import com.yeyuchunlan.codeloombackend.generation.memory.MessageTokenCountEstimator;
import com.yeyuchunlan.codeloombackend.generation.memory.ThinkingAwareTokenCountEstimator;
import dev.langchain4j.model.TokenCountEstimator;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TokenCountEstimatorConfigTest {

    private final TokenCountEstimatorConfig config = new TokenCountEstimatorConfig();

    private final DefaultResourceLoader resourceLoader = new DefaultResourceLoader();

    @Test
    void 默认配置_使用随包的DeepSeek分词器并包装thinking计数() {
        MemoryProperties properties = new MemoryProperties();

        TokenCountEstimator estimator = config.tokenCountEstimator(properties, resourceLoader);

        assertThat(estimator).isInstanceOf(ThinkingAwareTokenCountEstimator.class);
        assertThat(estimator.estimateTokenCountInText("请把这段中文写入文件")).isPositive();
    }

    @Test
    void jtokkit模式_使用配置的模型名且可关闭thinking包装() {
        MemoryProperties properties = new MemoryProperties();
        properties.getTokenEstimator().setType("jtokkit");
        properties.getTokenEstimator().setModelName("gpt-4o");
        properties.setCountThinkingTokens(false);

        TokenCountEstimator estimator = config.tokenCountEstimator(properties, resourceLoader);

        assertThat(estimator).isInstanceOf(MessageTokenCountEstimator.class);
        assertThat(estimator.estimateTokenCountInText("hello world")).isPositive();
    }

    @Test
    void 未知分词器类型_启动时明确报错() {
        MemoryProperties properties = new MemoryProperties();
        properties.getTokenEstimator().setType("unknown");

        assertThatThrownBy(() -> config.tokenCountEstimator(properties, resourceLoader))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("jtokkit")
                .hasMessageContaining("huggingface");
    }

    @Test
    void 分词器文件不存在_启动时明确报错() {
        MemoryProperties properties = new MemoryProperties();
        properties.getTokenEstimator().setType("huggingface");
        properties.getTokenEstimator().setTokenizer("classpath:tokenizers/not-exists/tokenizer.json");

        assertThatThrownBy(() -> config.tokenCountEstimator(properties, resourceLoader))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("分词器文件不存在");
    }
}
