package io.github.dkruempe.kb.progress;

import tools.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.dkruempe.kb.config.KbProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tiny read-only HTTP server for CLI batch and rebuild modes.
 *
 * <p>Those modes deliberately start no Spring web context. This server reads
 * only the in-memory progress tracker, so it does not need Derby or Lucene and
 * cannot race with the batch transaction. It is disabled by default and is
 * enabled with {@code --kb.progress-port=8081}.</p>
 */
@Component
public class BatchProgressServer {

    private static final Logger log = LoggerFactory.getLogger(BatchProgressServer.class);

    private final IngestProgressTracker tracker;
    private final KbProperties properties;
    private final ObjectMapper mapper = JsonMapper.builder().findAndAddModules().build();

    private HttpServer server;
    private ExecutorService executor;

    public BatchProgressServer(IngestProgressTracker tracker, KbProperties properties) {
        this.tracker = tracker;
        this.properties = properties;
    }

    public boolean enabled() {
        return properties.getProgress() != null && properties.getProgress().getPort() > 0;
    }

    public synchronized void start() {
        if (server != null || !enabled()) {
            return;
        }
        String bind = properties.getProgress().getBind();
        int port = properties.getProgress().getPort();
        try {
            server = HttpServer.create(new InetSocketAddress(
                    bind == null || bind.isBlank() ? "127.0.0.1" : bind, port), 0);
            executor = Executors.newVirtualThreadPerTaskExecutor();
            server.setExecutor(executor);
            server.createContext("/", this::handleHtml);
            server.createContext("/api/progress", this::handleJson);
            server.createContext("/health", this::handleHealth);
            server.start();
            log.info("Batch progress dashboard: http://{}:{}/", bind, port);
        } catch (IOException | RuntimeException e) {
            stop();
            throw new IllegalStateException("Cannot start progress server on "
                    + bind + ":" + port + ": " + e.getMessage(), e);
        }
    }

