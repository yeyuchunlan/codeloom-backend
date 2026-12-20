package com.yeyuchunlan.codeloombackend.integration.cos;

import com.qcloud.cos.COSClient;
import com.qcloud.cos.model.COSObjectSummary;
import com.qcloud.cos.model.DeleteObjectsRequest;
import com.qcloud.cos.model.ListObjectsRequest;
import com.qcloud.cos.model.ObjectListing;
import com.qcloud.cos.model.PutObjectRequest;
import com.qcloud.cos.model.PutObjectResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.File;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CosManagerTest {

    private CosManager cosManager;
    private CosClientConfig config;
    private COSClient cosClient;

    @BeforeEach
    void setUp() {
        cosManager = new CosManager();
        config = new CosClientConfig();
        config.setBucket("test-bucket");
        config.setHost("https://cos.example.com");
        cosClient = mock(COSClient.class);
        ReflectionTestUtils.setField(cosManager, "cosClientConfig", config);
        ReflectionTestUtils.setField(cosManager, "cosClient", cosClient);
    }

    private static COSObjectSummary summary(String key) {
        COSObjectSummary summary = mock(COSObjectSummary.class);
        when(summary.getKey()).thenReturn(key);
        return summary;
    }

    private static ObjectListing listing(List<COSObjectSummary> summaries, boolean truncated, String nextMarker) {
        ObjectListing listing = mock(ObjectListing.class);
        when(listing.getObjectSummaries()).thenReturn(summaries);
        when(listing.isTruncated()).thenReturn(truncated);
        when(listing.getNextMarker()).thenReturn(nextMarker);
        return listing;
    }

    @Test
    void uploadFile_上传成功_规范化key并拼接URL() {
        File file = new File("a.txt");
        when(cosClient.putObject(any(PutObjectRequest.class))).thenReturn(new PutObjectResult());

        String url = cosManager.uploadFile("/apps\\1/cover.jpg", file);

        assertThat(url).isEqualTo("https://cos.example.com/apps/1/cover.jpg");
        ArgumentCaptor<PutObjectRequest> captor = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(cosClient).putObject(captor.capture());
        assertThat(captor.getValue().getKey()).isEqualTo("apps/1/cover.jpg");
        assertThat(captor.getValue().getBucketName()).isEqualTo("test-bucket");
    }

    @Test
    void uploadFile_host带结尾斜杠_不产生双斜杠() {
        config.setHost("https://cos.example.com/");
        when(cosClient.putObject(any(PutObjectRequest.class))).thenReturn(new PutObjectResult());

        String url = cosManager.uploadFile("a.jpg", new File("a.jpg"));

        assertThat(url).isEqualTo("https://cos.example.com/a.jpg");
    }

    @Test
    void uploadFile_上传结果为空_返回null() {
        when(cosClient.putObject(any(PutObjectRequest.class))).thenReturn(null);

        String url = cosManager.uploadFile("a.jpg", new File("a.jpg"));

        assertThat(url).isNull();
    }

    @Test
    void deleteByPrefix_空前缀或纯斜杠_抛异常且不发起请求() {
        for (String prefix : List.of("", "/", "///")) {
            assertThatThrownBy(() -> cosManager.deleteByPrefix(prefix))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("COS 前缀不能为空");
        }
        verify(cosClient, never()).listObjects(any(ListObjectsRequest.class));
        verify(cosClient, never()).deleteObjects(any(DeleteObjectsRequest.class));
    }

    @Test
    void deleteByPrefix_单页删除_规范化前缀并返回删除数() {
        ObjectListing listing = listing(List.of(summary("apps/1/a.jpg"), summary("apps/1/b.jpg")), false, null);
        when(cosClient.listObjects(any(ListObjectsRequest.class))).thenReturn(listing);

        int deleted = cosManager.deleteByPrefix("/apps\\1");

        assertThat(deleted).isEqualTo(2);
        ArgumentCaptor<ListObjectsRequest> listCaptor = ArgumentCaptor.forClass(ListObjectsRequest.class);
        verify(cosClient).listObjects(listCaptor.capture());
        assertThat(listCaptor.getValue().getPrefix()).isEqualTo("apps/1/");
        assertThat(listCaptor.getValue().getBucketName()).isEqualTo("test-bucket");
        assertThat(listCaptor.getValue().getMaxKeys()).isEqualTo(1000);
        ArgumentCaptor<DeleteObjectsRequest> deleteCaptor = ArgumentCaptor.forClass(DeleteObjectsRequest.class);
        verify(cosClient).deleteObjects(deleteCaptor.capture());
        assertThat(deleteCaptor.getValue().getBucketName()).isEqualTo("test-bucket");
        assertThat(deleteCaptor.getValue().getKeys()).hasSize(2);
        assertThat(deleteCaptor.getValue().getKeys().get(0).getKey()).isEqualTo("apps/1/a.jpg");
    }

    @Test
    void deleteByPrefix_分页删除_按nextMarker继续() {
        ObjectListing first = listing(List.of(summary("apps/1/a")), true, "marker-1");
        ObjectListing second = listing(List.of(summary("apps/1/b"), summary("apps/1/c")), false, null);
        when(cosClient.listObjects(any(ListObjectsRequest.class))).thenReturn(first, second);

        int deleted = cosManager.deleteByPrefix("apps/1/");

        assertThat(deleted).isEqualTo(3);
        ArgumentCaptor<ListObjectsRequest> listCaptor = ArgumentCaptor.forClass(ListObjectsRequest.class);
        verify(cosClient, times(2)).listObjects(listCaptor.capture());
        assertThat(listCaptor.getAllValues().get(0).getPrefix()).isEqualTo("apps/1/");
        assertThat(listCaptor.getAllValues().get(0).getMarker()).isNull();
        assertThat(listCaptor.getAllValues().get(1).getMarker()).isEqualTo("marker-1");
        verify(cosClient, times(2)).deleteObjects(any(DeleteObjectsRequest.class));
    }

    @Test
    void deleteByPrefix_列表为空_不调用删除() {
        ObjectListing emptyListing = listing(List.of(), false, null);
        when(cosClient.listObjects(any(ListObjectsRequest.class))).thenReturn(emptyListing);

        int deleted = cosManager.deleteByPrefix("apps/1");

        assertThat(deleted).isZero();
        verify(cosClient, never()).deleteObjects(any(DeleteObjectsRequest.class));
    }

    @Test
    void deleteByPrefix_截断但无nextMarker_停止分页() {
        ObjectListing truncatedListing = listing(List.of(summary("apps/1/a")), true, "  ");
        when(cosClient.listObjects(any(ListObjectsRequest.class))).thenReturn(truncatedListing);

        int deleted = cosManager.deleteByPrefix("apps/1");

        assertThat(deleted).isEqualTo(1);
        verify(cosClient, times(1)).listObjects(any(ListObjectsRequest.class));
    }
}
