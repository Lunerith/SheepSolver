package com.sheepsolver.proxy.application.service;

import com.sheepsolver.board.application.service.BoardCaptureService;
import com.sheepsolver.common.domain.exception.BusinessException;
import com.sheepsolver.proxy.domain.enums.GameTrafficType;
import com.sheepsolver.proxy.domain.model.TrafficCaptureResult;
import com.sheepsolver.proxy.infrastructure.codec.TrafficBodyDecoder;
import com.sheepsolver.proxy.infrastructure.properties.ProxyProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 游戏流量采集业务服务
 *
 * @author Lunerith
 * @since 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TrafficCaptureService {

    private final ProxyProperties properties;
    private final BoardCaptureService boardCaptureService;

    /**
     * 为牌局请求分配代际
     *
     * @param trafficType 游戏流量类型
     * @return 牌局代际, 非牌局请求返回 0
     */
    public long beginRequest(GameTrafficType trafficType) {
        if (trafficType == GameTrafficType.DAILY_MAP_INFO || trafficType == GameTrafficType.WORLD_GAME_START) {
            return boardCaptureService.beginCaptureRequest();
        }
        return 0;
    }

    /**
     * 接收一次完整的游戏流量采集结果
     *
     * @param result HTTP 交互采集结果
     */
    public void accept(TrafficCaptureResult result) {
        if (result == null || result.trafficType() == GameTrafficType.OTHER) return;
        if (result.requestTruncated() || result.responseTruncated()) {
            log.warn(
                    "游戏流量正文已截断：type={}, host={}, path={}, requestSize={}, responseSize={}",
                    result.trafficType(),
                    result.host(),
                    result.path(),
                    result.requestSize(),
                    result.responseSize()
            );
            return;
        }

        try {
            byte[] decodedResponse = TrafficBodyDecoder.decode(result.responseBody(), result.responseEncoding(), properties.getMaxCaptureBodyBytes());
            log.info(
                    "游戏流量已接收：type={}, method={}, host={}, path={}, status={}, requestSize={}, responseSize={}, decodedResponseSize={}",
                    result.trafficType(),
                    result.method(),
                    result.host(),
                    result.path(),
                    result.responseStatus(),
                    result.requestSize(),
                    result.responseSize(),
                    decodedResponse.length
            );
            switch (result.trafficType()) {
                case DAILY_MAP_INFO -> boardCaptureService.acceptDailyMapInfoResponse(result.captureGeneration(), decodedResponse);
                case WORLD_GAME_START -> boardCaptureService.acceptWorldGameStartResponse(result.captureGeneration(), decodedResponse);
                case STATIC_MAP -> boardCaptureService.acceptStaticMapResponse(result.path(), result.responseStatus(), decodedResponse);
                case OTHER -> { }
            }
        } catch (BusinessException exception) {
            log.warn(
                    "游戏流量正文解码失败：type={}, host={}, path={}, code={}, message={}",
                    result.trafficType(),
                    result.host(),
                    result.path(),
                    exception.getCode(),
                    exception.getMessage()
            );
        }

    }
}
