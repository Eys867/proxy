#!/usr/bin/env python3
"""Keep only subscription links our cores support and whose host:port answers."""
import re
import socket
import sys
from concurrent.futures import ThreadPoolExecutor
from urllib.parse import urlsplit

SUPPORTED = ("vless", "vmess", "trojan", "hysteria2", "tuic")


def endpoint(line: str):
    if line.startswith("vmess://"):
        return None
    try:
        parts = urlsplit(line.strip())
    except ValueError:
        return None
    if parts.scheme not in SUPPORTED or not parts.hostname:
        return None
    port = parts.port or (443 if parts.scheme in ("trojan", "hysteria2") else 80)
    return parts.hostname, port


def alive(host_port):
    host, port = host_port
    try:
        with socket.create_connection((host, port), timeout=4):
            return True
    except OSError:
        return False


def main() -> int:
    lines = [l.strip() for l in open(sys.argv[1], encoding="utf-8") if l.strip().startswith(tuple(SUPPORTED))]
    targets = []
    for line in lines:
        ep = endpoint(line)
        if ep:
            targets.append((line, ep))
    print(f"candidates: {len(targets)}", file=sys.stderr)
    with ThreadPoolExecutor(max_workers=64) as pool:
        results = list(pool.map(lambda t: alive(t[1]), targets))
    live = [line for (line, _), ok in zip(targets, results) if ok]
    print(f"live: {len(live)}", file=sys.stderr)
    with open(sys.argv[2], "w", encoding="utf-8") as out:
        out.write("\n".join(live) + "\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
