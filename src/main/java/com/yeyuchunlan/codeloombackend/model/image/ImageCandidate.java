package com.yeyuchunlan.codeloombackend.model.image;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 搜图候选（编排层内部使用，不直接返回给模型）
 * origUrl 用于转存，thumbnailUrl 用于视觉重排看图。
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ImageCandidate {

    /**
     * 原始标题
     */
    private String title;

    /**
     * 原图地址（转存目标）
     */
    private String origUrl;

    /**
     * 缩略图地址（视觉重排用；无独立缩略图时与 origUrl 相同）
     */
    private String thumbnailUrl;

    /**
     * 原图宽度（未知为 0，跳过尺寸过滤）
     */
    private int width;

    /**
     * 原图高度（未知为 0，跳过尺寸过滤）
     */
    private int height;

    /**
     * 图源：pixabay / tencent（转存失败时用于区分是否可降级缩略图）
     */
    private String source;
}