package com.sheepsolver.proxy.infrastructure.filter;

import com.sheepsolver.proxy.application.service.TrafficCaptureService;
import com.sheepsolver.proxy.domain.enums.GameTrafficType;
import com.sheepsolver.proxy.infrastructure.utils.GameTrafficUtils;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.http.HttpContent;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpObject;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.HttpResponse;
import io.netty.handler.codec.http.LastHttpContent;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.NullMarked;
import org.littleshoot.proxy.HttpFilters;
import org.littleshoot.proxy.HttpFiltersAdapter;
import org.littleshoot.proxy.HttpFiltersSourceAdapter;

/**
 * LittleProxy 游戏流量过滤器源
 *
 * @author Lunerith
 * @since 1.0.0
 */
@RequiredArgsConstructor
public final class LittleProxyTrafficFilterSource extends HttpFiltersSourceAdapter {

    private final int maxBodyBytes;
    private final TrafficCaptureService trafficCaptureService;

    /**
     * 为每个请求创建游戏流量过滤器
     *
     * @param originalRequest 原始 HTTP 请求
     * @param ctx             Netty 通道上下文
     * @return 当前请求的 HTTP 过滤器
     */
    @Override
    public HttpFilters filterRequest(@NonNull HttpRequest originalRequest, @NonNull ChannelHandlerContext ctx) {
        String method = originalRequest.method().name();
        String host = originalRequest.headers().get(HttpHeaderNames.HOST, "");
        String path = GameTrafficUtils.extractPath(originalRequest.uri());
        GameTrafficType trafficType = GameTrafficSelector.select(method, host, originalRequest.uri());

        if (trafficType == GameTrafficType.OTHER) return new HttpFiltersAdapter(originalRequest, ctx);
        long generation = trafficCaptureService.beginRequest(trafficType);
        TrafficCaptureContext captureContext = new TrafficCaptureContext(maxBodyBytes, generation, host, path, method, trafficType);

        return new HttpFiltersAdapter(originalRequest, ctx) {

            /**
             * 记录目标游戏请求的基本信息
             *
             * @param httpObject 当前 HTTP 对象
             * @return 不修改请求, 返回空响应
             */
            @Override
            public HttpResponse clientToProxyRequest(@NonNull HttpObject httpObject) {
                if (httpObject instanceof HttpRequest request) {
                    captureContext.recordRequest(request);
                }
                if (httpObject instanceof HttpContent content) captureContext.appendRequest(content);
                return null;
            }

            /**
             * 记录目标游戏响应的基本信息
             *
             * @param httpObject 当前 HTTP 对象
             * @return 原始 HTTP 对象
             */
            @Override
            public @NullMarked HttpObject serverToProxyResponse(HttpObject httpObject) {
                if (httpObject instanceof HttpResponse response) captureContext.recordResponse(response);

                if (httpObject instanceof HttpContent content) {
                    captureContext.appendResponse(content);
                    if (httpObject instanceof LastHttpContent) {
                        trafficCaptureService.accept(captureContext.complete());
                    }
                }

                return httpObject;
            }
        };
    }

}
