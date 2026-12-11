package com.sheepsolver.board.infrastructure.constants;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.util.regex.Pattern;

/**
 * 静态地图基础设施常量
 *
 * @author Lunerith
 * @since 1.0.0
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class StaticMapConstants {

    // 地图文件头长度
    public static final int MAP_HEADER_SIZE = 21;

    // 地图文件头标识
    public static final String MAP_MAGIC = ".map";

    // 地图文件后缀
    public static final String MAP_FILE_SUFFIX = ".map";

    // 地图请求路径格式
    public static final Pattern MAP_PATH_PATTERN = Pattern.compile("/maps/([a-f0-9]{32})\\.map", Pattern.CASE_INSENSITIVE);
}
