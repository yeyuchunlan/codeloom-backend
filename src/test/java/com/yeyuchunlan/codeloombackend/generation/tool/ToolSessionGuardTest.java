package com.yeyuchunlan.codeloombackend.generation.tool;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ToolSessionGuardTest {

    private ToolSessionGuard guard;

    @BeforeEach
    void setUp() {
        guard = new ToolSessionGuard();
    }

    @Test
    void recordCall_同一会话同一工具_从1递增() {
        assertThat(guard.recordCall("html:1", "searchImages")).isEqualTo(1);
        assertThat(guard.recordCall("html:1", "searchImages")).isEqualTo(2);
        assertThat(guard.recordCall("html:1", "searchImages")).isEqualTo(3);
    }

    @Test
    void recordCall_不同会话或工具_独立计数() {
        guard.recordCall("html:1", "searchImages");
        guard.recordCall("html:1", "searchWeb");

        assertThat(guard.recordCall("html:1", "searchImages")).isEqualTo(2);
        assertThat(guard.recordCall("html:1", "searchWeb")).isEqualTo(2);
        assertThat(guard.recordCall("html:2", "searchImages")).isEqualTo(1);
    }

    @Test
    void recordFailure_连续失败递增_成功后清零() {
        assertThat(guard.recordFailure("html:1", "searchWeb")).isEqualTo(1);
        assertThat(guard.recordFailure("html:1", "searchWeb")).isEqualTo(2);

        guard.recordSuccess("html:1", "searchWeb");

        assertThat(guard.recordFailure("html:1", "searchWeb")).isEqualTo(1);
    }

    @Test
    void recordSuccess_不影响调用次数计数() {
        guard.recordCall("html:1", "searchWeb");
        guard.recordSuccess("html:1", "searchWeb");

        assertThat(guard.recordCall("html:1", "searchWeb")).isEqualTo(2);
    }

    @Test
    void resetRoundCounters_重置付费工具计数与失败计数() {
        for (String tool : new String[]{"searchImages", "searchImages:tencent", "searchWeb", "readUrl"}) {
            guard.recordCall("html:1", tool);
            guard.recordCall("html:1", tool);
            guard.recordFailure("html:1", tool);
            guard.recordFailure("html:1", tool);
        }

        guard.resetRoundCounters("html:1");

        for (String tool : new String[]{"searchImages", "searchImages:tencent", "searchWeb", "readUrl"}) {
            assertThat(guard.recordCall("html:1", tool)).as(tool).isEqualTo(1);
            assertThat(guard.recordFailure("html:1", tool)).as(tool).isEqualTo(1);
        }
    }

    @Test
    void resetRoundCounters_不影响其他工具与内存会话() {
        guard.recordCall("html:1", "readFile");
        guard.recordCall("html:2", "searchWeb");
        guard.recordCall("html:1", "searchWeb");

        guard.resetRoundCounters("html:1");

        assertThat(guard.recordCall("html:1", "readFile")).isEqualTo(2);
        assertThat(guard.recordCall("html:2", "searchWeb")).isEqualTo(2);
        assertThat(guard.recordCall("html:1", "searchWeb")).isEqualTo(1);
    }
}
