package com.yeyuchunlan.codeloombackend;

import com.yeyuchunlan.codeloombackend.ai.AiCodeGenTypeRoutingService;
import com.yeyuchunlan.codeloombackend.ai.AiCodeGenTypeRoutingServiceFactory;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

@Slf4j
@SpringBootTest
public class AiConcurrentTest {

    @Resource
    private AiCodeGenTypeRoutingServiceFactory routingServiceFactory;

    @Test
    public void testConcurrentRoutingCalls() throws Exception {
        String[] prompts = {
                "做一个简单的HTML页面",
                "做一个多页面网站项目",
                "做一个Vue管理系统"
        };
        List<Future<?>> futures = new ArrayList<>();
        // 使用虚拟线程并发执行
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < prompts.length; i++) {
                final String prompt = prompts[i];
                final int index = i + 1;
                futures.add(executor.submit(() -> {
                    AiCodeGenTypeRoutingService service = routingServiceFactory.createAiCodeGenTypeRoutingService();
                    var result = service.routeCodeGenType(prompt);
                    log.info("线程 {}: {} -> {}", index, prompt, result.getValue());
                }));
            }
            // 等待所有任务完成，Future.get() 会把线程内的异常抛给测试
            for (Future<?> future : futures) {
                future.get();
            }
        }
    }
}
