package com.sheepsolver.proxy.infrastructure.filter;

import com.sheepsolver.proxy.domain.enums.GameTrafficType;
import com.sheepsolver.proxy.domain.model.TrafficCaptureResult;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.http.HttpContent;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.HttpResponse;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

import java.io.ByteArrayOutputStream;

/**
 * 单次 HTTP 交互正文采集上下文
 *
 * @author Lunerith
 * @since 1.0.0
 */

@RequiredArgsConstructor
public final class TrafficCaptureContext {

    private long requestSize;
    private long responseSize;
    private int responseStatus;
    private final int maxBodyBytes;
    private final long captureGeneration;
    private boolean requestTruncated;
    private boolean responseTruncated;
    private String responseEncoding = "";
    private String responseContentType = "";
    private final ByteArrayOutputStream requestBody = new ByteArrayOutputStream();
    private final ByteArrayOutputStream responseBody = new ByteArrayOutputStream();

    @NonNull private final String host;
    @NonNull private final String path;
    @NonNull private final String method;
    @NonNull private final GameTrafficType trafficType;

    private String requestEncoding = "";
    private String requestContentType = "";

    /**
     * 记录请求正文
     *
     * @param content HTTP 内容对象
     */
    public void appendRequest(HttpContent content) {
        int length = content.content().readableBytes();
        requestSize += length;
        append(requestBody, content.content(), length, true);
    }

    /**
     * 记录请求头信息
     *
     * @param request HTTP 请求对象
     */
    public void recordRequest(HttpRequest request) {
        requestContentType = request.headers().get(HttpHeaderNames.CONTENT_TYPE, "");
        requestEncoding = request.headers().get(HttpHeaderNames.CONTENT_ENCODING, "");
    }

    /**
     * 记录响应头信息
     *
     * @param response HTTP 响应对象
     */
    public void recordResponse(HttpResponse response) {
        responseStatus = response.status().code();
        responseContentType = response.headers().get(HttpHeaderNames.CONTENT_TYPE, "");
        responseEncoding = response.headers().get(HttpHeaderNames.CONTENT_ENCODING, "");
    }

    /**
     * 记录响应正文
     *
     * @param content HTTP 内容对象
     */
    public void appendResponse(HttpContent content) {
        int length = content.content().readableBytes();
        responseSize += length;
        append(responseBody, content.content(), length, false);
    }

    /**
     * 创建本次 HTTP 交互采集结果
     *
     * @return 采集结果
     */
    public TrafficCaptureResult complete() {
        return new TrafficCaptureResult(
                trafficType,
                captureGeneration,
                method,
                host,
                path,
                responseStatus,
                requestContentType,
                requestEncoding,
                responseContentType,
                responseEncoding,
                requestBody.toByteArray(),
                responseBody.toByteArray(),
                requestSize,
                responseSize,
                requestTruncated,
                responseTruncated
        );
    }

    /**
     * 向有限大小的正文缓存写入内容
     *
     * @param target      正文缓存
     * @param source      Netty 字节缓冲区
     * @param length      当前内容长度
     * @param isRequest   是否为请求正文
     */
    private void append(ByteArrayOutputStream target, ByteBuf source, int length, boolean isRequest) {
        if (length == 0) return;

        int remaining = maxBodyBytes - target.size();
        int copied = Math.min(Math.max(remaining, 0), length);
        if (copied > 0) {
            byte[] bytes = new byte[copied];
            source.getBytes(source.readerIndex(), bytes);
            target.writeBytes(bytes);
        }

        if (copied < length) {
            if (isRequest) requestTruncated = true;
            else responseTruncated = true;
        }
    }
}
