package com.yeyuchunlan.codeloombackend.generation.session;

import dev.langchain4j.model.chat.response.StreamingHandle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class AppGenerationRegistryTest {

    private AppGenerationRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new AppGenerationRegistry();
    }

    @Test
    void begin后_未取消且属于当前轮() {
        registry.begin(1L, "turn-1");

        assertThat(registry.isCancelled("turn-1")).isFalse();
        assertThat(registry.registerHandle("turn-1", mock(StreamingHandle.class))).isTrue();
        assertThat(registry.registerTerminator("turn-1", () -> { })).isTrue();
    }

    @Test
    void requestCancel_运行中_取消并触发句柄与终止器() {
        registry.begin(1L, "turn-1");
        StreamingHandle handle = mock(StreamingHandle.class);
        Runnable terminator = mock(Runnable.class);
        assertThat(registry.registerHandle("turn-1", handle)).isTrue();
        assertThat(registry.registerTerminator("turn-1", terminator)).isTrue();

        boolean cancelled = registry.requestCancel(1L);

        assertThat(cancelled).isTrue();
        assertThat(registry.isCancelled("turn-1")).isTrue();
        verify(handle).cancel();
        verify(terminator).run();
    }

    @Test
    void requestCancel_未知应用或已清理_返回false() {
        assertThat(registry.requestCancel(999L)).isFalse();

        registry.begin(1L, "turn-1");
        registry.clear(1L);

        assertThat(registry.requestCancel(1L)).isFalse();
    }

    @Test
    void requestCancel_无句柄与终止器_仍标记取消并返回true() {
        registry.begin(1L, "turn-1");

        assertThat(registry.requestCancel(1L)).isTrue();
        assertThat(registry.isCancelled("turn-1")).isTrue();
    }

    @Test
    void registerHandle_未知轮次_返回false() {
        assertThat(registry.registerHandle("unknown", mock(StreamingHandle.class))).isFalse();
        assertThat(registry.registerHandle(null, mock(StreamingHandle.class))).isFalse();
    }

    @Test
    void registerHandle_已取消轮次_返回false且不保存句柄() {
        registry.begin(1L, "turn-1");
        registry.requestCancel(1L);
        StreamingHandle handle = mock(StreamingHandle.class);

        assertThat(registry.registerHandle("turn-1", handle)).isFalse();

        registry.requestCancel(1L);
        verify(handle, never()).cancel();
    }

    @Test
    void registerTerminator_已取消轮次_立即执行并返回false() {
        registry.begin(1L, "turn-1");
        registry.requestCancel(1L);
        Runnable terminator = mock(Runnable.class);

        boolean registered = registry.registerTerminator("turn-1", terminator);

        assertThat(registered).isFalse();
        verify(terminator).run();
    }

    @Test
    void registerTerminator_未知轮次_返回false且不执行() {
        Runnable terminator = mock(Runnable.class);

        assertThat(registry.registerTerminator("unknown", terminator)).isFalse();
        verify(terminator, never()).run();
    }

    @Test
    void clear_结束轮次_旧轮次不再可操作且不再视为已取消() {
        registry.begin(1L, "turn-1");
        registry.requestCancel(1L);

        registry.clear(1L);

        assertThat(registry.isCancelled("turn-1")).isFalse();
        assertThat(registry.registerHandle("turn-1", mock(StreamingHandle.class))).isFalse();
        assertThat(registry.requestCancel(1L)).isFalse();
    }

    @Test
    void clear_未知应用_无副作用() {
        registry.clear(999L);
        assertThat(registry.requestCancel(999L)).isFalse();
    }

    @Test
    void begin_覆盖上一轮_旧轮次失效() {
        registry.begin(1L, "turn-1");
        registry.begin(1L, "turn-2");

        assertThat(registry.registerHandle("turn-1", mock(StreamingHandle.class))).isFalse();
        assertThat(registry.isCancelled("turn-1")).isFalse();
        assertThat(registry.registerHandle("turn-2", mock(StreamingHandle.class))).isTrue();
    }

    @Test
    void begin_重置上一轮的取消标记() {
        registry.begin(1L, "turn-1");
        registry.requestCancel(1L);
        assertThat(registry.isCancelled("turn-1")).isTrue();

        registry.begin(1L, "turn-2");

        assertThat(registry.isCancelled("turn-2")).isFalse();
        assertThat(registry.registerTerminator("turn-2", () -> { })).isTrue();
    }

    @Test
    void remove_清理应用注册信息() {
        registry.begin(1L, "turn-1");
        registry.remove(1L);

        assertThat(registry.requestCancel(1L)).isFalse();
        assertThat(registry.isCancelled("turn-1")).isFalse();
        assertThat(registry.registerHandle("turn-1", mock(StreamingHandle.class))).isFalse();
    }

    @Test
    void remove_未知应用_无副作用() {
        registry.remove(999L);
        assertThat(registry.requestCancel(999L)).isFalse();
    }
}
