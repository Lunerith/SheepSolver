package com.sheepsolver.board.infrastructure.properties;

import lombok.Getter;
import lombok.Setter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

/**
 * 牌面还原基础设施配置
 *
 * @author Lunerith
 * @since 1.0.0
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "sheep.board")
public class BoardProperties {

    // 静态地图缓存目录
    private Path mapCacheDirectory = Path.of(System.getProperty("user.home"), ".sheepsolver", "maps");

    // 静态地图备用加载地址
    private String mapBaseUrl = "https://cat-match-static.easygame2021.com/maps/";

    // 静态地图正文大小上限
    @Min(value = 1, message = "静态地图正文大小上限必须大于 0")
    private int maxMapBytes = 8 * 1024 * 1024;

    // 静态地图连接超时时间
    @Min(value = 1, message = "静态地图连接超时时间必须大于 0")
    @Max(value = 120_000, message = "静态地图连接超时时间不能超过 120000 毫秒")
    private int connectTimeoutMillis = 5_000;

    // 静态地图读取超时时间
    @Min(value = 1, message = "静态地图读取超时时间必须大于 0")
    @Max(value = 300_000, message = "静态地图读取超时时间不能超过 300000 毫秒")
    private int readTimeoutMillis = 10_000;
}
