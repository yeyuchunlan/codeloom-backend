package com.yeyuchunlan.codeloombackend.integration.cos;

import com.qcloud.cos.COSClient;
import com.qcloud.cos.model.DeleteObjectsRequest;
import com.qcloud.cos.model.ListObjectsRequest;
import com.qcloud.cos.model.ObjectListing;
import com.qcloud.cos.model.PutObjectRequest;
import com.qcloud.cos.model.PutObjectResult;
import com.yeyuchunlan.codeloombackend.integration.cos.CosClientConfig;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * COS对象存储管理器
 *
 * @author yupi
 */
@Component
@Slf4j
public class CosManager {

    @Resource
    private CosClientConfig cosClientConfig;

    @Resource
    private COSClient cosClient;

    /**
     * 上传对象
     *
     * @param key  唯一键
     * @param file 文件
     * @return 上传结果
     */
    public PutObjectResult putObject(String key, File file) {
        PutObjectRequest putObjectRequest = new PutObjectRequest(cosClientConfig.getBucket(), key, file);
        return cosClient.putObject(putObjectRequest);
    }

    /**
     * 上传文件到 COS 并返回访问 URL
     *
     * @param key  COS对象键（完整路径）
     * @param file 要上传的文件
     * @return 文件的访问URL，失败返回null
     */
    public String uploadFile(String key, File file) {
        String normalizedKey = normalizeKey(key);
        // 上传文件
        PutObjectResult result = putObject(normalizedKey, file);
        if (result != null) {
            // 构建访问URL
            String host = cosClientConfig.getHost();
            String normalizedHost = host.endsWith("/") ? host : host + "/";
            String url = normalizedHost + normalizedKey;
            log.info("文件上传COS成功: {} -> {}", file.getName(), url);
            return url;
        } else {
            log.error("文件上传COS失败，返回结果为空");
            return null;
        }
    }

    /**
     * 按前缀批量删除对象（分页，单批最多 1000 个）
     *
     * @param prefix 对象前缀，不带前导斜杠
     * @return 删除的对象数量
     */
    public int deleteByPrefix(String prefix) {
        String normalizedPrefix = normalizePrefix(prefix);
        if (normalizedPrefix.isEmpty()) {
            throw new IllegalArgumentException("COS 前缀不能为空");
        }
        int total = 0;
        String marker = null;
        while (true) {
            ListObjectsRequest listRequest = new ListObjectsRequest();
            listRequest.setBucketName(cosClientConfig.getBucket());
            listRequest.setPrefix(normalizedPrefix);
            listRequest.setMarker(marker);
            listRequest.setMaxKeys(1000);
            ObjectListing listing = cosClient.listObjects(listRequest);
            List<DeleteObjectsRequest.KeyVersion> keys = new ArrayList<>();
            listing.getObjectSummaries().forEach(summary ->
                    keys.add(new DeleteObjectsRequest.KeyVersion(summary.getKey())));
            if (!keys.isEmpty()) {
                DeleteObjectsRequest deleteRequest = new DeleteObjectsRequest(cosClientConfig.getBucket());
                deleteRequest.setKeys(keys);
                cosClient.deleteObjects(deleteRequest);
                total += keys.size();
            }
            if (!listing.isTruncated()) {
                break;
            }
            marker = listing.getNextMarker();
            if (marker == null || marker.isBlank()) {
                break;
            }
        }
        log.info("COS 前缀清理完成: prefix={}, deleted={}", normalizedPrefix, total);
        return total;
    }

    private String normalizeKey(String key) {
        String normalized = key.replace('\\', '/');
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        return normalized;
    }

    private String normalizePrefix(String prefix) {
        String normalized = normalizeKey(prefix);
        if (!normalized.endsWith("/")) {
            normalized = normalized + "/";
        }
        return normalized;
    }
}

