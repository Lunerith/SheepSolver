package com.sheepsolver.board.application.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sheepsolver.board.application.session.BoardRestoreSession;
import com.sheepsolver.board.domain.enums.MatchMode;
import com.sheepsolver.board.domain.enums.RestoreMethod;
import com.sheepsolver.board.domain.enums.RestoreState;
import com.sheepsolver.board.domain.model.CapturedMatch;
import com.sheepsolver.board.domain.model.GameLevel;
import com.sheepsolver.board.domain.utils.MapIdUtils;
import com.sheepsolver.board.infrastructure.cache.StaticMapStore;
import com.sheepsolver.board.infrastructure.parser.DailyMatchDataParser;
import com.sheepsolver.board.infrastructure.parser.WorldMapDecoder;
import com.sheepsolver.board.infrastructure.utils.CapturedMatchIdGenerator;
import com.sheepsolver.board.infrastructure.utils.StaticMapUtils;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;

import static com.sheepsolver.board.domain.constants.BoardConstants.MAP_SEED_COMPONENT_COUNT;

/**
 * 协调普通关卡和大世界牌面还原
 *
 * @author Lunerith
 * @since 1.0.0
 */

@Slf4j
@Service
@RequiredArgsConstructor
public class BoardCaptureService {

    private volatile String lastCaptureId;
    private final ObjectMapper objectMapper;
    private final StaticMapStore staticMapStore;
    private volatile BoardRestoreSession currentSession;
    private final DailyMatchDataParser dailyMatchDataParser;
    private final Object captureLock = new Object();
    private long generationSequence;
    private final BlockingQueue<CapturedMatch> capturedMatches = new LinkedBlockingQueue<>();
    private final ExecutorService restoreExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "sheep-board-restore");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * 接收普通关卡牌局信息响应
     *
     * @param generation 牌局请求代际
     * @param responseBody 已解码的 HTTP 响应正文
     */
    public void acceptDailyMapInfoResponse(long generation, byte[] responseBody) {
        try {
            JsonNode response = objectMapper.readTree(new String(responseBody, StandardCharsets.UTF_8));
            if (response.path("err_code").asInt(-1) != 0) {
                log.warn("普通关卡返回错误码：{}", response.path("err_code").asInt(-1));
                return;
            }

            JsonNode data = response.path("data");
            String matchData = data.path("match_data").asText("");
            if (!matchData.isBlank()) {
                CapturedMatch match = dailyMatchDataParser.parse(matchData, data.path("map_md5"));
                publish(generation, null, match);
                return;
            }

            List<String> mapMd5 = readMapMd5(data.path("map_md5"));
            boolean needSeed = data.path("need_seed").asBoolean(false);
            BoardRestoreSession session = new BoardRestoreSession(
                    generation, MatchMode.DAILY, mapMd5,
                    needSeed ? null : readSeed(data.path("map_seed")),
                    needSeed ? RestoreState.WAITING_SEED : RestoreState.WAITING_MAPS
            );
            if (!installSession(generation, session)) return;
            if (needSeed) log.warn("普通关卡需要额外的种子请求, 当前等待种子响应");
            else scheduleRestore(session);
        } catch (Exception exception) {
            log.warn("解析普通关卡牌局失败：{}", exception.getMessage());
            log.debug("普通关卡牌局解析异常", exception);
        }
    }

    /**
     * 接收大世界牌局启动响应
     *
     * @param generation 牌局请求代际
     * @param responseBody 已解码的 HTTP 响应正文
     */
    public void acceptWorldGameStartResponse(long generation, byte[] responseBody) {
        try {
            JsonNode response = objectMapper.readTree(new String(responseBody, StandardCharsets.UTF_8));
            if (response.path("err_code").asInt(-1) != 0) {
                log.warn("大世界返回错误码：{}", response.path("err_code").asInt(-1));
                return;
            }

            JsonNode data = response.path("data");
            String matchData = data.path("match_data").asText("");
            if (!matchData.isBlank()) {
                log.warn("大世界返回运行时 match_data, 当前暂不生成牌面");
                return;
            }

            List<String> mapMd5 = readMapMd5(data.path("map_md5"));
            boolean needSeed = data.path("need_seed").asBoolean(false);
            BoardRestoreSession session = new BoardRestoreSession(
                    generation, MatchMode.WORLD, mapMd5,
                    needSeed ? null : readSeed(data.path("map_seed")),
                    needSeed ? RestoreState.WAITING_SEED : RestoreState.WAITING_MAPS
            );
            if (!installSession(generation, session)) return;
            if (needSeed) log.warn("大世界需要额外的种子请求, 当前等待种子响应");
            else scheduleRestore(session);
        } catch (Exception exception) {
            log.warn("解析大世界牌局失败：{}", exception.getMessage());
            log.debug("大世界牌局解析异常", exception);
        }
    }

    /**
     * 接收静态地图响应并触发当前牌局的组装
     *
     * @param path         地图请求路径
     * @param statusCode   HTTP 响应状态码
     * @param responseBody 已解码的 HTTP 响应正文
     */
    public void acceptStaticMapResponse(String path, int statusCode, byte[] responseBody) {
        String md5 = StaticMapUtils.extractMapMd5(path);
        if (md5 == null) return;

        BoardRestoreSession session = currentSession;
        byte[] body = responseBody == null ? new byte[0] : responseBody.clone();
        if (statusCode == 200 && StaticMapUtils.isValidMap(body)) {
            restoreExecutor.execute(() -> {
                try {
                    staticMapStore.save(md5, body);
                    BoardRestoreSession waiting = currentSession;
                    if (waiting != null && waiting.state() == RestoreState.WAITING_MAPS && waiting.mapMd5().contains(md5)) {
                        scheduleRestore(waiting);
                    }
                } catch (Exception exception) { log.warn("缓存静态地图失败（{}）：{}", md5, exception.getMessage()); }
            });
            return;
        }

        if (session == null || session.state() != RestoreState.WAITING_MAPS || !session.mapMd5().contains(md5)) return;
        restoreExecutor.execute(() -> {
            if (session != currentSession || session.state() != RestoreState.WAITING_MAPS) return;
            scheduleRestore(session);
        });
    }

    /**
     * 读取已经还原完成的牌局
     *
     * @return 下一次完整牌局, 没有时返回 null
     */
    public CapturedMatch pollCapturedMatch() {
        return capturedMatches.poll();
    }

    /**
     * 关闭牌面还原线程
     */
    @PreDestroy
    public void close() {
        restoreExecutor.shutdownNow();
    }

    /**
     * 在牌局请求被识别时开始捕获并使上一会话失效
     *
     * @return 牌局请求代际
     */
    public long beginCaptureRequest() {
        synchronized (captureLock) {
            if (currentSession != null) currentSession.markStale();
            currentSession = null;
            return ++generationSequence;
        }
    }

    /**
     * 安装仍属于当前请求的会话
     *
     * @param generation 牌局请求代际
     * @param session 待安装的会话
     * @return 是否安装成功
     */
    private boolean installSession(long generation, BoardRestoreSession session) {
        synchronized (captureLock) {
            if (generation <= 0 || generation != generationSequence) {
                session.markStale();
                return false;
            }
            currentSession = session;
            return true;
        }
    }

    /**
     * 异步加载地图并组装完整牌局
     *
     * @param session 当前牌局还原会话
     */
    private void scheduleRestore(BoardRestoreSession session) {
        restoreExecutor.execute(() -> {
            if (session != currentSession || session.state() != RestoreState.WAITING_MAPS) return;

            Map<String, byte[]> mapBytesByMd5 = new LinkedHashMap<>(session.mapMd5().size());
            try {
                for (String md5 : session.mapMd5()) {
                    mapBytesByMd5.put(md5, staticMapStore.load(md5));
                    session.markMapReady(md5);
                }
            } catch (Exception exception) {
                if (session == currentSession) log.debug("静态地图尚未全部准备完成：{}", exception.getMessage());
                return;
            }

            if (!session.beginRestoring() || session != currentSession) return;

            try {
                List<GameLevel> levels = new ArrayList<>(session.mapMd5().size());
                int[] seed = session.mapSeed();
                for (int index = 0; index < session.mapMd5().size(); index++) {
                    String md5 = session.mapMd5().get(index);
                    WorldMapDecoder.DecodedMap decoded = WorldMapDecoder.decode(mapBytesByMd5.get(md5), seed);
                    levels.add(new GameLevel(
                            index + 1,
                            decoded.levelKey(),
                            md5,
                            RestoreMethod.STATIC_MAP_AND_SEED,
                            decoded.cards(),
                            decoded.lightningConfig()
                    ));
                }

                String id = CapturedMatchIdGenerator.fromSeededMatch(session.mode(), session.mapMd5(), seed);
                publish(session.generation(), session, new CapturedMatch(id, Instant.now(), session.mode(), levels));
            } catch (Exception exception) {
                if (session == currentSession) {
                    session.markFailed();
                    log.warn("静态地图牌面还原失败：{}", exception.getMessage());
                    log.debug("静态地图牌面还原异常", exception);
                }
            }
        });
    }

    /**
     * 发布当前代际的完整牌局并过滤重复结果
     *
     * @param generation 牌局请求代际
     * @param session 静态地图会话, 运行时牌局可为 null
     * @param match 已经还原完成的牌局
     */
    private void publish(long generation, BoardRestoreSession session, CapturedMatch match) {
        synchronized (captureLock) {
            if (generation <= 0 || generation != generationSequence || (session != null && session != currentSession)) {
                if (session != null) session.markStale();
                return;
            }
            if (!match.id().equals(lastCaptureId)) {
                capturedMatches.add(match);
                lastCaptureId = match.id();
                log.info("牌局已还原：mode={}, levels={}, cards={}",
                        match.mode(), match.levels().size(),
                        match.levels().stream().mapToInt(level -> level.cards().size()).sum());
            }
            if (session != null) session.markReady();
        }
    }

    /**
     * 读取并校验地图标识
     *
     * @param node 地图标识 JSON 节点
     * @return 规范化后的地图标识
     */
    private List<String> readMapMd5(JsonNode node) {
        if (!node.isArray() || node.isEmpty()) throw new IllegalArgumentException("地图标识不能为空");

        List<String> result = new ArrayList<>(node.size());
        for (JsonNode value : node) {
            result.add(MapIdUtils.normalize(value.asText("")));
        }
        if (result.stream().distinct().count() != result.size()) throw new IllegalArgumentException("地图标识不能重复");
        return List.copyOf(result);
    }

    /**
     * 读取并校验地图种子
     *
     * @param node 地图种子 JSON 节点
     * @return 地图种子副本
     */
    private int[] readSeed(JsonNode node) {
        if (!node.isArray() || node.size() != MAP_SEED_COMPONENT_COUNT) throw new IllegalArgumentException("地图种子必须包含 4 个整数");

        int[] seed = new int[MAP_SEED_COMPONENT_COUNT];
        boolean nonZero = false;
        for (int i = 0; i < seed.length; i++) {
            JsonNode value = node.get(i);
            if (!value.isIntegralNumber() || !value.canConvertToLong()) throw new IllegalArgumentException("地图种子无效");
            long number = value.asLong();
            if (number < 0 || number > 0xffff_ffffL) throw new IllegalArgumentException("地图种子超出范围");
            seed[i] = (int) number;
            nonZero |= number != 0;
        }
        if (!nonZero) throw new IllegalArgumentException("地图种子不能全部为 0");
        return seed;
    }

}