    public synchronized void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    private void handleJson(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            send(exchange, 405, "text/plain; charset=utf-8", "method not allowed");
            return;
        }
        byte[] body = mapper.writeValueAsBytes(tracker.snapshot());
        send(exchange, 200, "application/json; charset=utf-8", body);
    }

    private void handleHealth(HttpExchange exchange) throws IOException {
        send(exchange, 200, "text/plain; charset=utf-8", "ok");
    }

    private void handleHtml(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            send(exchange, 405, "text/plain; charset=utf-8", "method not allowed");
            return;
        }
        send(exchange, 200, "text/html; charset=utf-8", HTML.getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange exchange, int status, String contentType, String body)
            throws IOException {
        send(exchange, status, contentType, body.getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange exchange, int status, String contentType, byte[] body)
            throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private static final String HTML = """
            <!doctype html>
            <html lang="en">
            <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <meta name="robots" content="noindex">
            <title>kb ingest progress</title>
            <style>
            :root { color-scheme: light dark; --bg:#f6f7f9; --card:#fff; --text:#17202a;
              --muted:#667085; --border:#d9dee7; --bar:#2563eb; --track:#e9edf3; }
            @media (prefers-color-scheme: dark) { :root { --bg:#11151c; --card:#171d26;
              --text:#e8edf5; --muted:#9aa6b8; --border:#2b3442; --bar:#60a5fa; --track:#26303d; } }
            * { box-sizing: border-box; }
            body { margin:0; padding:2rem 1rem; background:var(--bg); color:var(--text);
              font:15px/1.5 system-ui,-apple-system,"Segoe UI",sans-serif; }
            main { max-width:52rem; margin:0 auto; }
            .card { padding:1.4rem; border:1px solid var(--border); border-radius:14px;
              background:var(--card); box-shadow:0 1px 2px rgba(0,0,0,.05); }
            .eyebrow { margin:0 0 .35rem; color:var(--muted); font-size:.72rem;
              font-weight:700; letter-spacing:.08em; text-transform:uppercase; }
            h1 { margin:0 0 .4rem; font-size:1.5rem; }
            .muted { color:var(--muted); }
            .badge { display:inline-block; padding:.15rem .55rem; border:1px solid var(--border);
              border-radius:999px; font-size:.75rem; font-weight:700; }
            .bar { height:.7rem; margin:1rem 0 .5rem; overflow:hidden; border-radius:999px;
              background:var(--track); }
            .fill { display:block; height:100%; width:0; border-radius:inherit;
              background:var(--bar); transition:width .3s ease; }
            .row { display:flex; justify-content:space-between; gap:1rem; flex-wrap:wrap;
              color:var(--muted); font-size:.9rem; }
            .value { margin:.2rem 0 0; font-size:1.6rem; font-weight:750; }
            .grid { display:grid; grid-template-columns:repeat(auto-fit,minmax(10rem,1fr));
              gap:.8rem; margin-top:1.1rem; }
            .cell { padding:.75rem; border:1px solid var(--border); border-radius:10px; }
            .cell span { display:block; color:var(--muted); font-size:.72rem;
              letter-spacing:.06em; text-transform:uppercase; }
            .cell strong { display:block; margin-top:.2rem; font-size:1.05rem; }
            .message { margin:1rem 0 0; padding:.7rem .8rem; border-radius:10px;
              background:var(--track); color:var(--text); overflow-wrap:anywhere; }
            </style>
            </head>
            <body>
            <main>
            <section class="card">
              <p class="eyebrow">kb &middot; ingest progress</p>
              <h1><span id="phase">Ingest</span> <span class="badge" id="status">RUNNING</span></h1>
              <p class="muted">This page updates every two seconds. It reads progress only;
                no ingest or search action is available here.</p>
              <p class="value" id="percent">0 %</p>
              <div class="bar" role="progressbar" aria-valuemin="0" aria-valuemax="100"
                aria-valuenow="0" id="progressbar"><span class="fill" id="fill"></span></div>
              <div class="row"><span id="counts">0 / 0</span><span id="eta">ETA -</span></div>
              <div class="grid">
                <div class="cell"><span>Rate</span><strong id="rate">-</strong></div>
                <div class="cell"><span>Elapsed</span><strong id="elapsed">-</strong></div>
                <div class="cell"><span>Source</span><strong id="source">-</strong></div>
                <div class="cell"><span>Job</span><strong id="job">-</strong></div>
              </div>
              <p class="message" id="message">Loading progress...</p>
            </section>
            </main>
            <script>
            (() => {
              const byId = (id) => document.getElementById(id);
              const number = new Intl.NumberFormat();
              const duration = (seconds) => {
                if (seconds === null || seconds === undefined) return '-';
                const s = Math.max(0, Math.round(seconds));
                const h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60);
                return h > 0 ? h + 'h ' + String(m).padStart(2, '0') + 'm'
                  : m > 0 ? m + ' min' : '< 1 min';
              };
              const render = (p) => {
                const pct = p.total > 0 ? Math.min(100, Math.max(0,
                  Math.round(p.processed * 100 / p.total))) : 0;
                byId('phase').textContent = p.phase || 'Ingest';
                byId('status').textContent = p.status || 'UNKNOWN';
                byId('percent').textContent = p.total > 0 ? pct + ' %' : 'Preparing...';
                byId('fill').style.width = pct + '%';
                byId('progressbar').setAttribute('aria-valuenow', String(pct));
                byId('counts').textContent = number.format(p.processed || 0) + ' / '
                  + number.format(p.total || 0) + ' ' + (p.unit || 'items');
                byId('eta').textContent = p.status === 'RUNNING'
                  ? 'ETA ' + duration(p.etaSeconds) : 'Finished';
                byId('rate').textContent = p.ratePerSecond > 0
                  ? p.ratePerSecond.toFixed(1) + ' / s' : '-';
                byId('elapsed').textContent = duration(p.elapsedSeconds);
                byId('source').textContent = p.source || 'all sources';
                byId('job').textContent = p.jobId ? '#' + p.jobId : '-';
                byId('message').textContent = p.message || '';
                if (p.status !== 'RUNNING') {
                  clearInterval(timer);
                }
              };
              const load = () => fetch('/api/progress', { cache: 'no-store' })
                .then((r) => r.ok ? r.json() : Promise.reject(new Error('HTTP ' + r.status)))
                .then(render)
                .catch((e) => { byId('message').textContent = 'Progress unavailable: ' + e.message; });
              const timer = setInterval(load, 2000);
              load();
            })();
            </script>
            </body>
            </html>
            """;
}
