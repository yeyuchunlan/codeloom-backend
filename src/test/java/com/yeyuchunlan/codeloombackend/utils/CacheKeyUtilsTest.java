package com.yeyuchunlan.codeloombackend.utils;

import cn.hutool.crypto.digest.DigestUtil;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CacheKeyUtilsTest {

    @Test
    void generateKey_null_返回null字符串的md5() {
        assertThat(CacheKeyUtils.generateKey(null)).isEqualTo(DigestUtil.md5Hex("null"));
    }

    @Test
    void generateKey_相同内容对象_生成相同key() {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("pageNum", 1);
        a.put("pageSize", 10);
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("pageNum", 1);
        b.put("pageSize", 10);

        String keyA = CacheKeyUtils.generateKey(a);
        String keyB = CacheKeyUtils.generateKey(b);

        assertThat(keyA).hasSize(32).isEqualTo(keyB);
    }

    @Test
    void generateKey_不同内容对象_生成不同key() {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("pageNum", 1);
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("pageNum", 2);

        assertThat(CacheKeyUtils.generateKey(a)).isNotEqualTo(CacheKeyUtils.generateKey(b));
    }
}
