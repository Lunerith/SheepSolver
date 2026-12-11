package com.sheepsolver.proxy.infrastructure.properties;

import lombok.Getter;
import lombok.Setter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;
import org.springframework.stereotype.Component;

/**
 * 本地代理运行配置, 负责绑定并校验代理启动参数
 *
 * @author Lunerith
 * @since 1.0.0
 */

@Getter
@Setter
@Component
@Validated
@ConfigurationProperties(prefix = "sheep.proxy")
public class ProxyProperties {

    // 代理监听地址, 默认只允许本机访问
    @NotBlank(message = "代理监听地址不能为空")
    private String listenAddress = "127.0.0.1";

    // 代理监听端口, 必须使用有效的 TCP 端口范围
    @Min(value = 1, message = "代理监听端口不能小于 1")
    @Max(value = 65535, message = "代理监听端口不能大于 65535")
    private int listenPort = 8899;

    /** 单个请求或响应允许缓存的最大正文大小 */
    @Min(value = 1, message = "正文缓存大小必须大于 0")
    private int maxCaptureBodyBytes = 8 * 1024 * 1024;

    // 是否在代理启动时接管 Windows 当前用户的系统代理
    private boolean systemProxyEnabled = true;
}
