package com.sheepsolver.proxy.domain.model;

import com.sheepsolver.proxy.domain.enums.GameTrafficType;

/**
 * 一次游戏 HTTP 交互的采集结果
 *
 * @param trafficType          游戏流量类型
 * @param captureGeneration   牌局请求代际, 非牌局请求为 0
 * @param method               HTTP 请求方法
 * @param host                 请求主机
 * @param path                 请求路径
 * @param responseStatus       HTTP 响应状态码
 * @param requestContentType   请求内容类型
 * @param requestEncoding      请求内容编码
 * @param responseContentType  响应内容类型
 * @param responseEncoding     响应内容编码
 * @param requestBody          请求正文
 * @param responseBody         响应正文
 * @param requestSize          实际收到的请求正文大小
 * @param responseSize         实际收到的响应正文大小
 * @param requestTruncated     请求正文是否被截断
 * @param responseTruncated    响应正文是否被截断
 * @author Lunerith
 * @since 1.0.0
 */
public record TrafficCaptureResult(
        GameTrafficType trafficType,
        long captureGeneration,
        String method,
        String host,
        String path,
        int responseStatus,
        String requestContentType,
        String requestEncoding,
        String responseContentType,
        String responseEncoding,
        byte[] requestBody,
        byte[] responseBody,
        long requestSize,
        long responseSize,
        boolean requestTruncated,
        boolean responseTruncated
) {}