package com.sheepsolver.proxy.domain.model;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

/**
 * 本地代理监听端点
 *
 * @param address 监听地址
 * @param port    监听端口
 *
 * @author Lunerith
 * @since 1.0.0
 */
public record ProxyEndpoint(@NotBlank String address, @Min(1) @Max(65535) int port) {

    /**
     * 规范化代理监听地址
     */
    public ProxyEndpoint { address = address.trim(); }
}
