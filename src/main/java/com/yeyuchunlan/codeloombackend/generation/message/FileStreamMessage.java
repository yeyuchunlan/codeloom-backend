package com.yeyuchunlan.codeloombackend.generation.message;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * 写文件工具参数增量消息：data 为解码后的文件内容增量，path 为相对路径。
 */
@EqualsAndHashCode(callSuper = true)
@Data
@NoArgsConstructor
public class FileStreamMessage extends StreamMessage {

    private String id;

    private String path;

    private String data;

    public FileStreamMessage(String id, String path, String data) {
        super(StreamMessageTypeEnum.FILE_STREAM.getValue());
        this.id = id;
        this.path = path;
        this.data = data;
    }
}
