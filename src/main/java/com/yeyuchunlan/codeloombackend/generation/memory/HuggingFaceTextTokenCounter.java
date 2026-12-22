package com.yeyuchunlan.codeloombackend.generation.memory;

import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

/**
 * 加载标准 Hugging Face tokenizer.json 统计文本 token 数。
 * <p>
 * 不应用特殊 token、截断和填充，只统计文本本身；关闭截断可避免超长文本被默认上限截短。
 */
public final class HuggingFaceTextTokenCounter implements TextTokenCounter {

    private static final Map<String, String> TOKENIZER_OPTIONS = Map.of(
            "addSpecialTokens", "false",
            "truncation", "false",
            "padding", "false");

    private final HuggingFaceTokenizer tokenizer;

    public HuggingFaceTextTokenCounter(InputStream tokenizerJson) throws IOException {
        this.tokenizer = HuggingFaceTokenizer.newInstance(tokenizerJson, TOKENIZER_OPTIONS);
    }

    @Override
    public int count(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return tokenizer.encode(text, false, false).getIds().length;
    }
}
