package com.yeyuchunlan.codeloombackend;

import dev.langchain4j.community.store.embedding.redis.spring.RedisEmbeddingStoreAutoConfiguration;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * CodeLoom 后端启动类。
 * 排除 Redis 向量存储自动装配：项目只用普通 Redis 做会话记忆，不启用向量检索。
 */
@SpringBootApplication(exclude = {RedisEmbeddingStoreAutoConfiguration.class})
@MapperScan("com.yeyuchunlan.codeloombackend.mapper")
@EnableAspectJAutoProxy(exposeProxy = true)
@EnableCaching
@EnableScheduling
public class CodeLoomBackendApplication {

    public static void main(String[] args) {
        SpringApplication.run(CodeLoomBackendApplication.class, args);
    }

}
