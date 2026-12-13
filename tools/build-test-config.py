#!/usr/bin/env python3
"""Build one sing-box config with many vless outbounds and one socks per node."""
import json
import sys
from urllib.parse import parse_qs, unquote, urlsplit

lines = [l for l in open(sys.argv[1], encoding="utf-8") if l.startswith("vless://")]
lines = lines[: int(sys.argv[2])]
inbounds, outbounds, rules = [], [], []
for i, line in enumerate(lines):
    u = urlsplit(line.strip())
    q = {k: v[0] for k, v in parse_qs(u.query).items()}
    if q.get("type", "tcp") not in ("tcp", "ws") or q.get("security") not in ("reality", "tls", "none"):
        continue
    tag = f"p{i}"
    tls = {"enabled": q.get("security") != "none"}
    if tls["enabled"]:
        tls["server_name"] = q.get("sni") or q.get("host") or u.hostname
        tls["utls"] = {"enabled": True, "fingerprint": q.get("fp") or "chrome"}
        if q.get("allowInsecure") == "1" or q.get("insecure") == "1":
            tls["insecure"] = True
        if q.get("alpn"):
            tls["alpn"] = q["alpn"].split(",")
        if q.get("security") == "reality":
            tls["reality"] = {"enabled": True, "public_key": q.get("pbk", ""), "short_id": q.get("sid", "")}
    ob = {
        "type": "vless",
        "tag": tag,
        "server": u.hostname,
        "server_port": u.port or 443,
        "uuid": unquote(u.username or ""),
        "tls": tls,
    }
    flow = (q.get("flow") or "").replace("-udp443", "")
    if flow:
        ob["flow"] = flow
    if q.get("type") == "ws":
        ob["transport"] = {"type": "ws", "path": q.get("path", "/"), "headers": {"Host": q.get("host") or u.hostname}}
    inbounds.append({"type": "socks", "tag": f"in{i}", "listen": "127.0.0.1", "listen_port": 11000 + i})
    outbounds.append(ob)
    rules.append({"inbound": [f"in{i}"], "outbound": tag})
    print(i, tag, u.hostname, q.get("security"))

json.dump(
    {
        "log": {"level": "warn"},
        "inbounds": inbounds,
        "outbounds": outbounds + [{"type": "direct", "tag": "direct"}],
        "route": {"final": "direct", "rules": rules},
    },
    open(sys.argv[3], "w"),
)
