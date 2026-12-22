package com.yeyuchunlan.codeloombackend.generation.memory;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

class HuggingFaceTextTokenCounterTest {

    private static HuggingFaceTextTokenCounter counter;

    @BeforeAll
    static void loadTokenizer() throws Exception {
        try (InputStream inputStream = HuggingFaceTextTokenCounterTest.class.getClassLoader()
                .getResourceAsStream("tokenizers/deepseek-v4.1-flash/tokenizer.json")) {
            assertThat(inputStream).as("随包的 DeepSeek tokenizer.json").isNotNull();
            counter = new HuggingFaceTextTokenCounter(inputStream);
        }
    }

    @Test
    void 空文本为零_中英文与代码均正常计数() {
        assertThat(counter.count(null)).isZero();
        assertThat(counter.count("")).isZero();
        assertThat(counter.count("请把这段中文写入文件")).isPositive();
        assertThat(counter.count("public class Demo {}")).isPositive();
    }

    @Test
    void 关闭截断_超长文本不被默认上限截短() {
        assertThat(counter.count("a".repeat(5000))).isGreaterThan(512);
    }

    @Test
    void 多线程并发计数_结果稳定() throws Exception {
        String text = "使用 writeFile 写入 index.html，并保留全部内容。";
        int expected = counter.count(text);
        int threads = 8;
        int iterations = 100;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            List<Callable<Boolean>> tasks = new ArrayList<>();
            for (int thread = 0; thread < threads; thread++) {
                tasks.add(() -> {
                    for (int i = 0; i < iterations; i++) {
                        if (counter.count(text) != expected) {
                            return false;
                        }
                    }
                    return true;
                });
            }
            List<Future<Boolean>> futures = executor.invokeAll(tasks);
            for (Future<Boolean> future : futures) {
                assertThat(future.get()).isTrue();
            }
        } finally {
            executor.shutdownNow();
        }
    }
}
