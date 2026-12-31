#!/usr/bin/env python3
"""Collect public CCTV and satellite TV streams into data/channels.json."""

import argparse
import concurrent.futures
import datetime
import json
import re
import socket
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_OUTPUT = ROOT / "data" / "channels.json"
TEMPLATES = ROOT / "tools" / "channel_templates.json"

SOURCES = [
    "https://iptv-org.github.io/iptv/countries/cn.m3u",
    "https://raw.githubusercontent.com/hujingguang/ChinaIPTV/main/cnTV_AutoUpdate.m3u8",
    "https://raw.githubusercontent.com/best-fan/iptv-sources/main/cn_all.m3u8",
    "https://raw.githubusercontent.com/YanG-1989/m3u/main/Gather.m3u",
]

USER_AGENT = "TVLiveRebuild-SourceUpdater/1.0"


def parse_args():
    parser = argparse.ArgumentParser(description="更新央视和卫视频道公开源")
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT)
    parser.add_argument("--max-per-channel", type=int, default=3)
    parser.add_argument("--candidates-per-channel", type=int, default=8)
    parser.add_argument("--workers", type=int, default=16)
    parser.add_argument("--timeout", type=float, default=8.0)
    parser.add_argument("--no-probe", action="store_true", help="只匹配地址，不进行连通性检测")
    return parser.parse_args()


def read_limited(response, max_bytes):
    body = response.read(max_bytes + 1)
    if len(body) > max_bytes:
        raise ValueError("响应内容过大")
    return body


def fetch(url, timeout, max_bytes=8 * 1024 * 1024, byte_range=False):
    url = url.split("|", 1)[0].strip()
    headers = {"User-Agent": USER_AGENT}
    if byte_range:
        headers["Range"] = "bytes=0-4095"
    request = urllib.request.Request(url, headers=headers)
    started = time.monotonic()
    with urllib.request.urlopen(request, timeout=timeout) as response:
        body = read_limited(response, max_bytes)
        return {
            "status": response.status,
            "url": response.geturl(),
            "content_type": response.headers.get("Content-Type", ""),
            "body": body,
            "elapsed": time.monotonic() - started,
        }


def parse_m3u(text):
    entries = []
    lines = text.splitlines()
    for index, line in enumerate(lines):
        if not line.startswith("#EXTINF"):
            continue
        display_name = line.rsplit(",", 1)[-1].strip()
        logo_match = re.search(r'tvg-logo="([^"]+)"', line, re.IGNORECASE)
        logo = logo_match.group(1) if logo_match else ""
        for next_index in range(index + 1, min(index + 4, len(lines))):
            candidate = lines[next_index].strip()
            if candidate and not candidate.startswith("#"):
                entries.append({"name": display_name, "url": candidate, "logo": logo})
                break
    return entries


def normalize(name):
    value = name.upper().replace("＋", "+")
    value = value.replace("CCTV-5+", "CCTV5PLUS").replace("CCTV5+", "CCTV5PLUS")
    value = value.replace("中央一套", "CCTV1").replace("中央二套", "CCTV2")
    value = value.replace("中央三套", "CCTV3").replace("中央四套", "CCTV4")
    value = value.replace("中央五套", "CCTV5").replace("中央六套", "CCTV6")
    value = value.replace("中央七套", "CCTV7").replace("中央八套", "CCTV8")
    value = value.replace("中央九套", "CCTV9").replace("中央十套", "CCTV10")
    value = value.replace("中央十一套", "CCTV11").replace("中央十二套", "CCTV12")
    value = value.replace("中央十三套", "CCTV13").replace("中央十四套", "CCTV14")
    value = value.replace("中央十五套", "CCTV15").replace("中央十六套", "CCTV16")
    value = value.replace("中央十七套", "CCTV17")
    return re.sub(r"[^0-9A-Z\u4e00-\u9fff]+", "", value)


def match_score(template_name, entry_name):
    normalized_entry = normalize(entry_name)
    best = 0
    for alias in template_name:
        normalized_alias = normalize(alias)
        if not normalized_alias:
            continue
        if normalized_entry == normalized_alias:
            best = max(best, 100)
            continue
        if normalized_entry.startswith(normalized_alias):
            next_index = len(normalized_alias)
            next_character = normalized_entry[next_index:next_index + 1]
            if normalized_alias.startswith("CCTV") and next_character.isdigit():
                continue
            best = max(best, 90)
            continue
        if len(normalized_alias) >= 4 and normalized_alias in normalized_entry:
            best = max(best, 75)
    return best


def candidate_sort_key(candidate):
    quality = any(token in candidate["name"].upper() for token in ["1080", "4K", "HD", "高清", "蓝光"])
    return (
        -candidate["score"],
        0 if candidate["url"].lower().startswith("https://") else 1,
        0 if quality else 1,
        len(candidate["name"]),
    )


def extract_media_url(playlist_url, body):
    text = body.decode("utf-8", "replace")
    if "#EXTM3U" not in text[:200]:
        return None
    lines = [line.strip() for line in text.splitlines() if line.strip() and not line.strip().startswith("#")]
    if not lines:
        return None
    return urllib.parse.urljoin(playlist_url, lines[0])


