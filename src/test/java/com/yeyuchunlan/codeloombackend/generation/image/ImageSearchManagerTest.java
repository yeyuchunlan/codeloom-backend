package com.yeyuchunlan.codeloombackend.generation.image;

import com.yeyuchunlan.codeloombackend.generation.tool.ToolSessionGuard;
import com.yeyuchunlan.codeloombackend.integration.image.ImageAssetManager;
import com.yeyuchunlan.codeloombackend.integration.pixabay.PixabayManager;
import com.yeyuchunlan.codeloombackend.integration.tencent.TencentImageSearchConfig;
import com.yeyuchunlan.codeloombackend.integration.tencent.TencentImageSearchManager;
import com.yeyuchunlan.codeloombackend.model.image.ImageCandidate;
import com.yeyuchunlan.codeloombackend.model.image.ImageResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ImageSearchManagerTest {

    private ImageSearchManager manager;
    private PixabayManager pixabay;
    private TencentImageSearchManager tencent;
    private TencentImageSearchConfig tencentConfig;
    private ImageRerankManager rerankManager;
    private ImageAssetManager assetManager;
    private ToolSessionGuard guard;

    @BeforeEach
    void setUp() {
        manager = new ImageSearchManager();
        pixabay = mock(PixabayManager.class);
        tencent = mock(TencentImageSearchManager.class);
        tencentConfig = mock(TencentImageSearchConfig.class);
        rerankManager = mock(ImageRerankManager.class);
        assetManager = mock(ImageAssetManager.class);
        guard = mock(ToolSessionGuard.class);

        ReflectionTestUtils.setField(manager, "pixabayManager", pixabay);
        ReflectionTestUtils.setField(manager, "tencentImageSearchManager", tencent);
        ReflectionTestUtils.setField(manager, "tencentImageSearchConfig", tencentConfig);
        ReflectionTestUtils.setField(manager, "imageRerankManager", rerankManager);
        ReflectionTestUtils.setField(manager, "imageAssetManager", assetManager);
        ReflectionTestUtils.setField(manager, "toolSessionGuard", guard);

        when(tencentConfig.isEnabled()).thenReturn(true);
        when(guard.recordCall(anyString(), eq("searchImages:tencent"))).thenReturn(1);
        when(assetManager.fetchAndUpload(anyString(), anyLong(), anyString()))
                .thenAnswer(invocation -> "https://cos/" + invocation.getArgument(0));
    }

    private static ImageResult photo(String title, String url) {
        return new ImageResult(title, url, "unknown");
    }

    private static ImageCandidate candidate(String title, String origUrl, String thumbUrl, int w, int h, String source) {
        return new ImageCandidate(title, origUrl, thumbUrl, w, h, source);
    }

    private static ImageRerankManager.RerankResult rerankResult(List<Integer> selected, Map<Integer, String> desc) {
        return new ImageRerankManager.RerankResult(selected, desc);
    }

    @Test
    void 英文查询_走Pixabay主源_使用重排描述并转存() {
        when(pixabay.searchPhotos("coffee", 3, "photo"))
                .thenReturn(List.of(photo("raw title", "http://img1")));
        when(rerankManager.rerank(eq("coffee"), eq("photo"), eq(3), anyList()))
                .thenReturn(rerankResult(List.of(1), Map.of(1, "一杯咖啡")));
        when(assetManager.fetchAndUpload("http://img1", 99L, "photos")).thenReturn("https://cos/1");

        List<ImageResult> results = manager.search("coffee", 3, "photo", "html:99", 99L);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).getTitle()).isEqualTo("一杯咖啡");
        assertThat(results.get(0).getUrl()).isEqualTo("https://cos/1");
        assertThat(results.get(0).getOrientation()).isEqualTo("unknown");
        verify(pixabay).searchPhotos("coffee", 3, "photo");
        verify(tencent, never()).searchByText(anyString());
    }

    @Test
    void 中文查询_走腾讯主源_原图转存失败降级缩略图() {
        ImageCandidate c = candidate("咖啡, 店铺, 咖啡, 热饮", "http://orig", "http://thumb", 800, 600, "tencent");
        when(tencent.searchByText("咖啡")).thenReturn(List.of(c));
        when(rerankManager.rerank(eq("咖啡"), eq("photo"), eq(3), anyList()))
                .thenReturn(rerankResult(List.of(1), Map.of()));
        when(assetManager.fetchAndUpload("http://orig", 99L, "photos")).thenThrow(new RuntimeException("403"));
        when(assetManager.fetchAndUpload("http://thumb", 99L, "photos")).thenReturn("https://cos/thumb");

        List<ImageResult> results = manager.search("咖啡", 3, "photo", "html:99", 99L);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).getTitle()).isEqualTo("咖啡, 店铺, 热饮");
        assertThat(results.get(0).getUrl()).isEqualTo("https://cos/thumb");
        assertThat(results.get(0).getOrientation()).isEqualTo("landscape");
        verify(pixabay, never()).searchPhotos(anyString(), anyInt(), anyString());
        verify(assetManager).fetchAndUpload("http://orig", 99L, "photos");
        verify(assetManager).fetchAndUpload("http://thumb", 99L, "photos");
    }

    @Test
    void 腾讯原图与缩略图均失败_跳过该结果() {
        ImageCandidate c = candidate("t", "http://orig", "http://thumb", 800, 600, "tencent");
        when(tencent.searchByText("咖啡")).thenReturn(List.of(c));
        when(rerankManager.rerank(anyString(), anyString(), anyInt(), anyList()))
                .thenReturn(rerankResult(List.of(1), Map.of()));
        when(assetManager.fetchAndUpload(anyString(), anyLong(), anyString()))
                .thenThrow(new RuntimeException("fail"));

        List<ImageResult> results = manager.search("咖啡", 3, "photo", "html:99", 99L);

        assertThat(results).isEmpty();
        verify(assetManager, times(2)).fetchAndUpload(anyString(), eq(99L), eq("photos"));
    }

    @Test
    void 非腾讯源原图失败_不降级缩略图() {
        when(pixabay.searchPhotos("coffee", 3, "photo"))
                .thenReturn(List.of(photo("t", "http://img")));
        when(rerankManager.rerank(anyString(), anyString(), anyInt(), anyList()))
                .thenReturn(rerankResult(List.of(1), Map.of()));
        when(assetManager.fetchAndUpload("http://img", 99L, "photos"))
                .thenThrow(new RuntimeException("fail"));

        List<ImageResult> results = manager.search("coffee", 3, "photo", "html:99", 99L);

        assertThat(results).isEmpty();
        verify(assetManager, times(1)).fetchAndUpload(anyString(), eq(99L), eq("photos"));
    }

    @Test
    void 规则清洗_过滤空白地址与小图_保留合法候选() {
        ImageCandidate blankUrl = candidate("a", "", "http://t", 800, 600, "tencent");
        ImageCandidate tooSmall = candidate("b", "http://small", "http://small", 300, 200, "tencent");
        ImageCandidate valid = candidate("ok, pic", "http://valid", "http://valid", 800, 600, "tencent");
        when(tencent.searchByText("中文")).thenReturn(List.of(blankUrl, tooSmall, valid));
        when(rerankManager.rerank(eq("中文"), eq("photo"), eq(3), anyList()))
                .thenReturn(rerankResult(List.of(1), Map.of()));

        List<ImageResult> results = manager.search("中文", 3, "photo", "html:99", 99L);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).getTitle()).isEqualTo("ok, pic");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ImageCandidate>> captor = ArgumentCaptor.forClass(List.class);
        verify(rerankManager).rerank(eq("中文"), eq("photo"), eq(3), captor.capture());
        assertThat(captor.getValue()).containsExactly(valid);
    }

    @Test
    void 规则清洗_按URL与标题去重_并截断为10条() {
        List<ImageResult> raw = new ArrayList<>();
        raw.add(photo("t0", "u0"));
        raw.add(photo("tx", "u0"));
        raw.add(photo("t0", "ux"));
        for (int i = 1; i <= 10; i++) {
            raw.add(photo("t" + i, "u" + i));
        }
        when(pixabay.searchPhotos("q", 20, "photo")).thenReturn(raw);
        when(rerankManager.rerank(anyString(), anyString(), anyInt(), anyList())).thenReturn(null);

        List<ImageResult> results = manager.search("q", 20, "photo", "html:99", 99L);

        assertThat(results).hasSize(10);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ImageCandidate>> captor = ArgumentCaptor.forClass(List.class);
        verify(rerankManager).rerank(eq("q"), eq("photo"), eq(20), captor.capture());
        assertThat(captor.getValue()).hasSize(10);
        assertThat(captor.getValue()).extracting(ImageCandidate::getOrigUrl).doesNotHaveDuplicates();
        assertThat(captor.getValue()).extracting(ImageCandidate::getTitle).doesNotHaveDuplicates();
    }

    @Test
    void 英文查询主源重排判空_降级腾讯并重排() {
        when(pixabay.searchPhotos("coffee", 3, "photo"))
                .thenReturn(List.of(photo("p", "http://p")));
        ImageCandidate t = candidate("tencent title", "http://t", "http://t", 800, 600, "tencent");
        when(tencent.searchByText("coffee")).thenReturn(List.of(t));
        when(rerankManager.rerank(eq("coffee"), eq("photo"), eq(3), anyList()))
                .thenReturn(rerankResult(List.of(), Map.of()), rerankResult(List.of(1), Map.of(1, "备用")));

        List<ImageResult> results = manager.search("coffee", 3, "photo", "html:99", 99L);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).getTitle()).isEqualTo("备用");
        assertThat(results.get(0).getUrl()).isEqualTo("https://cos/http://t");
        verify(pixabay).searchPhotos("coffee", 3, "photo");
        verify(tencent).searchByText("coffee");
        verify(rerankManager, times(2)).rerank(anyString(), anyString(), anyInt(), anyList());
    }

    @Test
    void 中文查询主源重排判空_降级Pixabay并重排() {
        ImageCandidate t = candidate("腾讯标题", "http://t", "http://t", 800, 600, "tencent");
        when(tencent.searchByText("咖啡")).thenReturn(List.of(t));
        when(pixabay.searchPhotos("咖啡", 3, "photo"))
                .thenReturn(List.of(photo("pixabay title", "http://p")));
        when(rerankManager.rerank(eq("咖啡"), eq("photo"), eq(3), anyList()))
                .thenReturn(rerankResult(List.of(), Map.of()), rerankResult(List.of(1), Map.of(1, "备用图")));

        List<ImageResult> results = manager.search("咖啡", 3, "photo", "html:99", 99L);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).getTitle()).isEqualTo("备用图");
        assertThat(results.get(0).getUrl()).isEqualTo("https://cos/http://p");
        verify(pixabay).searchPhotos("咖啡", 3, "photo");
    }

    @Test
    void 两源均无结果_返回空列表() {
        when(pixabay.searchPhotos("nothing", 3, "photo")).thenReturn(List.of());
        when(tencent.searchByText("nothing")).thenReturn(List.of());

        List<ImageResult> results = manager.search("nothing", 3, "photo", "html:99", 99L);

        assertThat(results).isEmpty();
        verify(pixabay).searchPhotos("nothing", 3, "photo");
        verify(tencent).searchByText("nothing");
    }

    @Test
    void 重排返回null_按规则序取前count条() {
        when(pixabay.searchPhotos("q", 2, "photo"))
                .thenReturn(List.of(photo("first", "u1"), photo("second", "u2"), photo("third", "u3")));
        when(rerankManager.rerank(anyString(), anyString(), anyInt(), anyList())).thenReturn(null);

        List<ImageResult> results = manager.search("q", 2, "photo", "html:99", 99L);

        assertThat(results).extracting(ImageResult::getTitle).containsExactly("first", "second");
        assertThat(results).extracting(ImageResult::getUrl)
                .containsExactly("https://cos/u1", "https://cos/u2");
    }

    @Test
    void Pixabay异常_英文查询降级腾讯() {
        when(pixabay.searchPhotos("coffee", 3, "photo")).thenThrow(new RuntimeException("pixabay down"));
        ImageCandidate t = candidate("tencent title", "http://t", "http://t", 800, 600, "tencent");
        when(tencent.searchByText("coffee")).thenReturn(List.of(t));
        when(rerankManager.rerank(eq("coffee"), eq("photo"), eq(3), anyList()))
                .thenReturn(null, rerankResult(List.of(1), Map.of()));

        List<ImageResult> results = manager.search("coffee", 3, "photo", "html:99", 99L);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).getTitle()).isEqualTo("tencent title");
        verify(tencent).searchByText("coffee");
    }

    @Test
    void 腾讯异常_中文查询降级Pixabay() {
        when(tencent.searchByText("咖啡")).thenThrow(new RuntimeException("tencent down"));
        when(pixabay.searchPhotos("咖啡", 3, "photo"))
                .thenReturn(List.of(photo("pixabay title", "http://p")));
        when(rerankManager.rerank(eq("咖啡"), eq("photo"), eq(3), anyList()))
                .thenReturn(null, rerankResult(List.of(1), Map.of()));

        List<ImageResult> results = manager.search("咖啡", 3, "photo", "html:99", 99L);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).getTitle()).isEqualTo("pixabay title");
        verify(pixabay).searchPhotos("咖啡", 3, "photo");
    }

    @Test
    void 腾讯未启用_中文查询直接走Pixabay且不调用腾讯() {
        when(tencentConfig.isEnabled()).thenReturn(false);
        when(pixabay.searchPhotos("咖啡", 3, "photo"))
                .thenReturn(List.of(photo("pixabay title", "http://p")));
        when(rerankManager.rerank(eq("咖啡"), eq("photo"), eq(3), anyList()))
                .thenReturn(null, rerankResult(List.of(1), Map.of()));

        List<ImageResult> results = manager.search("咖啡", 3, "photo", "html:99", 99L);

        assertThat(results).hasSize(1);
        verify(tencent, never()).searchByText(anyString());
        verify(guard, never()).recordCall(anyString(), anyString());
    }

    @Test
    void 腾讯达到每轮上限_不再调用腾讯() {
        when(guard.recordCall("html:99", "searchImages:tencent")).thenReturn(5);
        when(pixabay.searchPhotos("咖啡", 3, "photo")).thenReturn(List.of());

        List<ImageResult> results = manager.search("咖啡", 3, "photo", "html:99", 99L);

        assertThat(results).isEmpty();
        verify(tencent, never()).searchByText(anyString());
        verify(guard).recordCall("html:99", "searchImages:tencent");
    }

    @Test
    void 描述缺失_标题使用去重后的前五个关键词() {
        when(pixabay.searchPhotos("q", 1, "photo"))
                .thenReturn(List.of(photo(" a , b, a , c, d, e, f ", "u")));
        when(rerankManager.rerank(anyString(), anyString(), anyInt(), anyList()))
                .thenReturn(rerankResult(List.of(1), Map.of()));

        List<ImageResult> results = manager.search("q", 1, "photo", "html:99", 99L);

        assertThat(results.get(0).getTitle()).isEqualTo("a, b, c, d, e");
    }

    @Test
    void 标题为空白_降级为空字符串() {
        when(pixabay.searchPhotos("q", 1, "photo")).thenReturn(List.of(photo(null, "u")));
        when(rerankManager.rerank(anyString(), anyString(), anyInt(), anyList()))
                .thenReturn(rerankResult(List.of(1), Map.of()));

        List<ImageResult> results = manager.search("q", 1, "photo", "html:99", 99L);

        assertThat(results.get(0).getTitle()).isEmpty();
    }

    @Test
    void 方向判断_竖图与横图() {
        ImageCandidate portrait = candidate("p", "http://p", "http://p", 600, 900, "tencent");
        ImageCandidate landscape = candidate("l", "http://l", "http://l", 900, 600, "tencent");
        when(tencent.searchByText("中文")).thenReturn(List.of(portrait, landscape));
        when(rerankManager.rerank(anyString(), anyString(), anyInt(), anyList()))
                .thenReturn(rerankResult(List.of(1, 2), Map.of()));

        List<ImageResult> results = manager.search("中文", 2, "photo", "html:99", 99L);

        assertThat(results).extracting(ImageResult::getOrientation).containsExactly("portrait", "landscape");
    }

    @Test
    void 转存失败的选中项被跳过_其余保留() {
        when(pixabay.searchPhotos("q", 2, "photo"))
                .thenReturn(List.of(photo("a", "http://a"), photo("b", "http://b")));
        when(rerankManager.rerank(anyString(), anyString(), anyInt(), anyList()))
                .thenReturn(rerankResult(List.of(1, 2), Map.of()));
        when(assetManager.fetchAndUpload("http://a", 99L, "photos")).thenThrow(new RuntimeException("fail"));
        when(assetManager.fetchAndUpload("http://b", 99L, "photos")).thenReturn("https://cos/b");

        List<ImageResult> results = manager.search("q", 2, "photo", "html:99", 99L);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).getUrl()).isEqualTo("https://cos/b");
    }

    @Test
    void 主源与次级源重排均为空_返回空列表() {
        when(pixabay.searchPhotos("q", 3, "photo")).thenReturn(List.of(photo("p", "http://p")));
        when(tencent.searchByText("q")).thenReturn(List.of(candidate("t", "http://t", "http://t", 800, 600, "tencent")));
        when(rerankManager.rerank(anyString(), anyString(), anyInt(), anyList()))
                .thenReturn(rerankResult(List.of(), Map.of()), rerankResult(List.of(), Map.of()));

        List<ImageResult> results = manager.search("q", 3, "photo", "html:99", 99L);

        assertThat(results).isEmpty();
        verify(rerankManager, times(2)).rerank(anyString(), anyString(), anyInt(), anyList());
    }
}
