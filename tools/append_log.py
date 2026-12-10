#!/usr/bin/env python3
"""
Append-only build-log.json helper for LiquidIME.
Never overwrites existing entries; strictly appends a new structured record.
"""
import argparse
import datetime
import json
import os


def append_log(log_path: str, step: str, what: str, why: str, verification: str):
    entries = []
    if os.path.exists(log_path):
        with open(log_path, "r", encoding="utf-8") as f:
            raw = f.read().strip()
            if raw:
                entries = json.loads(raw)
                assert isinstance(entries, list), "build-log.json must be a JSON array"

    entries.append({
        "index": len(entries) + 1,
        "timestamp": datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=8))).isoformat(),
        "step": step,
        "what": what,
        "why": why,
        "verification": verification,
    })

    with open(log_path, "w", encoding="utf-8") as f:
        json.dump(entries, f, ensure_ascii=False, indent=2)
        f.write("\n")


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("--log", default="build-log.json")
    p.add_argument("--step", required=True)
    p.add_argument("--what", required=True)
    p.add_argument("--why", required=True)
    p.add_argument("--verification", required=True)
    args = p.parse_args()
    append_log(args.log, args.step, args.what, args.why, args.verification)
    print(f"[build-log] Appended step '{args.step}' to {args.log}")
