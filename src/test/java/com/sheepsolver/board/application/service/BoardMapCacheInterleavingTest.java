package com.sheepsolver.board.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sheepsolver.board.domain.enums.MatchMode;
import com.sheepsolver.board.domain.enums.RestoreMethod;
import com.sheepsolver.board.domain.model.CapturedMatch;
import com.sheepsolver.board.domain.model.GameCard;
import com.sheepsolver.board.domain.model.GameLevel;
import com.sheepsolver.board.infrastructure.cache.StaticMapStore;
import com.sheepsolver.board.infrastructure.parser.DailyMatchDataParser;
import com.sheepsolver.board.infrastructure.utils.StaticMapUtils;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BoardMapCacheInterleavingTest {
    private static final String MAP_ID = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";

    @Test
    void cachedResponseCapturedWithoutSessionRetriesNewSession() throws Exception {
        assertInterleaving(false);
    }

    @Test
    void cachedResponseCapturedForOldSessionRetriesNewSessionWithoutPublishingOld() throws Exception {
        assertInterleaving(true);
    }

    private void assertInterleaving(boolean withOldSession) throws Exception {
        StaticMapStore store = mock(StaticMapStore.class);
        DailyMatchDataParser parser = mock(DailyMatchDataParser.class);
        byte[] map = map();
        AtomicBoolean saved = new AtomicBoolean();
        CountDownLatch mapCaptured = new CountDownLatch(1);
        CountDownLatch releaseMap = new CountDownLatch(1);
        CountDownLatch firstLoadFailed = new CountDownLatch(1);
        CountDownLatch secondLoad = new CountDownLatch(1);
        when(store.load(MAP_ID)).thenAnswer(invocation -> {
            if (!saved.get()) {
                firstLoadFailed.countDown();
                throw new IOException("测试模拟缓存尚未写入");
            }
            secondLoad.countDown();
            return map;
        });
        doAnswer(invocation -> { saved.set(true); return null; }).when(store).save(eq(MAP_ID), any());

        CapturedMatch oldMatch = new CapturedMatch("old", Instant.EPOCH, MatchMode.DAILY,
                List.of(new GameLevel(1, 1, "", RestoreMethod.RUNTIME_MATCH_DATA,
                        List.of(new GameCard(0, "card", 0, 0, 0, 1, 1, 0, 0)), null)));
        when(parser.parse(eq("old"), any())).thenReturn(oldMatch);
        BoardCaptureService service = new BoardCaptureService(new ObjectMapper(), store, parser);

        try (var executor = Executors.newSingleThreadExecutor()) {
            long oldGeneration = 0;
            if (withOldSession) {
                oldGeneration = service.beginCaptureRequest();
                service.acceptDailyMapInfoResponse(oldGeneration, response(true));
            }

            var response = executor.submit(() -> {
                try (MockedStatic<StaticMapUtils> utils = mockStatic(StaticMapUtils.class, CALLS_REAL_METHODS)) {
                    utils.when(() -> StaticMapUtils.isValidMap(any(byte[].class))).thenAnswer(invocation -> {
                        mapCaptured.countDown();
                        if (!releaseMap.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("测试等待超时");
                        return invocation.callRealMethod();
                    });
                    service.acceptStaticMapResponse("/maps/" + MAP_ID + ".map", 200, map);
                }
            });

            assertTrue(mapCaptured.await(5, TimeUnit.SECONDS));
            long newGeneration = service.beginCaptureRequest();
            service.acceptDailyMapInfoResponse(newGeneration, response(false));
            assertTrue(firstLoadFailed.await(5, TimeUnit.SECONDS));
            if (withOldSession) {
                service.acceptDailyMapInfoResponse(oldGeneration,
                        "{\"err_code\":0,\"data\":{\"match_data\":\"old\",\"map_md5\":[]}}".getBytes(StandardCharsets.UTF_8));
            }
            releaseMap.countDown();
            response.get(5, TimeUnit.SECONDS);
            assertTrue(secondLoad.await(5, TimeUnit.SECONDS), "缓存完成后应重试当前会话");
            CapturedMatch actual = awaitMatch(service);
            assertNotNull(actual);
            assertNotEquals("old", actual.id());
            assertEquals(MAP_ID, actual.levels().getFirst().mapMd5());
            assertNull(service.pollCapturedMatch());
        } finally {
            releaseMap.countDown();
            service.close();
        }
    }

    private static CapturedMatch awaitMatch(BoardCaptureService service) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        CapturedMatch result;
        while ((result = service.pollCapturedMatch()) == null && System.nanoTime() < deadline) Thread.sleep(5);
        return result;
    }

    private static byte[] response(boolean needSeed) {
        return ("{\"err_code\":0,\"data\":{\"map_md5\":[\"" + MAP_ID + "\"],\"need_seed\":" + needSeed + ",\"map_seed\":[1,2,3,4]}}")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] map() {
        var root = new ByteArrayOutputStream();
        root.writeBytes(new byte[]{'.','m','a','p',0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0});
        field(root, 3, 1);
        var group = new ByteArrayOutputStream();
        bytes(group, 1, "1".getBytes(StandardCharsets.UTF_8)); field(group, 2, 1); bytes(root, 4, group.toByteArray());
        var holder = new ByteArrayOutputStream();
        for (int i = 0; i < 3; i++) {
            var card = new ByteArrayOutputStream();
            bytes(card, 1, ("1-" + (i * 8) + "-0").getBytes(StandardCharsets.UTF_8));
            field(card, 3, i * 8); field(card, 4, 0); field(card, 5, 1); field(card, 6, 1); bytes(holder, 1, card.toByteArray());
        }
        var layer = new ByteArrayOutputStream();
        bytes(layer, 1, "1".getBytes(StandardCharsets.UTF_8)); bytes(layer, 2, holder.toByteArray()); bytes(root, 5, layer.toByteArray());
        return root.toByteArray();
    }

    private static void field(ByteArrayOutputStream out, int tag, int value) { varint(out, tag << 3); varint(out, value); }
    private static void bytes(ByteArrayOutputStream out, int tag, byte[] value) { varint(out, (tag << 3) | 2); varint(out, value.length); out.writeBytes(value); }
    private static void varint(ByteArrayOutputStream out, int value) { while (value >= 128) { out.write((value & 127) | 128); value >>>= 7; } out.write(value); }
}
