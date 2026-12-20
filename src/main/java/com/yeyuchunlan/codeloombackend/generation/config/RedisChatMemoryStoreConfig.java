package com.yeyuchunlan.codeloombackend.generation.config;

import dev.langchain4j.community.store.memory.chat.redis.RedisChatMemoryStore;
import dev.langchain4j.community.store.memory.chat.redis.StoreType;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
/**
 * Redis 会话记忆存储配置。
 */
@Configuration
@ConfigurationProperties(prefix = "spring.data.redis")
@Data
public class RedisChatMemoryStoreConfig {

    private String host;

    private int port;

    private String password;

    private long ttl;

    @Bean
    public RedisChatMemoryStore redisChatMemoryStore() {
        return RedisChatMemoryStore.builder()
                .host(host)
                .port(port)
                // password 须为 null 才走无密码分支；yml 空值会被绑定成 ""，需归一化
                .password(password == null || password.isBlank() ? null : password)
                // 普通 Redis 无 RedisJSON 模块，用 STRING（GET/SET）而非默认的 JSON（JSON.GET）
                .storeType(StoreType.STRING)
                .ttl(ttl)
                .build();
    }
}
