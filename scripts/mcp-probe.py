#!/usr/bin/env python3
"""MCP tool-surface contract probe.

Performs a real Streamable HTTP handshake (initialize, initialized,
tools/list) against a running kb MCP endpoint and verifies the published tool
surface. This is the evidence m8ven/Tool Trust and MCP directories need when
their static parser cannot read Java annotations.

Usage:
    scripts/mcp-probe.py --url http://127.0.0.1:8080/mcp --token "$TOKEN"
    scripts/mcp-probe.py --url ... --token ... --output target/mcp-tools.json

Exit 0 only when the expected tool names and all four annotation hints are
present. No third-party Python packages are used.
"""
import argparse
import json
import sys
import urllib.error
import urllib.request

EXPECTED_TOOLS = {
    "kb_search",
    "kb_get_document",
    "kb_list_documents",
    "kb_list_sources",
    "kb_stats",
    "kb_health",
}
HINTS = ("readOnlyHint", "destructiveHint", "idempotentHint", "openWorldHint")
PROTOCOL_VERSION = "2025-06-18"


def parse_body(body: str):
    body = body.strip()
    if not body:
        return None
    if body.startswith("event:") or "\ndata:" in body or body.startswith("data:"):
        data = "\n".join(line[5:].strip() for line in body.splitlines()
                         if line.startswith("data:"))
        body = data or body
    return json.loads(body)


from typing import Optional

def post(url: str, payload, token: str, session: Optional[str], timeout: float):
    headers = {
        "Content-Type": "application/json",
        "Accept": "application/json, text/event-stream",
    }
    if token:
        headers["Authorization"] = "Bearer " + token
    if session:
        headers["Mcp-Session-Id"] = session
    request = urllib.request.Request(
        url, data=json.dumps(payload).encode("utf-8"), headers=headers, method="POST")
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            body = response.read().decode("utf-8", "replace")
            return response.status, response.headers.get("Mcp-Session-Id"), parse_body(body)
    except urllib.error.HTTPError as error:
        body = error.read().decode("utf-8", "replace")
        raise RuntimeError(f"HTTP {error.code} from {url}: {body[:500]}") from error


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--url", required=True)
    parser.add_argument("--token", default="")
    parser.add_argument("--timeout", type=float, default=20.0)
    parser.add_argument("--output", default="")
    args = parser.parse_args()

    init = {
        "jsonrpc": "2.0",
        "id": 1,
        "method": "initialize",
        "params": {
            "protocolVersion": PROTOCOL_VERSION,
            "capabilities": {},
            "clientInfo": {"name": "kb-contract-probe", "version": "1"},
        },
    }
    _, session, response = post(args.url, init, args.token, None, args.timeout)
    if not response or "result" not in response:
        print("initialize failed: " + json.dumps(response)[:500], file=sys.stderr)
        return 2
    server = response["result"].get("serverInfo", {})
    if session:
        try:
            post(args.url, {"jsonrpc": "2.0", "method": "notifications/initialized"},
                 args.token, session, args.timeout)
        except RuntimeError as error:
            print(f"initialized notification failed: {error}", file=sys.stderr)
            return 2

    _, _, response = post(
        args.url, {"jsonrpc": "2.0", "id": 2, "method": "tools/list", "params": {}},
        args.token, session, args.timeout)
    tools = (response or {}).get("result", {}).get("tools", [])
    names = {tool.get("name") for tool in tools}
    missing = sorted(EXPECTED_TOOLS - names)
    extra = sorted(names - EXPECTED_TOOLS)
    annotation_errors = []
    tool_rows = []
    for tool in tools:
        annotations = tool.get("annotations") or {}
        row = {"name": tool.get("name"), "annotations": {}}
        for hint in HINTS:
            value = annotations.get(hint)
            row["annotations"][hint] = value
            if not isinstance(value, bool):
                annotation_errors.append(f"{tool.get('name')}: {hint} is not boolean")
        tool_rows.append(row)

    result = {
        "serverInfo": server,
        "session": bool(session),
        "tool_count": len(tools),
        "tools": tool_rows,
        "missing_tools": missing,
        "unexpected_tools": extra,
        "annotation_errors": annotation_errors,
    }
    rendered = json.dumps(result, indent=2, sort_keys=True)
    if args.output:
        with open(args.output, "w", encoding="utf-8") as handle:
            handle.write(rendered + "\n")
    print(rendered)

    if missing:
        print("missing tools: " + ", ".join(missing), file=sys.stderr)
    if extra:
        print("unexpected tools (admin ingest enabled?): " + ", ".join(extra),
              file=sys.stderr)
    if annotation_errors:
        print("annotation errors: " + "; ".join(annotation_errors), file=sys.stderr)
    return 0 if not missing and not annotation_errors else 1


if __name__ == "__main__":
    sys.exit(main())
