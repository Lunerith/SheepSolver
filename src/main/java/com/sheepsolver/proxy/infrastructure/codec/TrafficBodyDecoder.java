package com.sheepsolver.proxy.infrastructure.codec;

import com.sheepsolver.common.domain.exception.BusinessException;
import lombok.experimental.UtilityClass;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/**
 * HTTP 流量正文解码器
 *
 * @author Lunerith
 * @since 1.0.0
 */

@UtilityClass
public final class TrafficBodyDecoder {

    private static final int BUFFER_SIZE = 8192;

    /**
     * 根据 Content-Encoding 解码正文
     *
     * @param body             原始正文
     * @param contentEncoding  Content-Encoding 值
     * @param maxDecodedBytes  解码后允许的最大正文大小
     * @return 解码后的正文
     */
    public static byte[] decode(byte[] body, String contentEncoding, int maxDecodedBytes) {
        if (maxDecodedBytes <= 0) throw new BusinessException("TRAFFIC_BODY_DECODE_LIMIT", "正文解码大小必须大于 0");

        byte[] source = body == null ? new byte[0] : body;
        String encoding = contentEncoding == null ? "" : contentEncoding.strip().toLowerCase(Locale.ROOT);

        if (encoding.isBlank() || "identity".equals(encoding)) {
            if (source.length > maxDecodedBytes) throw new BusinessException("TRAFFIC_BODY_DECODE_LIMIT", "正文解码结果超过大小限制");
            return source.clone();
        }

        if (encoding.contains(",")) throw new BusinessException("TRAFFIC_BODY_DECODE_UNSUPPORTED", "暂不支持多层 Content-Encoding：" + encoding);
        try (InputStream input = createDecoder(source, encoding);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[BUFFER_SIZE];
            int total = 0;
            int length;

            while ((length = input.read(buffer)) >= 0) {
                if (length == 0) continue;
                if (total > maxDecodedBytes - length) throw new BusinessException("TRAFFIC_BODY_DECODE_LIMIT", "正文解码结果超过大小限制");

                output.write(buffer, 0, length);
                total += length;
            }
            return output.toByteArray();
        } catch (IOException exception) { throw new BusinessException("TRAFFIC_BODY_DECODE_FAILED", "解码 HTTP 正文失败", exception); }
    }

    /**
     * 创建指定编码的正文输入流
     *
     * @param body     原始正文
     * @param encoding 内容编码
     * @return 解码输入流
     * @throws IOException 不支持的内容编码
     */
    private static InputStream createDecoder(byte[] body, String encoding) throws IOException {
        InputStream input = new ByteArrayInputStream(body);

        return switch (encoding) {
            case "gzip", "x-gzip" -> new GZIPInputStream(input);
            case "deflate" -> new InflaterInputStream(input);
            default -> throw new BusinessException("TRAFFIC_BODY_DECODE_UNSUPPORTED", "不支持的 Content-Encoding：" + encoding);
        };
    }
}
