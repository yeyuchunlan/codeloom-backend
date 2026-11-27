package com.yeyuchunlan.codeloombackend.manager;

import cn.hutool.core.date.LocalDateTimeUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpUtil;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.exception.ThrowUtils;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.File;

/**
 * 图片资源转存管理器
 * 将外部图片下载后上传到对象存储，统一走临时文件 -> COS 上传 -> 清理的流程
 */
@Component
@Slf4j
public class ImageAssetManager {

    /**
     * 图片在对象存储中的根路径
     */
    private static final String IMAGE_KEY_PREFIX = "/images";

    /**
     * 下载超时时间（毫秒）
     */
    private static final int DOWNLOAD_TIMEOUT = 60 * 1000;

    @Resource
    private CosManager cosManager;

    /**
     * 下载远程图片并转存到对象存储
     *
     * @param sourceUrl 图片远程地址
     * @param category  业务分类（photos / illustrations / logos）
     * @return 对象存储访问 URL
     */
    public String fetchAndUpload(String sourceUrl, String category) {
        ThrowUtils.throwIf(StrUtil.isBlank(sourceUrl), ErrorCode.PARAMS_ERROR, "图片地址不能为空");
        String suffix = resolveSuffix(sourceUrl);
        File tempFile = FileUtil.file(FileUtil.getTmpDirPath(),
                "image_" + IdUtil.fastSimpleUUID() + "." + suffix);
        try {
            HttpUtil.downloadFile(sourceUrl, tempFile, DOWNLOAD_TIMEOUT);
            String url = upload(tempFile, category, suffix);
            log.info("图片转存成功: {} -> {}", sourceUrl, url);
            return url;
        } finally {
            FileUtil.del(tempFile);
        }
    }

    /**
     * 上传本地文件到对象存储
     *
     * @param file     本地文件
     * @param category 业务分类（photos / illustrations / logos）
     * @param suffix   文件后缀（不含点）
     * @return 对象存储访问 URL
     */
    public String upload(File file, String category, String suffix) {
        String url = cosManager.uploadFile(buildKey(category, suffix), file);
        ThrowUtils.throwIf(StrUtil.isBlank(url), ErrorCode.OPERATION_ERROR, "图片上传对象存储失败");
        return url;
    }

    /**
     * 从 URL 推断文件后缀，无法识别时按 jpg 处理
     */
    private String resolveSuffix(String sourceUrl) {
        // 图片 CDN 的 URL 常带查询参数，取路径部分再取后缀
        String path = sourceUrl.split("\\?")[0];
        String suffix = FileUtil.getSuffix(path);
        if (StrUtil.isBlank(suffix) || suffix.length() > 5) {
            return "jpg";
        }
        return suffix;
    }

    /**
     * 生成对象存储键，日期分目录风格与截图保持一致
     */
    private String buildKey(String category, String suffix) {
        String datePath = LocalDateTimeUtil.format(LocalDateTimeUtil.now(), "yyyy/MM/dd");
        return String.format("%s/%s/%s/%s.%s",
                IMAGE_KEY_PREFIX, category, datePath,
                IdUtil.fastSimpleUUID().substring(0, 8), suffix);
    }
}