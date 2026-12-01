package com.yeyuchunlan.codeloombackend.ai;

import dev.langchain4j.model.chat.response.StreamingHandle;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class AppGenerationRegistryTest {

    private final AppGenerationRegistry registry = new AppGenerationRegistry();

    @Test
    void cancelsRunningRoundAndStopsNewHandles() {
        registry.begin(1L, "turn-1");
        AtomicBoolean cancelled = new AtomicBoolean(false);
        StreamingHandle handle = new Handle(cancelled);

        assertThat(registry.registerHandle("turn-1", handle)).isTrue();
        assertThat(registry.requestCancel(1L)).isTrue();

        assertThat(cancelled).isTrue();
        assertThat(registry.isCancelled("turn-1")).isTrue();
        assertThat(registry.registerHandle("turn-1", handle)).isFalse();
        assertThat(registry.requestCancel(1L)).isTrue();
    }

    @Test
    void idleCancelDoesNotCreateState() {
        assertThat(registry.requestCancel(2L)).isFalse();
        assertThat(registry.isCancelled("turn-unknown")).isFalse();
    }

    @Test
    void clearKeepsCancelledButRejectsLateRegistration() {
        registry.begin(3L, "turn-3");
        registry.requestCancel(3L);
        registry.clear(3L);

        assertThat(registry.registerHandle("turn-3", new Handle(new AtomicBoolean(false)))).isFalse();
        assertThat(registry.requestCancel(3L)).isFalse();
    }

    @Test
    void staleTurnCannotRegisterHandleOrTerminator() {
        registry.begin(4L, "turn-new");

        assertThat(registry.registerHandle("turn-old", new Handle(new AtomicBoolean(false)))).isFalse();

        AtomicBoolean terminated = new AtomicBoolean(false);
        assertThat(registry.registerTerminator("turn-old", () -> terminated.set(true))).isFalse();
        assertThat(terminated).isFalse();
    }

    @Test
    void registerTerminatorRunsImmediatelyWhenAlreadyCancelled() {
        registry.begin(5L, "turn-5");
        registry.requestCancel(5L);

        AtomicBoolean terminated = new AtomicBoolean(false);
        assertThat(registry.registerTerminator("turn-5", () -> terminated.set(true))).isFalse();
        assertThat(terminated).isTrue();
    }

    private record Handle(AtomicBoolean cancelled) implements StreamingHandle {

        @Override
        public void cancel() {
            cancelled.set(true);
        }

        @Override
        public boolean isCancelled() {
            return cancelled.get();
        }
    }
}
