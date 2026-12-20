package com.yeyuchunlan.codeloombackend.generation.tool;

import cn.hutool.crypto.SecureUtil;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.integration.deepseek.DeepSeekFetchManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReadUrlToolTest {

    private static final String MEMORY_ID = "html:1";

    private ReadUrlTool tool;
    private DeepSeekFetchManager fetchManager;
    private ToolSessionGuard guard;
    private ValueOperations<String, String> valueOps;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        tool = new ReadUrlTool();
        fetchManager = mock(DeepSeekFetchManager.class);
        guard = new ToolSessionGuard();
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        ReflectionTestUtils.setField(tool, "deepSeekFetchManager", fetchManager);
        ReflectionTestUtils.setField(tool, "toolSessionGuard", guard);
        ReflectionTestUtils.setField(tool, "stringRedisTemplate", redisTemplate);
    }

    private static String cacheKey(String url) {
        return "codeloom:fetch:" + SecureUtil.sha256(url);
    }

    @Test
    void 非法URL_返回错误() {
        assertThat(tool.readUrl(null, MEMORY_ID)).startsWith("错误：url 必须是以 http:// 或 https:// 开头的完整地址");
        assertThat(tool.readUrl("", MEMORY_ID)).startsWith("错误：url 必须是以 http:// 或 https:// 开头的完整地址");
        assertThat(tool.readUrl("ftp://a.com", MEMORY_ID)).startsWith("错误：url 必须是以 http:// 或 https:// 开头的完整地址");
        assertThat(tool.readUrl("www.a.com", MEMORY_ID)).startsWith("错误：url 必须是以 http:// 或 https:// 开头的完整地址");
    }

    @Test
    void URL超过8192字符_返回错误() {
        String url = "https://a.com/" + "x".repeat(8200);

        String result = tool.readUrl(url, MEMORY_ID);

        assertThat(result).isEqualTo("错误：url 超过 8192 字符上限");
    }

    @Test
    void 缓存命中_直接返回并跳过抓取() {
        String url = "https://a.com";
        when(valueOps.get(cacheKey(url))).thenReturn("缓存内容");

        String result = tool.readUrl(url, MEMORY_ID);

        assertThat(result).isEqualTo("缓存内容");
        verify(fetchManager, never()).fetch(anyString());
    }

    @Test
    void 缓存读取异常_按未命中处理() {
        String url = "https://a.com";
        when(valueOps.get(cacheKey(url))).thenThrow(new RuntimeException("redis down"));
        when(fetchManager.fetch(url)).thenReturn(new DeepSeekFetchManager.FetchResult("标题", "正文"));

        String result = tool.readUrl(url, MEMORY_ID);

        assertThat(result).isEqualTo("标题：标题\n\n正文");
    }

    @Test
    void 抓取成功_返回标题正文并写缓存() {
        String url = "https://a.com";
        when(fetchManager.fetch(url)).thenReturn(new DeepSeekFetchManager.FetchResult("标题", "正文"));

        String result = tool.readUrl(url, MEMORY_ID);

        assertThat(result).isEqualTo("标题：标题\n\n正文");
        verify(valueOps).set(cacheKey(url), result, Duration.ofMinutes(30));
    }

    @Test
    void 标题为空白_使用URL作为标题() {
        String url = "https://a.com";
        when(fetchManager.fetch(url)).thenReturn(new DeepSeekFetchManager.FetchResult("  ", "正文"));

        String result = tool.readUrl(url, MEMORY_ID);

        assertThat(result).isEqualTo("标题：" + url + "\n\n正文");
    }

    @Test
    void 正文超过6000字符_截断并提示总长度() {
        String url = "https://a.com";
        String content = "c".repeat(6001);
        when(fetchManager.fetch(url)).thenReturn(new DeepSeekFetchManager.FetchResult("标题", content));

        String result = tool.readUrl(url, MEMORY_ID);

        assertThat(result).isEqualTo("标题：标题\n\n" + "c".repeat(6000) + "\n\n[正文共 6001 字符，已截断]");
        verify(valueOps).set(eq(cacheKey(url)), eq(result), eq(Duration.ofMinutes(30)));
    }

    @Test
    void 正文为空_返回失败提示() {
        String url = "https://a.com";
        when(fetchManager.fetch(url)).thenReturn(new DeepSeekFetchManager.FetchResult("标题", "   "));

        String result = tool.readUrl(url, MEMORY_ID);

        assertThat(result).startsWith("未能提取到网页正文");
    }

    @Test
    void 抓取异常_返回异常消息() {
        String url = "https://a.com";
        when(fetchManager.fetch(url)).thenThrow(new RuntimeException("timeout"));

        String result = tool.readUrl(url, MEMORY_ID);

        assertThat(result).isEqualTo("timeout");
    }

    @Test
    void 连续失败3次_第3次返回停止指令() {
        when(fetchManager.fetch(anyString())).thenReturn(new DeepSeekFetchManager.FetchResult("t", ""));

        String r1 = tool.readUrl("https://a.com/1", MEMORY_ID);
        String r2 = tool.readUrl("https://a.com/2", MEMORY_ID);
        String r3 = tool.readUrl("https://a.com/3", MEMORY_ID);

        assertThat(r1).startsWith("未能提取到网页正文");
        assertThat(r2).startsWith("未能提取到网页正文");
        assertThat(r3).startsWith("当前会话的网页抓取已停止");
    }

    @Test
    void 成功一次后重置连续失败计数() {
        when(fetchManager.fetch("https://a.com/1")).thenReturn(new DeepSeekFetchManager.FetchResult("t", ""));
        when(fetchManager.fetch("https://a.com/2")).thenReturn(new DeepSeekFetchManager.FetchResult("t", ""));
        when(fetchManager.fetch("https://a.com/3")).thenReturn(new DeepSeekFetchManager.FetchResult("t", "ok"));
        when(fetchManager.fetch("https://a.com/4")).thenReturn(new DeepSeekFetchManager.FetchResult("t", ""));
        when(fetchManager.fetch("https://a.com/5")).thenReturn(new DeepSeekFetchManager.FetchResult("t", ""));

        tool.readUrl("https://a.com/1", MEMORY_ID);
        tool.readUrl("https://a.com/2", MEMORY_ID);
        tool.readUrl("https://a.com/3", MEMORY_ID);
        String r4 = tool.readUrl("https://a.com/4", MEMORY_ID);
        String r5 = tool.readUrl("https://a.com/5", MEMORY_ID);

        assertThat(r4).startsWith("未能提取到网页正文");
        assertThat(r5).startsWith("未能提取到网页正文");
    }

    @Test
    void 超过6次调用_第7次返回停止指令且不抓取() {
        when(fetchManager.fetch(anyString())).thenReturn(new DeepSeekFetchManager.FetchResult("t", "ok"));

        for (int i = 0; i < 6; i++) {
            assertThat(tool.readUrl("https://a.com/" + i, MEMORY_ID)).startsWith("标题：");
        }
        String seventh = tool.readUrl("https://a.com/7", MEMORY_ID);

        assertThat(seventh).startsWith("当前会话的网页抓取已停止");
        verify(fetchManager, times(6)).fetch(anyString());
    }

    @Test
    void 写入缓存异常_仍返回抓取内容() {
        String url = "https://a.com";
        when(fetchManager.fetch(url)).thenReturn(new DeepSeekFetchManager.FetchResult("标题", "正文"));
        doThrow(new RuntimeException("redis down")).when(valueOps).set(anyString(), anyString(), any(Duration.class));

        String result = tool.readUrl(url, MEMORY_ID);

        assertThat(result).isEqualTo("标题：标题\n\n正文");
    }

    @Test
    void generateToolExecutedResult_包含显示名与URL() {
        String result = tool.generateToolExecutedResult(JSONUtil.createObj().set("url", "https://a.com"));

        assertThat(result).isEqualTo("[工具调用] 阅读网页 https://a.com");
    }

    @Test
    void 工具名称与显示名() {
        assertThat(tool.getToolName()).isEqualTo("readUrl");
        assertThat(tool.getDisplayName()).isEqualTo("阅读网页");
    }
}
