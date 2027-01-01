"""Aggregate usage records in a specified local JSONL file. Never print message data."""
import argparse
from datetime import datetime
import json
from pathlib import Path


def instant(value):
    parsed = datetime.fromisoformat(value.replace("Z", "+00:00"))
    if parsed.tzinfo is None:
        raise ValueError("specify UTC or a timezone offset")
    return parsed


def summarize(lines, since, until=None):
    if until is not None and until <= since:
        raise ValueError("end must follow start")
    counts = dict(calls=0, fresh_input=0, cached_input=0, output=0, large_inputs=0,
                  large_input_tokens=0)
    for line in lines:
        # Only parse usage entries. In particular, do not inspect commands or tool payloads.
        if b'token_usage_record' not in line[:256].split(b'"payload"', 1)[0]:
            continue
        entry = json.loads(line)
        if entry.get("type") != "token_usage_record":
            continue
        stamp = instant(entry["timestamp"])
        if stamp < since or (until is not None and stamp >= until):
            continue
        usage = entry["payload"]["usage"]
        cached = usage["cached_input_tokens"]
        fresh = usage["input_tokens"] - cached
        output = usage["output_tokens"]
        if min(cached, fresh, output) < 0:
            raise ValueError("invalid usage counters")
        counts["calls"] += 1
        counts["fresh_input"] += fresh
        counts["cached_input"] += cached
        counts["output"] += output
        if fresh > 10000:
            counts["large_inputs"] += 1
            counts["large_input_tokens"] += fresh
    if not counts["calls"]:
        raise ValueError("no usage records in the selected interval")
    counts["uncached_plus_output"] = counts["fresh_input"] + counts["output"]
    return counts


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("log", type=Path)
    parser.add_argument("--since", type=instant, required=True, help="inclusive ISO time with offset")
    parser.add_argument("--until", type=instant, help="exclusive ISO time with offset")
    args = parser.parse_args()
    try:
        with args.log.open("rb") as stream:
            totals = summarize(stream, args.since, args.until)
    except (OSError, ValueError, KeyError, TypeError) as error:
        parser.error(f"Cannot summarize this interval ({type(error).__name__}). Check dates and usage fields.")
    print(json.dumps(totals))


if __name__ == "__main__":
    main()
