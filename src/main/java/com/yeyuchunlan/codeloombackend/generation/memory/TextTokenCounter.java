package com.yeyuchunlan.codeloombackend.generation.memory;

/**
 * 只负责一段文本如何切分成 token；消息结构开销由 {@link MessageTokenCountEstimator} 统一处理。
 */
public interface TextTokenCounter {

    int count(String text);
}
