package com.sheepsolver.board.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sheepsolver.board.domain.enums.MatchMode;
import com.sheepsolver.board.domain.enums.RestoreMethod;
import com.sheepsolver.board.domain.model.CapturedMatch;
import com.sheepsolver.board.domain.model.GameCard;
import com.sheepsolver.board.domain.model.GameLevel;
import com.sheepsolver.board.infrastructure.cache.StaticMapStore;
import com.sheepsolver.board.infrastructure.parser.DailyMatchDataParser;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class BoardCaptureGenerationTest {

    @Test
    void laterRequestRemainsCurrentWhenResponsesArriveInReverseOrder() {
        DailyMatchDataParser parser = mock(DailyMatchDataParser.class);
        CapturedMatch oldMatch = match("old");
        CapturedMatch newMatch = match("new");
        when(parser.parse(eq("old"), any())).thenReturn(oldMatch);
        when(parser.parse(eq("new"), any())).thenReturn(newMatch);

        BoardCaptureService service = new BoardCaptureService(
                new ObjectMapper(), mock(StaticMapStore.class), parser
        );

        try {
            long oldGeneration = service.beginCaptureRequest();
            long newGeneration = service.beginCaptureRequest();

            service.acceptDailyMapInfoResponse(newGeneration, response("new"));
            service.acceptDailyMapInfoResponse(oldGeneration, response("old"));

            assertEquals(newMatch, service.pollCapturedMatch());
            assertNull(service.pollCapturedMatch());
        } finally {
            service.close();
        }
    }

    @Test
    void olderResponseCannotPublishAfterNewRequestStartsDuringParsing() throws Exception {
        DailyMatchDataParser parser = mock(DailyMatchDataParser.class);
        CountDownLatch oldParsing = new CountDownLatch(1);
        CountDownLatch releaseOld = new CountDownLatch(1);
        CapturedMatch oldMatch = match("old");
        CapturedMatch newMatch = match("new");

        when(parser.parse(eq("old"), any())).thenAnswer(invocation -> {
            oldParsing.countDown();
            if (!releaseOld.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("等待测试线程超时");
            }
            return oldMatch;
        });
        when(parser.parse(eq("new"), any())).thenReturn(newMatch);

        BoardCaptureService service = new BoardCaptureService(
                new ObjectMapper(), mock(StaticMapStore.class), parser
        );

        try (var executor = Executors.newSingleThreadExecutor()) {
            long oldGeneration = service.beginCaptureRequest();
            Future<?> older = executor.submit(
                    () -> service.acceptDailyMapInfoResponse(oldGeneration, response("old"))
            );

            assertTrue(oldParsing.await(5, TimeUnit.SECONDS));
            long newGeneration = service.beginCaptureRequest();
            service.acceptDailyMapInfoResponse(newGeneration, response("new"));

            releaseOld.countDown();
            older.get(5, TimeUnit.SECONDS);

            assertEquals(newMatch, service.pollCapturedMatch());
            assertNull(service.pollCapturedMatch());
        } finally {
            releaseOld.countDown();
            service.close();
        }
    }

    private static byte[] response(String matchData) {
        return ("{\"err_code\":0,\"data\":{\"match_data\":\""
                + matchData + "\",\"map_md5\":[]}}").getBytes(StandardCharsets.UTF_8);
    }

    private static CapturedMatch match(String id) {
        GameCard card = new GameCard(0, "card", 0, 0, 0, 1, 1, 0, 0);
        GameLevel level = new GameLevel(
                1, 1, "", RestoreMethod.RUNTIME_MATCH_DATA, List.of(card), null
        );
        return new CapturedMatch(id, Instant.EPOCH, MatchMode.DAILY, List.of(level));
    }
}
