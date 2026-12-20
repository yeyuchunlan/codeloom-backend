package com.yeyuchunlan.codeloombackend.generation.tool;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.generation.image.ImageSearchManager;
import com.yeyuchunlan.codeloombackend.integration.image.ImageAssetManager;
import com.yeyuchunlan.codeloombackend.integration.undraw.UndrawManager;
import com.yeyuchunlan.codeloombackend.model.image.ImageResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ImageSearchToolTest {

    private static final String MEMORY_ID = "html:99";

    private ImageSearchTool tool;
    private ImageSearchManager imageSearchManager;
    private UndrawManager undrawManager;
    private ImageAssetManager imageAssetManager;
    private ToolSessionGuard guard;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        tool = new ImageSearchTool();
        imageSearchManager = mock(ImageSearchManager.class);
        undrawManager = mock(UndrawManager.class);
        imageAssetManager = mock(ImageAssetManager.class);
        guard = new ToolSessionGuard();
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        ReflectionTestUtils.setField(tool, "imageSearchManager", imageSearchManager);
        ReflectionTestUtils.setField(tool, "undrawManager", undrawManager);
        ReflectionTestUtils.setField(tool, "imageAssetManager", imageAssetManager);
        ReflectionTestUtils.setField(tool, "toolSessionGuard", guard);
        ReflectionTestUtils.setField(tool, "stringRedisTemplate", redisTemplate);
    }

    private static ImageResult result(String title, String url, String orientation) {
        return new ImageResult(title, url, orientation);
    }

    @Test
    void 空query_返回错误() {
        assertThat(tool.searchImages("  ", null, null, null, null, MEMORY_ID))
                .isEqualTo("错误：query 不能为空");
    }

    @Test
    void 非法imageType_返回错误() {
        assertThat(tool.searchImages("cat", null, "video", null, null, MEMORY_ID))
                .isEqualTo("错误：imageType 只能是 photo / illustration / vector / flat");
    }

    @Test
    void 普通搜索_调用编排层并返回JSON列表_写入缓存() {
        when(imageSearchManager.search("coffee", 3, "photo", MEMORY_ID, 99L))
                .thenReturn(List.of(result("t1", "u1", "landscape")));

        String output = tool.searchImages("coffee", null, null, null, null, MEMORY_ID);

        JSONArray array = JSONUtil.parseArray(output);
        assertThat(array).hasSize(1);
        JSONObject entry = array.getJSONObject(0);
        assertThat(entry.getStr("query")).isEqualTo("coffee");
        assertThat(entry.getStr("title")).isEqualTo("t1");
        assertThat(entry.getStr("url")).isEqualTo("u1");
        assertThat(entry.getStr("orientation")).isEqualTo("landscape");
        verify(valueOps).set(eq("codeloom:img:photo:coffee"), anyString(), eq(Duration.ofHours(24)));
    }

    @Test
    void count边界_空默认3_小于1按1_大于5按5() {
        when(imageSearchManager.search(eq("q1"), eq(3), eq("photo"), eq(MEMORY_ID), eq(99L)))
                .thenReturn(List.of(result("a", "u1", "unknown")));
        when(imageSearchManager.search(eq("q2"), eq(1), eq("photo"), eq(MEMORY_ID), eq(99L)))
                .thenReturn(List.of(result("b", "u2", "unknown")));
        when(imageSearchManager.search(eq("q3"), eq(5), eq("photo"), eq(MEMORY_ID), eq(99L)))
                .thenReturn(List.of(result("c", "u3", "unknown")));

        assertThat(JSONUtil.parseArray(tool.searchImages("q1", null, null, null, null, MEMORY_ID))).hasSize(1);
        assertThat(JSONUtil.parseArray(tool.searchImages("q2", 0, null, null, null, MEMORY_ID))).hasSize(1);
        assertThat(JSONUtil.parseArray(tool.searchImages("q3", 99, null, null, null, MEMORY_ID))).hasSize(1);
        verify(imageSearchManager).search("q1", 3, "photo", MEMORY_ID, 99L);
        verify(imageSearchManager).search("q2", 1, "photo", MEMORY_ID, 99L);
        verify(imageSearchManager).search("q3", 5, "photo", MEMORY_ID, 99L);
    }

    @Test
    void imageType标准化_去空格转小写_空白默认photo() {
        when(imageSearchManager.search(eq("q1"), eq(3), eq("illustration"), eq(MEMORY_ID), eq(99L)))
                .thenReturn(List.of(result("a", "u1", "unknown")));
        when(imageSearchManager.search(eq("q2"), eq(3), eq("photo"), eq(MEMORY_ID), eq(99L)))
                .thenReturn(List.of(result("b", "u2", "unknown")));

        tool.searchImages("q1", null, " ILLUSTRATION ", null, null, MEMORY_ID);
        tool.searchImages("q2", null, "  ", null, null, MEMORY_ID);

        verify(imageSearchManager).search("q1", 3, "illustration", MEMORY_ID, 99L);
        verify(imageSearchManager).search("q2", 3, "photo", MEMORY_ID, 99L);
    }

    @Test
    void extraQueries_合并去重并按上限截断为4个追加词() {
        for (String keyword : List.of("cat", "dog", "bird", "fish", "horse")) {
            when(imageSearchManager.search(eq(keyword), anyInt(), eq("photo"), eq(MEMORY_ID), eq(99L)))
                    .thenReturn(List.of(result(keyword, "u-" + keyword, "unknown")));
        }

        String output = tool.searchImages("cat", 5, null, "dog, cat，bird,fish,horse,extra", null, MEMORY_ID);

        assertThat(JSONUtil.parseArray(output)).hasSize(5);
        for (String keyword : List.of("cat", "dog", "bird", "fish", "horse")) {
            verify(imageSearchManager).search(eq(keyword), anyInt(), eq("photo"), eq(MEMORY_ID), eq(99L));
        }
        verify(imageSearchManager, never()).search(eq("extra"), anyInt(), anyString(), anyString(), anyLong());
    }

    @Test
    void 多关键词合并_按URL去重_凑满数量即停止搜索() {
        when(imageSearchManager.search(eq("a"), eq(2), eq("photo"), eq(MEMORY_ID), eq(99L)))
                .thenReturn(List.of(result("t1", "u1", "unknown")));
        when(imageSearchManager.search(eq("b"), eq(1), eq("photo"), eq(MEMORY_ID), eq(99L)))
                .thenReturn(List.of(result("dup", "u1", "unknown"), result("t2", "u2", "unknown")));

        String output = tool.searchImages("a", 2, null, "b,c", null, MEMORY_ID);

        JSONArray array = JSONUtil.parseArray(output);
        assertThat(array).hasSize(2);
        assertThat(array.getJSONObject(0).getStr("url")).isEqualTo("u1");
        assertThat(array.getJSONObject(1).getStr("url")).isEqualTo("u2");
        verify(imageSearchManager, never()).search(eq("c"), anyInt(), anyString(), anyString(), anyLong());
    }

    @Test
    void 缓存命中_重新转存并跳过实时搜索与写缓存() {
        String cached = JSONUtil.toJsonStr(List.of(result("t", "https://old", "landscape")));
        when(valueOps.get("codeloom:img:photo:cat")).thenReturn(cached);
        when(imageAssetManager.fetchAndUpload("https://old", 99L, "photos")).thenReturn("https://new");

        String output = tool.searchImages("cat", null, null, null, null, MEMORY_ID);

        JSONObject entry = JSONUtil.parseArray(output).getJSONObject(0);
        assertThat(entry.getStr("title")).isEqualTo("t");
        assertThat(entry.getStr("url")).isEqualTo("https://new");
        assertThat(entry.getStr("orientation")).isEqualTo("landscape");
        verify(imageSearchManager, never()).search(anyString(), anyInt(), anyString(), anyString(), anyLong());
        verify(valueOps, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void 缓存命中但转存全部失败_回退实时搜索() {
        String cached = JSONUtil.toJsonStr(List.of(result("old", "https://old", "unknown")));
        when(valueOps.get("codeloom:img:photo:cat")).thenReturn(cached);
        when(imageAssetManager.fetchAndUpload("https://old", 99L, "photos")).thenThrow(new RuntimeException("fail"));
        when(imageSearchManager.search("cat", 3, "photo", MEMORY_ID, 99L))
                .thenReturn(List.of(result("fresh", "https://fresh", "portrait")));

        String output = tool.searchImages("cat", null, null, null, null, MEMORY_ID);

        JSONObject entry = JSONUtil.parseArray(output).getJSONObject(0);
        assertThat(entry.getStr("url")).isEqualTo("https://fresh");
        verify(valueOps).set(eq("codeloom:img:photo:cat"), anyString(), eq(Duration.ofHours(24)));
    }

    @Test
    void 缓存读取异常_按未命中处理() {
        when(valueOps.get("codeloom:img:photo:cat")).thenThrow(new RuntimeException("redis down"));
        when(imageSearchManager.search("cat", 3, "photo", MEMORY_ID, 99L))
                .thenReturn(List.of(result("fresh", "https://fresh", "unknown")));

        String output = tool.searchImages("cat", null, null, null, null, MEMORY_ID);

        assertThat(JSONUtil.parseArray(output).getJSONObject(0).getStr("url")).isEqualTo("https://fresh");
    }

    @Test
    void 缓存写入异常_仍返回搜索结果() {
        when(imageSearchManager.search("cat", 3, "photo", MEMORY_ID, 99L))
                .thenReturn(List.of(result("fresh", "https://fresh", "unknown")));
        doThrow(new RuntimeException("redis down")).when(valueOps).set(anyString(), anyString(), any(Duration.class));

        String output = tool.searchImages("cat", null, null, null, null, MEMORY_ID);

        assertThat(JSONUtil.parseArray(output)).hasSize(1);
    }

    @Test
    void flat搜索_合法主色_换色转存并按类型与颜色缓存() {
        when(undrawManager.search("cat", 3)).thenReturn(List.of(result("ill", "https://svg", "unknown")));
        when(undrawManager.uploadRecolored("https://svg", "#ff0000", 99L)).thenReturn("https://cos/ill");

        String output = tool.searchImages("cat", null, "flat", null, "FF0000", MEMORY_ID);

        JSONObject entry = JSONUtil.parseArray(output).getJSONObject(0);
        assertThat(entry.getStr("title")).isEqualTo("ill");
        assertThat(entry.getStr("url")).isEqualTo("https://cos/ill");
        assertThat(entry.getStr("orientation")).isEqualTo("unknown");
        verify(undrawManager).uploadRecolored("https://svg", "#ff0000", 99L);
        verify(imageSearchManager, never()).search(anyString(), anyInt(), anyString(), anyString(), anyLong());
        verify(valueOps).set(eq("codeloom:img:flat:cat:#ff0000"), anyString(), eq(Duration.ofHours(24)));
    }

    @Test
    void flat搜索_主色非法_按原色转存() {
        when(undrawManager.search("cat", 3)).thenReturn(List.of(result("ill", "https://svg", "unknown")));
        when(imageAssetManager.fetchAndUpload("https://svg", 99L, "illustrations")).thenReturn("https://cos/ill");

        String output = tool.searchImages("cat", null, "flat", null, "red", MEMORY_ID);

        assertThat(JSONUtil.parseArray(output).getJSONObject(0).getStr("url")).isEqualTo("https://cos/ill");
        verify(undrawManager, never()).uploadRecolored(anyString(), anyString(), anyLong());
        verify(valueOps).set(eq("codeloom:img:flat:cat"), anyString(), eq(Duration.ofHours(24)));
    }

    @Test
    void flat搜索无结果_回退illustration搜索() {
        when(undrawManager.search("cat", 3)).thenReturn(List.of());
        when(imageSearchManager.search("cat", 3, "illustration", MEMORY_ID, 99L))
                .thenReturn(List.of(result("photo", "https://photo", "landscape")));

        String output = tool.searchImages("cat", null, "flat", null, "#112233", MEMORY_ID);

        JSONObject entry = JSONUtil.parseArray(output).getJSONObject(0);
        assertThat(entry.getStr("title")).isEqualTo("photo");
        assertThat(entry.getStr("url")).isEqualTo("https://photo");
        verify(imageSearchManager).search("cat", 3, "illustration", MEMORY_ID, 99L);
    }

    @Test
    void flat搜索与回退均无结果_返回失败提示() {
        when(undrawManager.search("cat", 3)).thenReturn(List.of());
        when(imageSearchManager.search("cat", 3, "illustration", MEMORY_ID, 99L)).thenReturn(List.of());

        String output = tool.searchImages("cat", null, "flat", null, null, MEMORY_ID);

        assertThat(output).isEqualTo("没有获取到可用图片。请勿反复搜索，可改用图片占位方案并继续完成页面。");
    }

    @Test
    void 连续失败3次_第3次返回停止指令() {
        when(imageSearchManager.search(anyString(), anyInt(), anyString(), anyString(), anyLong()))
                .thenReturn(List.of());

        String r1 = tool.searchImages("q1", null, null, null, null, MEMORY_ID);
        String r2 = tool.searchImages("q2", null, null, null, null, MEMORY_ID);
        String r3 = tool.searchImages("q3", null, null, null, null, MEMORY_ID);

        assertThat(r1).startsWith("没有获取到可用图片");
        assertThat(r2).startsWith("没有获取到可用图片");
        assertThat(r3).startsWith("当前会话的图片获取已停止");
    }

    @Test
    void 成功一次后重置连续失败计数() {
        when(imageSearchManager.search(eq("q1"), anyInt(), anyString(), anyString(), anyLong())).thenReturn(List.of());
        when(imageSearchManager.search(eq("q2"), anyInt(), anyString(), anyString(), anyLong())).thenReturn(List.of());
        when(imageSearchManager.search(eq("q3"), anyInt(), anyString(), anyString(), anyLong()))
                .thenReturn(List.of(result("ok", "u3", "unknown")));
        when(imageSearchManager.search(eq("q4"), anyInt(), anyString(), anyString(), anyLong())).thenReturn(List.of());
        when(imageSearchManager.search(eq("q5"), anyInt(), anyString(), anyString(), anyLong())).thenReturn(List.of());
        when(imageSearchManager.search(eq("q6"), anyInt(), anyString(), anyString(), anyLong())).thenReturn(List.of());

        tool.searchImages("q1", null, null, null, null, MEMORY_ID);
        tool.searchImages("q2", null, null, null, null, MEMORY_ID);
        tool.searchImages("q3", null, null, null, null, MEMORY_ID);
        String r4 = tool.searchImages("q4", null, null, null, null, MEMORY_ID);
        String r5 = tool.searchImages("q5", null, null, null, null, MEMORY_ID);
        String r6 = tool.searchImages("q6", null, null, null, null, MEMORY_ID);

        assertThat(r4).startsWith("没有获取到可用图片");
        assertThat(r5).startsWith("没有获取到可用图片");
        assertThat(r6).startsWith("当前会话的图片获取已停止");
    }

    @Test
    void 单轮超过8次调用_第9次返回停止指令且不再搜索() {
        for (int i = 1; i <= 8; i++) {
            when(imageSearchManager.search(eq("q" + i), anyInt(), anyString(), anyString(), anyLong()))
                    .thenReturn(List.of(result("t" + i, "u" + i, "unknown")));
        }

        for (int i = 1; i <= 8; i++) {
            assertThat(JSONUtil.parseArray(tool.searchImages("q" + i, null, null, null, null, MEMORY_ID)))
                    .hasSize(1);
        }
        String ninth = tool.searchImages("q9", null, null, null, null, MEMORY_ID);

        assertThat(ninth).startsWith("当前会话的图片获取已停止");
        verify(imageSearchManager, times(8)).search(anyString(), anyInt(), anyString(), anyString(), anyLong());
    }

    @Test
    void 结果字符数超限_提前停止并保留已加入结果() {
        List<ImageResult> items = new ArrayList<>();
        items.add(result("small", "https://u1", "unknown"));
        items.add(result("big", "https://" + "x".repeat(5000), "unknown"));
        when(imageSearchManager.search("q", 5, "photo", MEMORY_ID, 99L)).thenReturn(items);

        String output = tool.searchImages("q", 5, null, null, null, MEMORY_ID);

        JSONArray array = JSONUtil.parseArray(output);
        assertThat(array).hasSize(1);
        assertThat(array.getJSONObject(0).getStr("title")).isEqualTo("small");
    }

    @Test
    void generateToolExecutedResult_包含显示名描述与数量() {
        String result = tool.generateToolExecutedResult(JSONUtil.createObj()
                .set("query", "coffee shop").set("count", 3));

        assertThat(result).contains("[工具调用] 搜索图片").contains("描述：coffee shop").contains("数量：3");
    }

    @Test
    void 工具名称与显示名() {
        assertThat(tool.getToolName()).isEqualTo("searchImages");
        assertThat(tool.getDisplayName()).isEqualTo("搜索图片");
    }
}
