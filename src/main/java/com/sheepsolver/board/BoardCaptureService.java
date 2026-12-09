package com.sheepsolver.board;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 接收代理捕获到的 map_info_ex 响应，解压并还原完整牌局。 */
@Slf4j
@Service
public class BoardCaptureService {

    private static final Path MAP_CACHE_DIRECTORY = Path.of(System.getProperty("user.home"), ".sheepsolver", "maps");
    private static final Pattern MAP_PATH = Pattern.compile(
            "cat-match-static\\.easygame2021\\.com/maps/([a-f0-9]{32})\\.map", Pattern.CASE_INSENSITIVE);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final MapLoader mapLoader;
    private final BlockingQueue<CapturedMatch> capturedMatches = new LinkedBlockingQueue<>();
    private final ExecutorService worldCaptureExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "sheep-world-board-capture");
        thread.setDaemon(true);
        return thread;
    });
    private volatile String lastCaptureId;
    private volatile PendingWorld pendingWorld;
    private final Object captureLock = new Object();
    private long captureGeneration;
    public record CaptureEvent(long generation, CapturedMatch.MatchMode mode) {}
    public record CaptureError(long generation, String message) {}
    private volatile Consumer<CaptureEvent> captureStartListener = ignored -> {};
    private volatile Consumer<CaptureError> captureErrorListener = ignored -> {};

    public void setCaptureStartListener(Consumer<CaptureEvent> listener) {
        captureStartListener = listener == null ? ignored -> {} : listener;
    }

    public void setCaptureErrorListener(Consumer<CaptureError> listener) {
        captureErrorListener = listener == null ? ignored -> {} : listener;
    }

    public long beginCapture(CapturedMatch.MatchMode mode) {
        long generation;
        synchronized (captureLock) {
            generation = ++captureGeneration;
            pendingWorld = null;
            lastCaptureId = null;
            capturedMatches.clear();
        }
        captureStartListener.accept(new CaptureEvent(generation, mode));
        return generation;
    }

    public boolean isCurrentCapture(long generation) {
        synchronized (captureLock) { return generation == captureGeneration; }
    }

    public void reportCaptureError(long generation, String message) {
        if (isCurrentCapture(generation)) {
            log.warn("{}", message);
            captureErrorListener.accept(new CaptureError(generation, message));
        }
    }

    @FunctionalInterface
    interface MapLoader { byte[] load(String md5) throws IOException; }

    public BoardCaptureService() { this(BoardCaptureService::loadMap); }

    BoardCaptureService(MapLoader mapLoader) { this.mapLoader = mapLoader; }

    public void acceptMapInfoResponse(String responseJson) {
        acceptMapInfoResponse(responseJson, beginCapture(CapturedMatch.MatchMode.DAILY));
    }

    public void acceptMapInfoResponse(String responseJson, long generation) {
        if (!isCurrentCapture(generation)) return;
        try {
            JsonNode response = objectMapper.readTree(responseJson);
            if (response.path("err_code").asInt(-1) != 0) {
                reportCaptureError(generation, "普通关卡返回错误码：" + response.path("err_code").asInt(-1));
                return;
            }
            JsonNode data = response.path("data");
            String compressedMatchData = data.path("match_data").asText(null);
            if (compressedMatchData == null || compressedMatchData.isBlank()) {
                startSeededMatch(data, false, generation);
                return;
            }

            String decoded = LzString.decompressFromUtf16(compressedMatchData);
            if (decoded == null || decoded.isBlank()) {
                reportCaptureError(generation, "普通关卡牌面解压失败");
                return;
            }

            JsonNode levelsNode = objectMapper.readTree(decoded);
            if (!levelsNode.isArray() || levelsNode.isEmpty()) {
                reportCaptureError(generation, "普通关卡响应中没有关卡数组");
                return;
            }

            JsonNode mapMd5 = data.path("map_md5");
            List<GameLevel> levels = new ArrayList<>();
            for (int levelIndex = 0; levelIndex < levelsNode.size(); levelIndex++) {
                JsonNode levelNode = levelsNode.get(levelIndex);
                JsonNode blockNodes = levelNode.path("gameState").path("allBlockRuntimeData");
                if (!blockNodes.isArray() || blockNodes.isEmpty()) continue;

                List<GameCard> cards = new ArrayList<>(blockNodes.size());
                for (int cardIndex = 0; cardIndex < blockNodes.size(); cardIndex++) {
                    JsonNode block = blockNodes.get(cardIndex);
                    int layer = requiredInt(block, "layerNum");
                    int x = requiredInt(block, "colNum");
                    int y = requiredInt(block, "rowNum");
                    int type = requiredInt(block, "type");
                    cards.add(new GameCard(cardIndex, "%d-%d-%d".formatted(layer, x, y), layer, x, y, type,
                            block.path("moldType").asInt(1), block.path("metaType").asInt(0),
                            block.path("metaData").asInt(0)));
                }

                String levelMd5 = mapMd5.isArray() && levelIndex < mapMd5.size()
                        ? mapMd5.get(levelIndex).asText("") : "";
                levels.add(new GameLevel(levelIndex + 1, levelNode.path("levelKey").asInt(levelIndex + 1),
                        levelMd5, cards));
            }
            if (levels.isEmpty()) {
                reportCaptureError(generation, "普通关卡响应中没有可识别的牌面数据");
                return;
            }

            String signature = sha256(decoded.getBytes(StandardCharsets.UTF_8));
            CapturedMatch match = new CapturedMatch(signature.substring(0, 12), Instant.now(), levels, CapturedMatch.MatchMode.DAILY, generation);
            synchronized (captureLock) {
                if (generation != captureGeneration || signature.equals(lastCaptureId)) return;
                lastCaptureId = signature;
                capturedMatches.offer(match);
            }
            log.info("完整牌局已解析：{} 关，共 {} 张牌", levels.size(),
                    levels.stream().mapToInt(level -> level.cards().size()).sum());
        } catch (Exception e) {
            reportCaptureError(generation, "解析普通关卡失败：" + e.getMessage());
            log.debug("牌局解析异常", e);
        }
    }

    public CapturedMatch pollCapturedMatch() {
        return capturedMatches.poll();
    }

    /** 接收大世界 game_start；该版本响应直接带有 map_seed，可立即开始还原。 */
    public void acceptWorldGameStartResponse(String responseJson) {
        acceptWorldGameStartResponse(responseJson, beginCapture(CapturedMatch.MatchMode.WORLD));
    }

    public void acceptWorldGameStartResponse(String responseJson, long generation) {
        if (!isCurrentCapture(generation)) return;
        try {
            JsonNode response = objectMapper.readTree(responseJson);
            if (response.path("err_code").asInt(-1) != 0) {
                reportCaptureError(generation, "大世界返回错误码：" + response.path("err_code").asInt(-1));
                return;
            }
            JsonNode data = response.path("data");
            String runtimeMatchData = data.path("match_data").asText("");
            if (!runtimeMatchData.isBlank()) {
                reportCaptureError(generation, "大世界包含尚未支持的运行时牌面，已停止还原");
                return;
            }
            startSeededMatch(data, true, generation);
        } catch (Exception e) {
            reportCaptureError(generation, "解析大世界失败：" + e.getMessage());
        }
    }

    private void startSeededMatch(JsonNode data, boolean world, long generation) {
        String mode = world ? "大世界" : "普通关卡";
        if (data.path("need_seed").asBoolean(false)) {
            reportCaptureError(generation, mode + "需要额外的种子请求，当前尚不支持恢复");
            return;
        }
        JsonNode maps = data.path("map_md5");
        List<String> mapMd5 = new ArrayList<>();
        if (maps.isArray()) for (JsonNode value : maps) {
            if (!value.isTextual() || !value.asText().matches("(?i)[a-f0-9]{32}")) {
                reportCaptureError(generation, mode + "地图标识无效，已停止还原");
                return;
            }
            mapMd5.add(value.asText().toLowerCase(java.util.Locale.ROOT));
        }
        int[] seed = parseSeed(data.path("map_seed"));
        if (mapMd5.isEmpty() || seed == null || Arrays.stream(seed).allMatch(value -> value == 0)) {
            reportCaptureError(generation, mode + "缺少有效地图标识或种子，无法还原牌面");
            return;
        }
        PendingWorld pending = new PendingWorld(mapMd5, seed, Instant.now(), world, generation);
        synchronized (captureLock) {
            if (generation != captureGeneration) return;
            pendingWorld = pending;
        }
        log.info("收到{}牌局信息：{} 张地图，种子已下发，正在还原牌面", mode, mapMd5.size());
        worldCaptureExecutor.execute(() -> buildWorldMatch(pending));
    }

    /** 缓存代理收到的静态地图；HTTP 304 时由 CDN 无缓存请求补齐内容。 */
    public void acceptWorldMapResponse(String requestLabel, int statusCode, byte[] responseBody) {
        Matcher matcher = MAP_PATH.matcher(requestLabel);
        if (!matcher.find()) return;
        String md5 = matcher.group(1).toLowerCase();
        if (statusCode == 200 && isMapFile(responseBody)) {
            try {
                Files.createDirectories(MAP_CACHE_DIRECTORY);
                Files.write(mapFile(md5), responseBody);
            } catch (IOException e) {
                log.warn("大世界地图缓存失败（{}）：{}", md5, e.getMessage());
            }
        }
        PendingWorld pending = pendingWorld;
        if (pending != null && pending.mapMd5.contains(md5)) {
            worldCaptureExecutor.execute(() -> buildWorldMatch(pending));
        }
    }

    private void buildWorldMatch(PendingWorld pending) {
        if (pending.completed.get() || !pending.building.compareAndSet(false, true)) return;
        try {
            List<java.util.Map.Entry<String, WorldMapDecoder.DecodedMap>> decodedMaps = new ArrayList<>();
            for (int mapIndex = 0; mapIndex < pending.mapMd5.size(); mapIndex++) {
                String md5 = pending.mapMd5.get(mapIndex);
                try {
                    byte[] bytes = mapLoader.load(md5);
                    WorldMapDecoder.DecodedMap decoded = WorldMapDecoder.decode(bytes, pending.seed, pending.world && mapIndex > 0);
                    if (!decoded.cards().isEmpty()) {
                        decodedMaps.add(java.util.Map.entry(md5, decoded));
                    }
                } catch (Exception e) {
                    log.debug("大世界地图暂不可用（{}）：{}", md5, e.getMessage());
                }
            }
            if (decodedMaps.size() != pending.mapMd5.size()) {
                throw new IOException("只还原到 " + decodedMaps.size() + "/" + pending.mapMd5.size()
                        + " 张地图，暂不提交不完整的牌局");
            }
            String signature = sha256(((pending.world ? "world:" : "daily:") + String.join(",", pending.mapMd5) + ":" + Arrays.toString(pending.seed))
                    .getBytes(StandardCharsets.UTF_8));
            List<GameLevel> levels = new ArrayList<>(decodedMaps.size());
            for (int i = 0; i < decodedMaps.size(); i++) {
                java.util.Map.Entry<String, WorldMapDecoder.DecodedMap> entry = decodedMaps.get(i);
                WorldMapDecoder.DecodedMap map = entry.getValue();
                levels.add(new GameLevel(i + 1, map.levelKey(), entry.getKey(), map.cards(), map.lightningConfig()));
            }
            CapturedMatch match = new CapturedMatch(signature.substring(0, 12), pending.capturedAt, levels,
                    pending.world ? CapturedMatch.MatchMode.WORLD : CapturedMatch.MatchMode.DAILY, pending.generation);
            synchronized (captureLock) {
                if (pendingWorld != pending || pending.generation != captureGeneration) return;
                if (!signature.equals(lastCaptureId)) {
                    lastCaptureId = signature;
                    capturedMatches.offer(match);
                }
                pending.completed.set(true);
            }
            int totalCards = levels.stream().mapToInt(level -> level.cards().size()).sum();
            String levelSummary = levels.stream()
                    .map(level -> "第 %d 关 %d 张".formatted(level.levelIndex(), level.cards().size()))
                    .collect(java.util.stream.Collectors.joining("，"));
            String lightningSummary = levels.stream().filter(level -> level.lightningConfig() != null)
                    .map(level -> "第 %d 关闪电阈值 %d/牌型 %d/衔接初始掉电 %d 张".formatted(level.levelIndex(),
                            level.lightningConfig().collectCount(), level.lightningConfig().type(),
                            level.lightningConfig().initiallyDecayedCardIndices().size()))
                    .collect(java.util.stream.Collectors.joining("，"));
            log.info("{}完整牌局已还原：{} 关，共 {} 张牌（{}）{}", pending.world ? "大世界" : "普通关卡", levels.size(), totalCards, levelSummary,
                    lightningSummary.isBlank() ? "" : "；" + lightningSummary);
        } catch (Exception e) {
            if (pendingWorld == pending) reportCaptureError(pending.generation, (pending.world ? "大世界" : "普通关卡") + "牌局还原失败：" + e.getMessage());
        } finally {
            pending.building.set(false);
        }
    }

    private static byte[] loadMap(String md5) throws IOException {
        Files.createDirectories(MAP_CACHE_DIRECTORY);
        Path file = mapFile(md5);
        if (Files.isRegularFile(file)) {
            byte[] cached = Files.readAllBytes(file);
            if (isMapFile(cached)) return cached;
        }
        URL url = URI.create("https://cat-match-static.easygame2021.com/maps/" + md5 + ".map").toURL();
        HttpURLConnection connection = (HttpURLConnection) url.openConnection(Proxy.NO_PROXY);
        connection.setConnectTimeout((int) Duration.ofSeconds(5).toMillis());
        connection.setReadTimeout((int) Duration.ofSeconds(10).toMillis());
        connection.setRequestMethod("GET");
        try {
            int statusCode = connection.getResponseCode();
            if (statusCode != HttpURLConnection.HTTP_OK) {
                throw new IOException("地图 CDN 返回 HTTP " + statusCode);
            }
            byte[] bytes;
            try (InputStream input = connection.getInputStream()) {
                bytes = input.readAllBytes();
            }
            if (!isMapFile(bytes)) {
                throw new IOException("地图 CDN 返回无效的 .map 文件");
            }
            Files.write(file, bytes);
            return bytes;
        } finally {
            connection.disconnect();
        }
    }

    private static Path mapFile(String md5) {
        return MAP_CACHE_DIRECTORY.resolve(md5 + ".map");
    }

    private static boolean isMapFile(byte[] bytes) {
        return bytes != null && bytes.length >= 22 && bytes[0] == '.' && bytes[1] == 'm'
                && bytes[2] == 'a' && bytes[3] == 'p';
    }

    private static int[] parseSeed(JsonNode seedNode) {
        if (seedNode.isArray() && seedNode.size() == 4) {
            int[] seed = new int[4];
            for (int i = 0; i < seed.length; i++) {
                if (!seedNode.get(i).isIntegralNumber() || !seedNode.get(i).canConvertToLong()) return null;
                long value = seedNode.get(i).asLong();
                if (value < 0 || value > 0xffff_ffffL) return null;
                seed[i] = (int) value;
            }
            return seed;
        }
        if (seedNode.isTextual()) {
            String[] parts = seedNode.asText().split(",");
            if (parts.length == 4) {
                try {
                    return Arrays.stream(parts).map(String::trim).mapToInt(Integer::parseUnsignedInt).toArray();
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    @PreDestroy
    public void stopWorldCaptureExecutor() {
        worldCaptureExecutor.shutdownNow();
    }

    private record PendingWorld(List<String> mapMd5, int[] seed, Instant capturedAt, boolean world, long generation,
                                AtomicBoolean building, AtomicBoolean completed) {
        private PendingWorld(List<String> mapMd5, int[] seed, Instant capturedAt, boolean world, long generation) {
            this(List.copyOf(mapMd5), seed.clone(), capturedAt, world, generation, new AtomicBoolean(), new AtomicBoolean());
        }
    }

    private static int requiredInt(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.canConvertToInt()) {
            throw new IllegalArgumentException("牌局缺少有效字段：" + field);
        }
        return value.asInt();
    }

    private static String sha256(byte[] value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
    }
}
