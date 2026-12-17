package io.github.dkruempe.kb.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class McpStdioConfigurationTest {

    @Test
    void watchForEofSignalsOnceOnReadEof() throws Exception {
        AtomicInteger signals = new AtomicInteger();
        InputStream watched = McpStdioConfiguration.watchForEof(
                new ByteArrayInputStream("x".getBytes(StandardCharsets.UTF_8)),
                signals::incrementAndGet);

        assertThat(watched.read()).isEqualTo('x');
        assertThat(signals.get()).isZero();
        assertThat(watched.read()).isEqualTo(-1);
        assertThat(signals.get()).isEqualTo(1);
        assertThat(watched.read()).isEqualTo(-1);
        assertThat(signals.get()).isEqualTo(1);
    }

    @Test
    void watchForEofSignalsOnBufferedReadAndClose() throws Exception {
        AtomicInteger signals = new AtomicInteger();
        byte[] data = "hello".getBytes(StandardCharsets.UTF_8);
        InputStream watched = McpStdioConfiguration.watchForEof(
                new ByteArrayInputStream(data), signals::incrementAndGet);
        byte[] buffer = new byte[data.length];
        int read = watched.read(buffer, 0, buffer.length);
        assertThat(read).isEqualTo(data.length);
        assertThat(signals.get()).isZero();
        assertThat(watched.read(buffer, 0, buffer.length)).isEqualTo(-1);
        assertThat(signals.get()).isEqualTo(1);

        AtomicInteger closed = new AtomicInteger();
        InputStream second = McpStdioConfiguration.watchForEof(
                new ByteArrayInputStream(new byte[0]), closed::incrementAndGet);
        second.close();
        assertThat(closed.get()).isEqualTo(1);
    }
}
