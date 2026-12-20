package com.yeyuchunlan.codeloombackend.generation.tool;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.integration.deepseek.DeepSeekSearchManager;
import com.yeyuchunlan.codeloombackend.model.search.WebSearchResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SearchWebToolTest {

    private static final String MEMORY_ID = "html:1";

    private SearchWebTool tool;
    private DeepSeekSearchManager searchManager;
    private ToolSessionGuard guard;

    @BeforeEach
    void setUp() {
        tool = new SearchWebTool();
        searchManager = mock(DeepSeekSearchManager.class);
        guard = new ToolSessionGuard();
        ReflectionTestUtils.setField(tool, "deepSeekSearchManager", searchManager);
        ReflectionTestUtils.setField(tool, "toolSessionGuard", guard);
    }

    @Test
    void 正常搜索_返回JSON数组并截断超长摘要() {
        when(searchManager.search("鸣潮 弗洛洛", 5)).thenReturn(List.of(
                new WebSearchResult("标题", "https://a", "s".repeat(350), "2026-01-01"),
                new WebSearchResult("标题2", "https://b", null, null)));

        String output = tool.searchWeb("鸣潮 弗洛洛", MEMORY_ID);

        JSONArray array = JSONUtil.parseArray(output);
        assertThat(array).hasSize(2);
        JSONObject first = array.getJSONObject(0);
        assertThat(first.getStr("title")).isEqualTo("标题");
        assertThat(first.getStr("url")).isEqualTo("https://a");
        assertThat(first.getStr("date")).isEqualTo("2026-01-01");
        assertThat(first.getStr("summary")).isEqualTo("s".repeat(300) + "…");
        assertThat(array.getJSONObject(1).getStr("summary")).isNull();
    }

    @Test
    void 摘要长度恰好300_不截断() {
        String summary = "s".repeat(300);
        when(searchManager.search("q", 5)).thenReturn(List.of(new WebSearchResult("t", "u", summary, null)));

        String output = tool.searchWeb("q", MEMORY_ID);

        assertThat(JSONUtil.parseArray(output).getJSONObject(0).getStr("summary")).isEqualTo(summary);
    }

    @Test
    void 空结果_返回失败提示() {
        when(searchManager.search("q", 5)).thenReturn(List.of());

        String output = tool.searchWeb("q", MEMORY_ID);

        assertThat(output).startsWith("没有搜索到相关资料");
    }

    @Test
    void 搜索异常_返回网络失败提示() {
        when(searchManager.search("q", 5)).thenThrow(new RuntimeException("timeout"));

        String output = tool.searchWeb("q", MEMORY_ID);

        assertThat(output).startsWith("联网搜索失败（网络错误）");
    }

    @Test
    void 连续失败3次_第3次返回停止指令() {
        when(searchManager.search(anyString(), anyInt())).thenReturn(List.of());

        String r1 = tool.searchWeb("q1", MEMORY_ID);
        String r2 = tool.searchWeb("q2", MEMORY_ID);
        String r3 = tool.searchWeb("q3", MEMORY_ID);

        assertThat(r1).startsWith("没有搜索到相关资料");
        assertThat(r2).startsWith("没有搜索到相关资料");
        assertThat(r3).startsWith("当前会话的联网搜索已停止");
    }

    @Test
    void 成功一次后重置连续失败计数() {
        when(searchManager.search(eq("q1"), anyInt())).thenReturn(List.of());
        when(searchManager.search(eq("q2"), anyInt())).thenReturn(List.of());
        when(searchManager.search(eq("q3"), anyInt()))
                .thenReturn(List.of(new WebSearchResult("t", "u", "s", null)));
        when(searchManager.search(eq("q4"), anyInt())).thenReturn(List.of());
        when(searchManager.search(eq("q5"), anyInt())).thenReturn(List.of());
        when(searchManager.search(eq("q6"), anyInt())).thenReturn(List.of());

        tool.searchWeb("q1", MEMORY_ID);
        tool.searchWeb("q2", MEMORY_ID);
        tool.searchWeb("q3", MEMORY_ID);
        String r4 = tool.searchWeb("q4", MEMORY_ID);
        String r5 = tool.searchWeb("q5", MEMORY_ID);
        String r6 = tool.searchWeb("q6", MEMORY_ID);

        assertThat(r4).startsWith("没有搜索到相关资料");
        assertThat(r5).startsWith("没有搜索到相关资料");
        assertThat(r6).startsWith("当前会话的联网搜索已停止");
    }

    @Test
    void 超过6次调用_第7次返回停止指令且不调用搜索() {
        when(searchManager.search(anyString(), anyInt()))
                .thenReturn(List.of(new WebSearchResult("t", "u", "s", null)));

        for (int i = 0; i < 6; i++) {
            assertThat(JSONUtil.parseArray(tool.searchWeb("q" + i, MEMORY_ID))).hasSize(1);
        }
        String seventh = tool.searchWeb("q7", MEMORY_ID);

        assertThat(seventh).startsWith("当前会话的联网搜索已停止");
        verify(searchManager, times(6)).search(anyString(), anyInt());
    }

    @Test
    void generateToolExecutedResult_包含显示名与关键词() {
        String result = tool.generateToolExecutedResult(JSONUtil.createObj().set("query", "鸣潮 弗洛洛"));

        assertThat(result).contains("[工具调用] 联网搜索").contains("关键词：鸣潮 弗洛洛");
    }

    @Test
    void 工具名称与显示名() {
        assertThat(tool.getToolName()).isEqualTo("searchWeb");
        assertThat(tool.getDisplayName()).isEqualTo("联网搜索");
    }
}
