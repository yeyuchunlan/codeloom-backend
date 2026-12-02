package com.yeyuchunlan.codeloombackend.service;

public interface ScreenshotService {
    /**
     * 截图并上传cos服务
     * @param webUrl 网页URL
     * @param appId 应用 id
     * @return 截图图片的URL
     */
    String generateAndUploadScreenshot(String webUrl, long appId);
}
