package com.yeyuchunlan.codeloombackend.service;

/**
 * 网页截图服务。
 */
public interface ScreenshotService {
    /**
     * 对指定网页截图并上传至 COS。
     *
     * @param webUrl 网页 URL
     * @param appId  应用 ID
     * @return 截图图片的 URL
     */
    String generateAndUploadScreenshot(String webUrl, long appId);
}
