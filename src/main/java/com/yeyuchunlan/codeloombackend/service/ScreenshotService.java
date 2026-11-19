package com.yeyuchunlan.codeloombackend.service;

public interface ScreenshotService {
    /**
     * 截图并上传cos服务
     * @param webUrl 网页URL
     * @return 截图图片的URL
     */
    String generateAndUploadScreenshot(String webUrl);
}
