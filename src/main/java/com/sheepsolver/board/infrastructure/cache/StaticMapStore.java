package com.sheepsolver.board.infrastructure.cache;

import com.sheepsolver.board.domain.utils.MapIdUtils;
import com.sheepsolver.board.infrastructure.properties.BoardProperties;
import com.sheepsolver.board.infrastructure.utils.StaticMapUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import static com.sheepsolver.board.infrastructure.constants.StaticMapConstants.MAP_FILE_SUFFIX;

/**
 * 负责静态地图缓存和备用加载
 *
 * @author Lunerith
 * @since 1.0.0
 */
@Component
@RequiredArgsConstructor
public class StaticMapStore {

    private final BoardProperties properties;

    /**
     * 保存代理捕获到的静态地图
     *
     * @param md5   地图标识
     * @param bytes 地图正文
     * @throws IOException 地图保存失败
     */
    public void save(String md5, byte[] bytes) throws IOException {
        md5 = MapIdUtils.normalize(md5);
        if (!StaticMapUtils.isValidMap(bytes)) throw new IOException("静态地图文件无效");

        Path directory = properties.getMapCacheDirectory();
        Files.createDirectories(directory);
        Path target = directory.resolve(md5 + MAP_FILE_SUFFIX);
        Path temporary = Files.createTempFile(directory, md5 + "-", ".tmp");
        try {
            Files.write(temporary, bytes);
            try { Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException exception) { Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temporary); }
    }

    /**
     * 读取静态地图, 缓存不存在时从备用地址加载
     *
     * @param md5 地图标识
     * @return 地图正文
     * @throws IOException 地图读取失败
     */
    public byte[] load(String md5) throws IOException {
        md5 = MapIdUtils.normalize(md5);
        Path file = properties.getMapCacheDirectory().resolve(md5 + MAP_FILE_SUFFIX);
        if (Files.isRegularFile(file) && Files.size(file) <= properties.getMaxMapBytes()) {
            byte[] cached = Files.readAllBytes(file);
            if (StaticMapUtils.isValidMap(cached)) return cached;
        }

        String baseUrl = properties.getMapBaseUrl().strip();
        if (!baseUrl.endsWith("/")) baseUrl += "/";
        HttpURLConnection connection = (HttpURLConnection) URI.create(baseUrl + md5 + MAP_FILE_SUFFIX).toURL().openConnection(Proxy.NO_PROXY);
        connection.setConnectTimeout(properties.getConnectTimeoutMillis());
        connection.setReadTimeout(properties.getReadTimeoutMillis());
        connection.setRequestMethod("GET");
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) throw new IOException("静态地图服务返回 HTTP " + connection.getResponseCode());
            byte[] bytes;
            try (InputStream input = connection.getInputStream()) { bytes = input.readNBytes(properties.getMaxMapBytes() + 1); }
            if (bytes.length > properties.getMaxMapBytes() || !StaticMapUtils.isValidMap(bytes)) throw new IOException("静态地图正文无效或超过大小限制");
            save(md5, bytes);
            return bytes;
        } finally { connection.disconnect(); }
    }

}