def probe_candidate(candidate, timeout):
    url = candidate["url"].split("|", 1)[0].strip()
    parsed_url = urllib.parse.urlparse(url)
    path = parsed_url.path.lower()
    if path.endswith((".ts", ".mp4", ".mkv", ".flv")) or any(
        token in url.lower() for token in ("recording_", "merged_")
    ):
        return None
    try:
        response = fetch(url, timeout, max_bytes=512 * 1024, byte_range=True)
        content_type = response["content_type"].lower()
        body = response["body"]
        if response["status"] not in (200, 206):
            return None
        if "text/html" in content_type or len(body) == 0:
            return None

        playlist_text = body.decode("utf-8", "replace")
        if "#EXT-X-ENDLIST" in playlist_text:
            return None
        date_match = re.search(r"#EXT-X-PROGRAM-DATE-TIME:([^\r\n]+)", playlist_text)
        if date_match:
            try:
                program_time = datetime.datetime.fromisoformat(date_match.group(1).replace("Z", "+00:00"))
                now = datetime.datetime.now(datetime.timezone.utc)
                if program_time.timestamp() < now.timestamp() - 2 * 24 * 60 * 60:
                    return None
            except ValueError:
                pass

        media_url = extract_media_url(response["url"], body)
        if not media_url:
            return None
        media_response = fetch(media_url, timeout, max_bytes=64 * 1024, byte_range=True)
        media_type = media_response["content_type"].lower()
        media_body = media_response["body"]
        if media_response["status"] not in (200, 206) or len(media_body) == 0:
            return None
        if "text/html" in media_type:
            return None

        return {
            "url": response["url"],
            "elapsed": response["elapsed"],
            "content_type": response["content_type"],
        }
    except (urllib.error.URLError, socket.timeout, TimeoutError, ValueError, OSError):
        return None


def load_existing(output):
    if not output.exists():
        return {}
    try:
        data = json.loads(output.read_text(encoding="utf-8"))
        return {item["id"]: item for item in data.get("channels", []) if item.get("id")}
    except (OSError, ValueError, KeyError):
        return {}


def main():
    args = parse_args()
    templates = json.loads(TEMPLATES.read_text(encoding="utf-8"))["channels"]
    existing = load_existing(args.output)

    entries = []
    successful_sources = 0
    for source in SOURCES:
        try:
            response = fetch(source, args.timeout)
            source_entries = parse_m3u(response["body"].decode("utf-8", "replace"))
            if source_entries:
                successful_sources += 1
                entries.extend(source_entries)
                print(f"来源接入成功：{source}（{len(source_entries)} 条）")
        except Exception as error:
            print(f"来源接入失败：{source}（{error}）")

    candidates_by_id = {}
    for template in templates:
        matched = []
        for entry in entries:
            score = match_score(template["aliases"], entry["name"])
            if score > 0:
                matched.append({
                    "name": entry["name"],
                    "url": entry["url"],
                    "score": score,
                })
        for old_url in existing.get(template["id"], {}).get("urls", []):
            matched.append({"name": template["name"], "url": old_url, "score": 60})
        unique = {}
        for candidate in matched:
            unique[candidate["url"]] = candidate
        ordered = sorted(unique.values(), key=candidate_sort_key)
        candidates_by_id[template["id"]] = ordered[:args.candidates_per_channel]

    probe_results = {}
    if not args.no_probe:
        jobs = []
        for template in templates:
            for candidate in candidates_by_id[template["id"]]:
                jobs.append((template["id"], candidate))
        with concurrent.futures.ThreadPoolExecutor(max_workers=args.workers) as executor:
            future_map = {
                executor.submit(probe_candidate, candidate, args.timeout): (channel_id, candidate)
                for channel_id, candidate in jobs
            }
            for future in concurrent.futures.as_completed(future_map):
                channel_id, candidate = future_map[future]
                result = future.result()
                if result:
                    probe_results.setdefault(channel_id, []).append(result)

    output_channels = []
    available_count = 0
    for template in templates:
        channel_id = template["id"]
        if args.no_probe:
            urls = [item["url"] for item in candidates_by_id[channel_id][:args.max_per_channel]]
        else:
            results = sorted(
                probe_results.get(channel_id, []),
                key=lambda item: (0 if item["url"].lower().startswith("https://") else 1, item["elapsed"]),
            )
            urls = []
            for result in results:
                if result["url"] not in urls:
                    urls.append(result["url"])
                if len(urls) >= args.max_per_channel:
                    break
        if urls:
            available_count += 1
        output_channels.append({
            "id": channel_id,
            "name": template["name"],
            "category": template["category"],
            "logo": template["logo"],
            "urls": urls,
        })
        print(f"{template['name']}：{len(urls)} 个可用源")

    generated_at = datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=8))).isoformat(timespec="seconds")
    output = {
        "generated_at": generated_at,
        "source_count": successful_sources,
        "channels": output_channels,
    }
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(output, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"\n已写入：{args.output}")
    print(f"频道总数：{len(output_channels)}，有可用源：{available_count}，成功来源：{successful_sources}")


if __name__ == "__main__":
    main()
