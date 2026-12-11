package com.sheepsolver.proxy.infrastructure.filter;

import com.sheepsolver.proxy.domain.enums.GameTrafficType;
import com.sheepsolver.proxy.domain.model.TrafficCaptureResult;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.DefaultHttpContent;
import io.netty.handler.codec.http.LastHttpContent;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class TrafficCaptureContextBoundaryTest {

    @Test
    void emptyFinalChunkDoesNotTruncateBodiesExactlyAtLimit() {
        TrafficCaptureContext context = context();
        DefaultHttpContent request = content("1234");
        DefaultHttpContent response = content("abcd");
        try {
            context.appendRequest(request);
            context.appendRequest(LastHttpContent.EMPTY_LAST_CONTENT);
            context.appendResponse(response);
            context.appendResponse(LastHttpContent.EMPTY_LAST_CONTENT);

            TrafficCaptureResult result = context.complete();
            assertFalse(result.requestTruncated());
            assertFalse(result.responseTruncated());
            assertArrayEquals(bytes("1234"), result.requestBody());
            assertArrayEquals(bytes("abcd"), result.responseBody());
            assertEquals(4, result.requestSize());
            assertEquals(4, result.responseSize());
        } finally {
            request.release();
            response.release();
        }
    }

    @Test
    void extraByteAfterLimitIsTruncated() {
        TrafficCaptureContext context = context();
        DefaultHttpContent first = content("abcd");
        DefaultHttpContent extra = content("e");
        try {
            context.appendResponse(first);
            context.appendResponse(extra);
            context.appendResponse(LastHttpContent.EMPTY_LAST_CONTENT);

            TrafficCaptureResult result = context.complete();
            assertTrue(result.responseTruncated());
            assertArrayEquals(bytes("abcd"), result.responseBody());
            assertEquals(5, result.responseSize());
        } finally {
            first.release();
            extra.release();
        }
    }

    private static TrafficCaptureContext context() {
        return new TrafficCaptureContext(
                4, 1, "example.com", "/path", "GET", GameTrafficType.DAILY_MAP_INFO
        );
    }

    private static DefaultHttpContent content(String value) {
        return new DefaultHttpContent(Unpooled.wrappedBuffer(bytes(value)));
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
