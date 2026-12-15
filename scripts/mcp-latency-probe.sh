#!/usr/bin/env python3
"""Measure MCP latency on a warm, reused session without a client SDK.

This is the L0 attribution tool: it separates connect, TTFB and full SSE
response time for initialize, tools/list and repeated tools/call requests. It
does not read the server database and does not require a Java client.

Example:
  scripts/mcp-latency-probe.sh --url http://127.0.0.1:18080/mcp \
    --n 200 --warmup 20 --mode hybrid --top-k 8 \
    --query-file /tmp/opencode/queries-200.txt --csv /tmp/opencode/mcp.csv

Cold cells need either 200 distinct queries or a server started with
KB_SEARCH_RESULT_CACHE_SIZE=0; use --cold to fail when the query file is too
small. Warm cells intentionally repeat the same query and show cache hits.
"""

import argparse
import csv
import http.client
import json
import statistics
import sys
import time
import urllib.parse


def percentile(values, p):
    if not values:
        return None
    ordered = sorted(values)
    rank = max(1, int(-(-p * len(ordered) // 1)))
    return ordered[min(len(ordered) - 1, rank - 1)]


def read_queries(path, n, cold):
    with open(path, encoding="utf-8") as handle:
        queries = [line.strip() for line in handle if line.strip()]
    if not queries:
        raise SystemExit(f"query file is empty: {path}")
    if cold and len(queries) < n:
        raise SystemExit(
            f"--cold needs at least {n} distinct queries, found {len(queries)}; "
            "or start the server with KB_SEARCH_RESULT_CACHE_SIZE=0"
        )
    return queries


class Probe:
    def __init__(self, url, token):
        parsed = urllib.parse.urlparse(url)
        self.host = parsed.hostname or "127.0.0.1"
        self.port = parsed.port or 80
        self.path = parsed.path or "/mcp"
        self.token = token
        self.conn = http.client.HTTPConnection(self.host, self.port, timeout=120)
        self.session = None
        self.request_id = 0

    def headers(self):
        headers = {
            "Content-Type": "application/json",
            "Accept": "application/json, text/event-stream",
            "MCP-Protocol-Version": "2025-06-18",
        }
        if self.token:
            headers["Authorization"] = "Bearer " + self.token
        if self.session:
            headers["Mcp-Session-Id"] = self.session
        return headers

    def post(self, payload):
        body = json.dumps(payload)
        for attempt in range(2):
            start = time.perf_counter()
            try:
                self.conn.request("POST", self.path, body=body, headers=self.headers())
                response = self.conn.getresponse()
                ttfb = time.perf_counter() - start
                data = response.read()
                total = time.perf_counter() - start
            except (http.client.RemoteDisconnected, ConnectionResetError, BrokenPipeError):
                self.conn.close()
                self.conn = http.client.HTTPConnection(self.host, self.port, timeout=120)
                self.conn.connect()
                if attempt == 1:
                    raise
                continue
            if response.status == 404 and self.session:
                raise SystemExit(
                    "session was invalidated (HTTP 404); stop and restart the probe "
                    "with a new initialize"
                )
            return response, data, ttfb, total
        raise AssertionError("unreachable")

    def initialize(self):
        self.request_id += 1
        response, data, ttfb, total = self.post({
            "jsonrpc": "2.0",
            "id": self.request_id,
            "method": "initialize",
            "params": {
                "protocolVersion": "2025-06-18",
                "capabilities": {},
                "clientInfo": {"name": "kb-latency-probe", "version": "0"},
            },
        })
        # The HTTP transport is stateless in current releases: initialize may
        # intentionally omit Mcp-Session-Id. Keep the header only when present.
        self.session = response.getheader("Mcp-Session-Id")
        if response.status != 200:
            raise SystemExit(f"initialize failed with HTTP {response.status}: {data[:200]!r}")
        return response.status, ttfb, total

    def initialized(self):
        self.post({"jsonrpc": "2.0", "method": "notifications/initialized"})

    def tools_list(self):
        self.request_id += 1
        return self.post({
            "jsonrpc": "2.0",
            "id": self.request_id,
            "method": "tools/list",
        })

    def call(self, tool, arguments):
        self.request_id += 1
        return self.post({
            "jsonrpc": "2.0",
            "id": self.request_id,
            "method": "tools/call",
            "params": {"name": tool, "arguments": arguments},
        })


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--url", default="http://127.0.0.1:8080/mcp")
    parser.add_argument("--token", default="")
    parser.add_argument("--n", type=int, default=200)
    parser.add_argument("--warmup", type=int, default=20)
    parser.add_argument("--mode", default="hybrid")
    parser.add_argument("--top-k", type=int, default=8)
    parser.add_argument("--product", default=None)
    parser.add_argument("--query-file", required=True)
    parser.add_argument("--csv", default="mcp-latency.csv")
    parser.add_argument("--client-host", default="local")
    parser.add_argument("--cold", action="store_true",
                        help="require n distinct queries; server result cache must be off")
    parser.add_argument("--controls", action="store_true",
                        help="run kb_list_documents/kb_get_document/kb_stats/kb_health after the measured set")
    args = parser.parse_args()

    queries = read_queries(args.query_file, args.n, args.cold)
    probe = Probe(args.url, args.token)
    connect_start = time.perf_counter()
    probe.conn.connect()
    connect_ms = (time.perf_counter() - connect_start) * 1000.0
    init_status, init_ttfb, init_total = probe.initialize()
    probe.initialized()
    _, _, _, list_total = probe.tools_list()

    rows = []

    def run(tool, arguments, query_index, phase):
        response, data, ttfb, total = probe.call(tool, arguments)
        rows.append({
            "phase": phase,
            "tool": tool,
            "call_index": query_index,
            "query": arguments.get("query", ""),
            "mode": arguments.get("mode", ""),
            "top_k": arguments.get("top_k", ""),
            "product": arguments.get("product") or "",
            "http_status": response.status,
            "response_bytes": len(data),
            "connect_ms": f"{connect_ms:.3f}",
            "ttfb_ms": f"{ttfb * 1000.0:.3f}",
            "latency_ms": f"{total * 1000.0:.3f}",
            "server_latency_ms": "",
            "client_host": args.client_host,
        })
        return response, data, total

    for i in range(args.warmup):
        query = queries[i % len(queries)]
        run("kb_search", {"query": query, "mode": args.mode, "top_k": args.top_k},
            i, "warmup")

    for i in range(args.n):
        query = queries[i % len(queries)]
        arguments = {"query": query, "mode": args.mode, "top_k": args.top_k}
        if args.product:
            arguments["product"] = args.product
        run("kb_search", arguments, i, "measured")

    if args.controls:
        run("kb_list_documents", {}, 0, "control")
        # kb_get_document needs an id; use the first hit only if available.
        run("kb_stats", {}, 0, "control")
        run("kb_health", {}, 0, "control")

    fieldnames = list(rows[0].keys())
    with open(args.csv, "w", newline="", encoding="utf-8") as handle:
        writer = csv.DictWriter(handle, fieldnames=fieldnames)
        writer.writeheader()
        writer.writerows(rows)

    measured = [float(row["latency_ms"]) for row in rows if row["phase"] == "measured"]
    ttfb = [float(row["ttfb_ms"]) for row in rows if row["phase"] == "measured"]
    print(f"probe: url={args.url} session_connect_ms={connect_ms:.1f} "
          f"initialize={init_total * 1000.0:.1f}ms tools_list={list_total * 1000.0:.1f}ms")
    print(f"probe: n={len(measured)} p50={percentile(measured, 0.50):.1f}ms "
          f"p95={percentile(measured, 0.95):.1f}ms "
          f"ttfb_p50={percentile(ttfb, 0.50):.1f}ms "
          f"ttfb_p95={percentile(ttfb, 0.95):.1f}ms")
    print(f"probe: csv={args.csv}")
    print("probe: compare with kb_stats latency_p50/p95 and "
          "/actuator/metrics/http.server.requests?tag=method:POST&tag=uri:UNKNOWN")


if __name__ == "__main__":
    main()
