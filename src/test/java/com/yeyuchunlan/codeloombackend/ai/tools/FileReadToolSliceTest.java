package com.yeyuchunlan.codeloombackend.ai.tools;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileReadToolSliceTest {

    @Test
    void returnsSmallFileUnchanged() {
        String content = "line1\nline2\nline3\n";
        assertEquals(content, FileReadTool.sliceByLines(content, null, null));
    }

    @Test
    void preservesCrLfExactly() {
        String content = "a\r\nb\r\nc\r\n";
        assertEquals(content, FileReadTool.sliceByLines(content, null, null));
    }

    @Test
    void appliesDefaultLineLimitAndHintsNextOffset() {
        String content = buildShortLines(12000);
        String result = FileReadTool.sliceByLines(content, null, null);

        assertTrue(result.startsWith("l1\n"));
        assertTrue(result.contains("l10000\n"));
        assertFalse(result.contains("l10001\n"));
        assertTrue(result.contains("文件共 12000 行，本次显示第 1-10000 行"));
        assertTrue(result.contains("offset=10001"));
    }

    @Test
    void readsRequestedSlice() {
        String content = buildLines(100);
        String result = FileReadTool.sliceByLines(content, 10, 5);

        assertTrue(result.startsWith("line10\n"));
        assertTrue(result.contains("line14\n"));
        assertFalse(result.contains("line15\n"));
        assertTrue(result.contains("本次显示第 10-14 行"));
        assertTrue(result.contains("offset=15"));
    }

    @Test
    void omitsHintWhenTailReached() {
        String content = buildLines(100);
        String result = FileReadTool.sliceByLines(content, 96, 10);

        assertTrue(result.startsWith("line96\n"));
        assertTrue(result.endsWith("line100\n"));
        assertFalse(result.contains("文件共"));
    }

    @Test
    void reportsOutOfRangeOffset() {
        String result = FileReadTool.sliceByLines(buildLines(10), 50, 5);
        assertEquals("[文件共 10 行，offset=50 超出范围]", result);
    }

    @Test
    void handlesEmptyAndNewlineOnlyContent() {
        assertEquals("", FileReadTool.sliceByLines("", null, null));
        assertEquals("\n", FileReadTool.sliceByLines("\n", null, null));
    }

    @Test
    void treatsInvalidOffsetAndLimitAsDefaults() {
        String content = buildLines(5);
        assertEquals(content, FileReadTool.sliceByLines(content, 0, -3));
        assertEquals(content, FileReadTool.sliceByLines(content, -1, null));
    }

    @Test
    void countsTrailingNewlineAsNoExtraLine() {
        String result = FileReadTool.sliceByLines("a\nb\n", null, 1);
        assertTrue(result.contains("文件共 2 行"));
        assertTrue(result.contains("offset=2"));
    }

    @Test
    void charCapStopsAtLineBoundary() {
        String content = buildWideLines(200, 1000);
        String result = FileReadTool.sliceByLines(content, null, null);

        assertTrue(result.startsWith("wide1y"));
        assertTrue(result.contains("本次显示第 1-120 行"));
        assertTrue(result.contains("offset=121"));
        assertFalse(result.contains("wide121y"));
    }

    @Test
    void charCapAppliesAfterOffset() {
        String content = buildWideLines(200, 1000);
        String result = FileReadTool.sliceByLines(content, 190, null);

        assertTrue(result.startsWith("wide190y"));
        assertTrue(result.contains("wide200y"));
        assertFalse(result.contains("文件共"));
    }

    @Test
    void hardCutsSingleOversizedLine() {
        String content = "x".repeat(200000);
        String result = FileReadTool.sliceByLines(content, null, null);

        assertTrue(result.startsWith("xxxxx"));
        assertTrue(result.contains("第 1 行超过 120000 字符，已截断该行"));
        assertTrue(result.contains("不建议继续读取"));
        assertEquals(120000, result.indexOf("\n\n[文件共"));
    }

    private String buildShortLines(int count) {
        StringBuilder text = new StringBuilder();
        for (int i = 1; i <= count; i++) {
            text.append('l').append(i).append('\n');
        }
        return text.toString();
    }

    private String buildWideLines(int count, int width) {
        StringBuilder text = new StringBuilder();
        for (int i = 1; i <= count; i++) {
            String prefix = "wide" + i;
            // 每行含换行符恰好 width 字符，便于精确断言字符上限的落点
            text.append(prefix).append("y".repeat(width - prefix.length() - 1)).append('\n');
        }
        return text.toString();
    }

    private String buildLines(int count) {
        StringBuilder text = new StringBuilder();
        for (int i = 1; i <= count; i++) {
            text.append("line").append(i).append('\n');
        }
        return text.toString();
    }
}
