package com.yeyuchunlan.codeloombackend.generation.stream;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WriteFileArgsStreamDecoderTest {

    private static List<WriteFileArgsStreamDecoder.Chunk> decode(String... chunks) {
        List<WriteFileArgsStreamDecoder.Chunk> out = new ArrayList<>();
        WriteFileArgsStreamDecoder decoder = new WriteFileArgsStreamDecoder(out::add);
        for (String chunk : chunks) {
            decoder.accept(chunk);
        }
        return out;
    }

    private static String contentOf(List<WriteFileArgsStreamDecoder.Chunk> chunks) {
        StringBuilder sb = new StringBuilder();
        for (WriteFileArgsStreamDecoder.Chunk chunk : chunks) {
            sb.append(chunk.data());
        }
        return sb.toString();
    }

    @Test
    void 完整JSON_解析出路径与内容() {
        List<WriteFileArgsStreamDecoder.Chunk> chunks = decode(
                "{\"relativeFilePath\":\"src/App.vue\",\"content\":\"<template></template>\"}");

        assertThat(chunks).isNotEmpty();
        assertThat(chunks).allMatch(chunk -> "src/App.vue".equals(chunk.path()));
        assertThat(contentOf(chunks)).isEqualTo("<template></template>");
    }

    @Test
    void 字段顺序相反_先内容后路径_仍能还原内容() {
        List<WriteFileArgsStreamDecoder.Chunk> chunks = decode(
                "{\"content\":\"hello world\",\"relativeFilePath\":\"a.txt\"}");

        assertThat(chunks).allMatch(chunk -> "a.txt".equals(chunk.path()));
        assertThat(contentOf(chunks)).isEqualTo("hello world");
    }

    @Test
    void 分片切在转义序列中间_正确解码() {
        String json = "{\"relativeFilePath\":\"a\\nb.txt\",\"content\":\"line1\\nline2\\t\\\"q\\\"\\\\\"}";
        String[] chunks = new String[json.length()];
        for (int i = 0; i < json.length(); i++) {
            chunks[i] = String.valueOf(json.charAt(i));
        }

        List<WriteFileArgsStreamDecoder.Chunk> result = decode(chunks);

        assertThat(result).allMatch(chunk -> "a\nb.txt".equals(chunk.path()));
        assertThat(contentOf(result)).isEqualTo("line1\nline2\t\"q\"\\");
    }

    @Test
    void Unicode转义分片_解码为中文与Emoji() {
        String json = "{\"relativeFilePath\":\"x.txt\",\"content\":\"\\u4f60\\u597d\\uD83D\\uDE00\"}";
        String[] chunks = new String[json.length()];
        for (int i = 0; i < json.length(); i++) {
            chunks[i] = String.valueOf(json.charAt(i));
        }

        List<WriteFileArgsStreamDecoder.Chunk> result = decode(chunks);

        assertThat(contentOf(result)).isEqualTo("你好😀");
    }

    @Test
    void 路径含Unicode转义_正确解码() {
        List<WriteFileArgsStreamDecoder.Chunk> chunks = decode(
                "{\"relativeFilePath\":\"\\u4e2d\\u6587.txt\",\"content\":\"ok\"}");

        assertThat(chunks).allMatch(chunk -> "中文.txt".equals(chunk.path()));
        assertThat(contentOf(chunks)).isEqualTo("ok");
    }

    @Test
    void 未知字段与嵌套对象_跳过且不影响内容解析() {
        String json = "{\"meta\":{\"a\":\"}\",\"b\":[1,2]},\"flag\":true,\"num\":123,"
                + "\"nested\":[{\"x\":\"\\\"\"}],\"relativeFilePath\":\"src/main.js\",\"content\":\"console.log(1)\"}";

        List<WriteFileArgsStreamDecoder.Chunk> chunks = decode(json);

        assertThat(chunks).allMatch(chunk -> "src/main.js".equals(chunk.path()));
        assertThat(contentOf(chunks)).isEqualTo("console.log(1)");
    }

    @Test
    void 未知字符串字段含转义引号_跳过且不干扰后续字段() {
        String json = "{\"other\":\"a\\\"b\\\\\",\"relativeFilePath\":\"f.txt\",\"content\":\"v\"}";

        List<WriteFileArgsStreamDecoder.Chunk> chunks = decode(json);

        assertThat(contentOf(chunks)).isEqualTo("v");
    }

    @Test
    void 空片段与null_被忽略() {
        List<WriteFileArgsStreamDecoder.Chunk> chunks = decode(null, "", "{\"relativeFilePath\":\"a\",\"content\":\"b\"}");

        assertThat(contentOf(chunks)).isEqualTo("b");
    }

    @Test
    void 非对象起始_不输出任何内容() {
        assertThat(decode("null")).isEmpty();
        assertThat(decode("  [1,2]")).isEmpty();
        assertThat(decode("oops{\"relativeFilePath\":\"a\",\"content\":\"b\"}")).isEmpty();
    }

    @Test
    void 对象结束后_后续片段被忽略() {
        List<WriteFileArgsStreamDecoder.Chunk> chunks = decode(
                "{\"relativeFilePath\":\"a\",\"content\":\"b\"}", "{\"relativeFilePath\":\"c\",\"content\":\"d\"}");

        assertThat(chunks).allMatch(chunk -> "a".equals(chunk.path()));
        assertThat(contentOf(chunks)).isEqualTo("b");
    }

    @Test
    void 内容分多片传入_按片输出且路径保持一致() {
        List<WriteFileArgsStreamDecoder.Chunk> chunks = decode(
                "{\"relativeFilePath\":\"p.txt\",\"content\":\"ab",
                "cd",
                "ef\"}");

        assertThat(chunks).allMatch(chunk -> "p.txt".equals(chunk.path()));
        assertThat(contentOf(chunks)).isEqualTo("abcdef");
        assertThat(chunks.stream().map(WriteFileArgsStreamDecoder.Chunk::data).filter(s -> !s.isEmpty()))
                .containsExactly("ab", "cd", "ef");
    }

    @Test
    void 只有路径没有内容_输出空数据块() {
        List<WriteFileArgsStreamDecoder.Chunk> chunks = decode("{\"relativeFilePath\":\"empty.txt\"}");

        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).path()).isEqualTo("empty.txt");
        assertThat(chunks.get(0).data()).isEmpty();
    }

    @Test
    void 空路径字符串_可以解析() {
        List<WriteFileArgsStreamDecoder.Chunk> chunks = decode(
                "{\"relativeFilePath\":\"\",\"content\":\"x\"}");

        assertThat(chunks).allMatch(chunk -> "".equals(chunk.path()));
        assertThat(contentOf(chunks)).isEqualTo("x");
    }

    @Test
    void 斜杠与特殊转义字符_正确解码() {
        String json = "{\"relativeFilePath\":\"a\",\"content\":\"a\\/b\\b\\f\\r\"}";

        List<WriteFileArgsStreamDecoder.Chunk> chunks = decode(json);

        assertThat(contentOf(chunks)).isEqualTo("a/b\b\f\r");
    }

    @Test
    void 路径前后的空白与换行_不影响解析() {
        String json = " \n { \n \"relativeFilePath\" : \"a.txt\" , \n \"content\" : \"v\" \n } ";

        List<WriteFileArgsStreamDecoder.Chunk> chunks = decode(json);

        assertThat(contentOf(chunks)).isEqualTo("v");
        assertThat(chunks).allMatch(chunk -> "a.txt".equals(chunk.path()));
    }
}
