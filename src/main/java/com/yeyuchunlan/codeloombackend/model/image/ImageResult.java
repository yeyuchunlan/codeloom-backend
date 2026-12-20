package com.yeyuchunlan.codeloombackend.model.image;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 图片搜索结果（照片 / 插画通用）。
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ImageResult {

    /**
     * 图片标题（用于工具展示和模型理解内容）
     */
    private String title;

    /**
     * 图片远程地址
     */
    private String url;

    /**
     * 方向：landscape / portrait / unknown（图源无宽高时）
     */
    private String orientation;
}