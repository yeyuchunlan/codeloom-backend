package com.yeyuchunlan.codeloombackend.core.handler;

import cn.hutool.json.JSONUtil;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WriteFileArgsStreamDecoderTest {

    private record Collected(List<WriteFileArgsStreamDecoder.Chunk> chunks) {
        String path() {
            return chunks.isEmpty() ? null : chunks.get(0).path();
        }

        String content() {
            StringBuilder sb = new StringBuilder();
            chunks.forEach(chunk -> sb.append(chunk.data()));
            return sb.toString();
        }
    }

    private Collected decode(String json, int chunkSize) {
        List<WriteFileArgsStreamDecoder.Chunk> chunks = new ArrayList<>();
        WriteFileArgsStreamDecoder decoder = new WriteFileArgsStreamDecoder(chunks::add);
        for (int i = 0; i < json.length(); i += chunkSize) {
            decoder.accept(json.substring(i, Math.min(json.length(), i + chunkSize)));
        }
        return new Collected(chunks);
    }

    private String sampleJson(String path, String content) {
        return JSONUtil.createObj()
                .set("relativeFilePath", path)
                .set("content", content)
                .toString();
    }

    private String roundTripData(WriteFileArgsStreamDecoder.Chunk chunk) {
        String message = JSONUtil.toJsonStr(Map.of(
                "type", "file_stream",
                "id", "call_1",
                "path", chunk.path(),
                "data", chunk.data()));
        String transported = new String(message.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
        return JSONUtil.parseObj(transported).getStr("data");
    }

    @Test
    void decodesWholeJsonInOneChunk() {
        String content = "<template>\n  <div class=\"app\">hi</div>\n</template>";
        Collected result = decode(sampleJson("src/App.vue", content), Integer.MAX_VALUE);

        assertEquals("src/App.vue", result.path());
        assertEquals("", result.chunks().get(0).data());
        assertEquals(content, result.content());
    }

    @Test
    void decodesWhenSplitAtEveryPossibleBoundary() {
        String path = "src/components/Sidebar.vue";
        String content = "line1\nline2\t\"quoted\" \\back\\slash / 中文 \uD83D\uDE00\n" + "x".repeat(32);
        String json = sampleJson(path, content);
        String expected = JSONUtil.parseObj(json).getStr("content");

        for (int split = 0; split <= json.length(); split++) {
            List<WriteFileArgsStreamDecoder.Chunk> chunks = new ArrayList<>();
            WriteFileArgsStreamDecoder decoder = new WriteFileArgsStreamDecoder(chunks::add);
            decoder.accept(json.substring(0, split));
            decoder.accept(json.substring(split));
            StringBuilder joined = new StringBuilder();
            chunks.forEach(chunk -> joined.append(roundTripData(chunk)));
            assertEquals(path, chunks.get(0).path(), "split=" + split);
            assertEquals(expected, joined.toString(), "split=" + split);
        }
    }

    @Test
    void keepsSurrogatePairIntactWhenSplitBetweenEscapes() {
        String json = "{\"relativeFilePath\":\"src/e.vue\",\"content\":\"\\u4e2d\\uD83D\\uDE00 tail\"}";
        String expected = JSONUtil.parseObj(json).getStr("content");

        for (int split = 0; split <= json.length(); split++) {
            List<WriteFileArgsStreamDecoder.Chunk> chunks = new ArrayList<>();
            WriteFileArgsStreamDecoder decoder = new WriteFileArgsStreamDecoder(chunks::add);
            decoder.accept(json.substring(0, split));
            decoder.accept(json.substring(split));
            StringBuilder joined = new StringBuilder();
            chunks.forEach(chunk -> joined.append(roundTripData(chunk)));

            assertEquals("src/e.vue", chunks.get(0).path(), "split=" + split);
            assertEquals(expected, joined.toString(), "split=" + split);
        }
    }

    @Test
    void decodesCharacterByCharacter() {
        String content = "a\nb\"c\\d\u4e2d\u6587";
        String json = sampleJson("src/main.js", content);
        Collected result = decode(json, 1);

        assertEquals("src/main.js", result.path());
        assertEquals(JSONUtil.parseObj(json).getStr("content"), result.content());
    }

    @Test
    void decodesUnicodeEscapesSplitAcrossChunks() {
        String json = "{\"relativeFilePath\":\"src/a.vue\",\"content\":\"\\u4e2d\\u6587\\uD83D\\uDE00\"}";
        List<WriteFileArgsStreamDecoder.Chunk> chunks = new ArrayList<>();
        WriteFileArgsStreamDecoder decoder = new WriteFileArgsStreamDecoder(chunks::add);
        decoder.accept(json.substring(0, json.indexOf("\\u4e2d") + 2));
        decoder.accept("4e");
        decoder.accept("2d");
        decoder.accept(json.substring(json.indexOf("\\u4e2d") + 6));

        StringBuilder joined = new StringBuilder();
        chunks.forEach(chunk -> joined.append(chunk.data()));
        assertEquals("src/a.vue", chunks.get(0).path());
        assertEquals("中文\uD83D\uDE00", joined.toString());
    }

    @Test
    void handlesContentBeforePathAndIgnoresUnknownFields() {
        String json = "{\n  \"content\": \"hello\\\\world\\n\",\n  \"unknown\": {\"a\": \"b\"},\n  \"extra\": 1,\n  \"relativeFilePath\": \"src/b.vue\"\n}";
        Collected result = decode(json, 3);

        assertEquals("src/b.vue", result.path());
        assertEquals("hello\\world\n", result.content());
    }

    @Test
    void ignoresTrailingTextAfterObject() {
        String json = sampleJson("src/c.vue", "body") + " trailing";
        Collected result = decode(json, 4);

        assertEquals("src/c.vue", result.path());
        assertEquals("body", result.content());
        assertTrue(result.chunks().size() >= 2);
    }
}
