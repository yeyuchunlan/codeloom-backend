package com.yeyuchunlan.codeloombackend;

import dev.langchain4j.community.store.embedding.redis.spring.RedisEmbeddingStoreAutoConfiguration;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(exclude = {RedisEmbeddingStoreAutoConfiguration.class})
@MapperScan("com.yeyuchunlan.codeloombackend.mapper")
@EnableAspectJAutoProxy(exposeProxy = true)//启用AspectJ自动代理
@EnableCaching
@EnableScheduling
public class CodeLoomBackendApplication {

    public static void main(String[] args) {
        SpringApplication.run(CodeLoomBackendApplication.class, args);
    }

}
