package io.github.dkruempe.kb.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Real-process lifecycle check for AR-03: the stdio server answers the MCP
 * handshake, then a closed stdin must release the wait latch, close Spring and
 * let the JVM exit so {@code $KB_HOME/.kb.lock} can be acquired again.
 */
class StdioLifecycleProcessTest {

    @TempDir
    Path home;

    @Test
    void stdinEofExitsProcessAndReleasesInstanceLock() throws Exception {
        Path stderr = home.resolve("stdio-stderr.log");
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classpath = System.getProperty("surefire.test.class.path",
                System.getProperty("java.class.path"))
                + File.pathSeparator + Path.of("target/test-classes").toAbsolutePath();
        List<String> command = List.of(
                java, "-cp", classpath, StdioLifecycleFixture.class.getName(),
                "--kb.home=" + home,
                "--kb.mode=stdio",
                "--kb.mcp.transport=stdio",
                "--spring.main.banner-mode=off");
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(new File(System.getProperty("user.dir")));
        builder.redirectError(stderr.toFile());
        Process process = builder.start();
        ExecutorService readerPool = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "stdio-test-reader");
            thread.setDaemon(true);
            return thread;
        });
        try {
            BufferedWriter stdin = new BufferedWriter(
                    new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
            BufferedReader stdout = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));

            send(stdin, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\","
                    + "\"params\":{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},"
                    + "\"clientInfo\":{\"name\":\"stdio-test\",\"version\":\"1\"}}}");
            String initialize = readLine(readerPool, stdout, 30, process, stderr);
            assertThat(initialize).as("initialize response").contains("\"id\":1")
                    .contains("serverInfo");
            send(stdin, "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
            send(stdin, "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\","
                    + "\"params\":{}}");
            String tools = readLine(readerPool, stdout, 30, process, stderr);
            assertThat(tools).as("tools/list response").contains("\"id\":2")
                    .contains("\"result\"").contains("kb_search");

            stdin.close();
            assertThat(process.waitFor(30, TimeUnit.SECONDS))
                    .as("process exits after stdin EOF (log: %s)", logTail(stderr))
                    .isTrue();
            assertThat(process.exitValue())
                    .as("exit code (log: %s)", logTail(stderr))
                    .isZero();

            try (KbInstanceLock lock = KbInstanceLock.acquire(home)) {
                assertThat(lock.home()).isEqualTo(home.toAbsolutePath().normalize());
            }
            long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
            while (System.nanoTime() < deadline && Files.exists(home.resolve("instance.json"))) {
                Thread.sleep(25);
            }
            assertThat(home.resolve("instance.json")).doesNotExist();
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
            readerPool.shutdownNow();
        }
    }

    private static void send(BufferedWriter writer, String line) throws Exception {
        writer.write(line);
        writer.newLine();
        writer.flush();
    }

    private static String readLine(ExecutorService pool, BufferedReader reader, int timeoutSeconds,
            Process process, Path stderr) throws Exception {
        Future<String> future = pool.submit(reader::readLine);
        String line = future.get(timeoutSeconds, TimeUnit.SECONDS);
        if (line == null) {
            Integer exit = process.waitFor(2, TimeUnit.SECONDS) ? process.exitValue() : null;
            throw new AssertionError("stdio server closed stdout before replying (exit="
                    + exit + ", log=" + logTail(stderr) + ")");
        }
        return line;
    }

    private static String logTail(Path log) {
        try {
            if (!Files.isRegularFile(log)) {
                return "";
            }
            String text = Files.readString(log);
            return text.length() <= 2000 ? text : text.substring(text.length() - 2000);
        } catch (Exception e) {
            return "unreadable: " + e.getMessage();
        }
    }
}
