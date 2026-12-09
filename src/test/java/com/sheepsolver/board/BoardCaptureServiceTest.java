package com.sheepsolver.board;

import com.sheepsolver.solver.GameSolver;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BoardCaptureServiceTest {
    private static final String A = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String B = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";

    @Test void ordinarySeedResponseRestoresBothMaps() throws Exception {
        var service = new BoardCaptureService(id -> map());
        try {
            service.acceptMapInfoResponse(response(false, "[1,2,3,4]"));
            CapturedMatch match = awaitMatch(service);
            assertNotNull(match);
            assertEquals(2, match.levels().size());
            assertEquals(CapturedMatch.MatchMode.DAILY, match.mode());
            for (GameLevel level : match.levels()) {
                assertEquals(3, level.cards().size());
                assertTrue(level.cards().stream().allMatch(c -> c.type() == 1));
                assertTrue(new GameSolver().solve(level).solved());
            }
        } finally { service.stopWorldCaptureExecutor(); }
    }

    @Test void enteringAnotherModeInvalidatesAnOlderBoardStillBeingDecoded() throws Exception {
        CountDownLatch worldLoading = new CountDownLatch(1), releaseWorld = new CountDownLatch(1);
        AtomicBoolean first = new AtomicBoolean(true);
        var service = new BoardCaptureService(id -> {
            if (first.getAndSet(false)) {
                worldLoading.countDown();
                try { if (!releaseWorld.await(3, TimeUnit.SECONDS)) throw new java.io.IOException("timeout"); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new java.io.IOException(e); }
            }
            return map();
        });
        try {
            service.acceptWorldGameStartResponse(response(false, "[1,2,3,4]"));
            assertTrue(worldLoading.await(3, TimeUnit.SECONDS));
            service.acceptMapInfoResponse(response(false, "[5,6,7,8]"));
            releaseWorld.countDown();
            CapturedMatch latest = awaitMatch(service);
            assertNotNull(latest);
            assertEquals(CapturedMatch.MatchMode.DAILY, latest.mode());
            assertNull(service.pollCapturedMatch());
        } finally { releaseWorld.countDown(); service.stopWorldCaptureExecutor(); }
    }

    @Test void everyNewEntryInvalidatesQueuedBoardAndLateResponse() throws Exception {
        var service = new BoardCaptureService(id -> map());
        try {
            long old = service.beginCapture(CapturedMatch.MatchMode.WORLD);
            long current = service.beginCapture(CapturedMatch.MatchMode.DAILY);
            service.acceptWorldGameStartResponse(response(false, "[1,2,3,4]"), old);
            service.acceptMapInfoResponse(response(false, "[1,2,3,4]"), current);
            assertEquals(CapturedMatch.MatchMode.DAILY, awaitMatch(service).mode());
            service.acceptWorldGameStartResponse(response(false, "[1,2,3,4]"));
            assertEquals(CapturedMatch.MatchMode.WORLD, awaitMatch(service).mode());
            long next = service.beginCapture(CapturedMatch.MatchMode.WORLD);
            service.acceptWorldGameStartResponse(response(false, "[1,2,3,4]"), next);
            assertEquals(CapturedMatch.MatchMode.WORLD, awaitMatch(service).mode());
        } finally { service.stopWorldCaptureExecutor(); }
    }

    @Test void refusesMissingOrExternallyRequiredSeed() throws Exception {
        var service = new BoardCaptureService(id -> { fail("must not load maps"); return null; });
        try {
            service.acceptMapInfoResponse(response(true, "[1,2,3,4]"));
            service.acceptMapInfoResponse(response(false, "[0,0,0,0]"));
            service.acceptMapInfoResponse(response(false, "[4294967296,2,3,4]"));
            assertNull(service.pollCapturedMatch());
        } finally { service.stopWorldCaptureExecutor(); }
    }

    private static CapturedMatch awaitMatch(BoardCaptureService service) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos();
        while (System.nanoTime() < deadline) {
            CapturedMatch match = service.pollCapturedMatch();
            if (match != null) return match;
            Thread.sleep(10);
        }
        return null;
    }
    private static String response(boolean needSeed, String seed) {
        return "{\"err_code\":0,\"data\":{\"match_data\":\"\",\"map_md5\":[\"" + A + "\",\"" + B
                + "\"],\"map_seed\":" + seed + ",\"need_seed\":" + needSeed + "}}";
    }
    private static byte[] map() {
        var root = new ByteArrayOutputStream();
        root.writeBytes(new byte[]{'.','m','a','p',0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0});
        field(root, 3, 1);
        var group = new ByteArrayOutputStream(); bytes(group, 1, "1".getBytes(StandardCharsets.UTF_8)); field(group, 2, 1);
        bytes(root, 4, group.toByteArray());
        var holder = new ByteArrayOutputStream();
        for (int i = 0; i < 3; i++) {
            var card = new ByteArrayOutputStream(); bytes(card, 1, ("1-" + (i * 8) + "-0").getBytes(StandardCharsets.UTF_8));
            field(card, 3, i * 8); field(card, 4, 0); field(card, 5, 1); field(card, 6, 1);
            bytes(holder, 1, card.toByteArray());
        }
        var layer = new ByteArrayOutputStream(); bytes(layer, 1, "1".getBytes(StandardCharsets.UTF_8)); bytes(layer, 2, holder.toByteArray());
        bytes(root, 5, layer.toByteArray());
        return root.toByteArray();
    }
    private static void field(ByteArrayOutputStream out, int tag, int value) { varint(out, tag << 3); varint(out, value); }
    private static void bytes(ByteArrayOutputStream out, int tag, byte[] value) { varint(out, (tag << 3) | 2); varint(out, value.length); out.writeBytes(value); }
    private static void varint(ByteArrayOutputStream out, int value) { while (value >= 128) { out.write((value & 127) | 128); value >>>= 7; } out.write(value); }
}
