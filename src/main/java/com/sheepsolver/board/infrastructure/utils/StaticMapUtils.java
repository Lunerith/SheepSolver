package com.sheepsolver.board.infrastructure.utils;

import com.sheepsolver.board.domain.utils.MapIdUtils;
import lombok.experimental.UtilityClass;

import java.util.regex.Matcher;

import static com.sheepsolver.board.infrastructure.constants.StaticMapConstants.MAP_HEADER_SIZE;
import static com.sheepsolver.board.infrastructure.constants.StaticMapConstants.MAP_MAGIC;
import static com.sheepsolver.board.infrastructure.constants.StaticMapConstants.MAP_PATH_PATTERN;

/**
 * 静态地图输入校验工具
 *
 * @author Lunerith
 * @since 1.0.0
 */

@UtilityClass
public class StaticMapUtils {

    /**
     * 判断地图正文是否具有可解析的基础格式
     *
     * @param bytes 地图正文
     * @return 是否为有效地图正文
     */
    public boolean isValidMap(byte[] bytes) {
        return bytes != null && bytes.length >= MAP_HEADER_SIZE + 1 && hasMapMagic(bytes);
    }

    /**
     * 校验地图正文并报告具体格式错误
     *
     * @param bytes 地图正文
     */
    public void validateMap(byte[] bytes) {
        if (bytes == null || bytes.length < MAP_HEADER_SIZE + 1) throw new IllegalArgumentException(".map 文件过短");
        if (!hasMapMagic(bytes)) throw new IllegalArgumentException(".map 文件头不匹配");
    }

    /**
     * 从地图请求路径中提取地图标识
     *
     * @param path 地图请求路径
     * @return 规范化后的地图标识, 路径不匹配时返回 null
     */
    public String extractMapMd5(String path) {
        Matcher matcher = MAP_PATH_PATTERN.matcher(path == null ? "" : path);
        if (!matcher.matches()) return null;
        return MapIdUtils.normalize(matcher.group(1));
    }

    /**
     * 判断地图正文是否包含预期文件头
     *
     * @param bytes 地图正文
     * @return 是否包含地图文件头
     */
    private boolean hasMapMagic(byte[] bytes) {
        return bytes[0] == MAP_MAGIC.charAt(0)
                && bytes[1] == MAP_MAGIC.charAt(1)
                && bytes[2] == MAP_MAGIC.charAt(2)
                && bytes[3] == MAP_MAGIC.charAt(3);
    }
}
