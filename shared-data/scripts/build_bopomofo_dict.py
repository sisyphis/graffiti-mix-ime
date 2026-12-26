#!/usr/bin/env python3
"""
Build Traditional Chinese Bopomofo dictionary (bopomofo_dict.json) from open-source
OpenVanilla McBopomofo data (MIT License):
https://github.com/openvanilla/McBopomofo

Output format (compact JSON):
{
  "meta": { "source": "...", "charCount": ..., "phraseCount": ... },
  "chars": { "ㄋㄧˇ": ["你", "擬", ...], ... },
  "phrases": { "ㄋㄧˇ ㄏㄠˇ": ["你好", "擬好"], ... }
}
Note: Neutral tone '˙' is normalized to trailing position (e.g. "ㄉㄜ˙") so
handwriting order (Initial + Medial + Final + Tone) always matches directly.
"""
import json
import os
import urllib.request
from collections import defaultdict

BASE_URL = "https://raw.githubusercontent.com/openvanilla/McBopomofo/master/Source/Data"
OUT_PATH = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "bopomofo_dict.json")

TONES = {"ˊ", "ˇ", "ˋ", "˙"}


def normalize_syllable(syl: str) -> str:
    """Ensure neutral tone '˙' is placed at the end (e.g., ˙ㄉㄜ -> ㄉㄜ˙)."""
    syl = syl.strip()
    if syl.startswith("˙") and len(syl) > 1:
        return syl[1:] + "˙"
    return syl


def fetch_lines(filename: str):
    url = f"{BASE_URL}/{filename}"
    print(f"Fetching {url} ...")
    req = urllib.request.Request(url, headers={"User-Agent": "GraffitiMix-IME-Builder/1.0"})
    with urllib.request.urlopen(req, timeout=30) as resp:
        return resp.read().decode("utf-8").splitlines()


def main():
    # 1. Load frequency counts from phrase.occ
    freq = {}
    for line in fetch_lines("phrase.occ"):
        parts = line.strip().split()
        if len(parts) >= 2:
            try:
                freq[parts[0]] = int(parts[1])
            except ValueError:
                pass
    print(f"Loaded {len(freq)} frequency entries.")

    # 2. Load single characters from BPMFBase.txt (prefer big5 common Traditional chars)
    char_map = defaultdict(list)
    seen_char = set()
    for line in fetch_lines("BPMFBase.txt"):
        parts = line.strip().split()
        if len(parts) < 2:
            continue
        ch, reading = parts[0], normalize_syllable(parts[1])
        charset = parts[4] if len(parts) >= 5 else "utf8"
        if len(ch) != 1:
            continue
        # Keep big5 (standard Traditional Chinese) or high-frequency utf8 chars
        if charset != "big5" and freq.get(ch, 0) < 5:
            continue
        key = (reading, ch)
        if key not in seen_char:
            seen_char.add(key)
            char_map[reading].append((freq.get(ch, 0), 0 if charset == "big5" else 1, ch))

    # Sort candidates per reading by frequency descending, then big5 priority
    chars_out = {}
    total_chars = 0
    for reading, items in char_map.items():
        items.sort(key=lambda x: (-x[0], x[1]))
        # Limit obscure tail to top 40 per syllable to keep mobile dictionary compact & fast
        ranked = [c for _, _, c in items[:40]]
        chars_out[reading] = ranked
        total_chars += len(ranked)

    # 3. Load multi-character phrases from BPMFMappings.txt (2-4 chars, ranked by phrase.occ)
    phrase_candidates = []
    for line in fetch_lines("BPMFMappings.txt"):
        parts = line.strip().split()
        if len(parts) < 3:
            continue
        phrase = parts[0]
        if not (2 <= len(phrase) <= 4):
            continue
        occ = freq.get(phrase, 0)
        if occ < 15:
            continue
        readings = " ".join(normalize_syllable(s) for s in parts[1:])
        phrase_candidates.append((occ, readings, phrase))

    phrase_candidates.sort(key=lambda x: -x[0])
    phrase_map = defaultdict(list)
    seen_phrase = set()
    phrase_count = 0
    MAX_PHRASES = 12000

    for occ, readings, phrase in phrase_candidates:
        if phrase_count >= MAX_PHRASES:
            break
        key = (readings, phrase)
        if key in seen_phrase:
            continue
        seen_phrase.add(key)
        if len(phrase_map[readings]) < 8:
            phrase_map[readings].append(phrase)
            phrase_count += 1

    # Ensure core everyday phrases are always present even if threshold shifts
    essential_phrases = {
        "ㄋㄧˇ ㄏㄠˇ": "你好",
        "ㄒㄧㄝˋ ㄒㄧㄝ˙": "謝謝",
        "ㄕㄨ ㄖㄨˋ ㄈㄚˇ": "輸入法",
        "ㄕㄡˇ ㄐㄧ": "手機",
        "ㄊㄞˊ ㄨㄢ": "台灣",
        "ㄓㄨˋ ㄧㄣ": "注音",
        "ㄓㄨㄥ ㄨㄣˊ": "中文",
        "ㄧㄥ ㄨㄣˊ": "英文",
        "ㄐㄧㄣ ㄊㄧㄢ": "今天",
        "ㄇㄧㄥˊ ㄊㄧㄢ": "明天",
        "ㄗㄠˇ ㄢ": "早安",
        "ㄨㄢˇ ㄢ": "晚安",
        "ㄉㄨㄟˋ ㄅㄨˋ ㄑㄧˇ": "對不起",
        "ㄇㄟˊ ㄍㄨㄢ ㄒㄧ˙": "沒關係",
        "ㄕㄡˇ ㄒㄧㄝˇ": "手寫",
        "ㄈㄨˊ ㄏㄠˋ": "符號",
        "ㄕㄨˋ ㄗˋ": "數字",
    }
    for r, p in essential_phrases.items():
        if p not in phrase_map[r]:
            phrase_map[r].insert(0, p)
            phrase_count += 1

    output = {
        "meta": {
            "source": "OpenVanilla McBopomofo (MIT License)",
            "syllableCount": len(chars_out),
            "charEntryCount": total_chars,
            "phraseEntryCount": phrase_count,
        },
        "chars": chars_out,
        "phrases": dict(phrase_map),
    }

    with open(OUT_PATH, "w", encoding="utf-8") as f:
        json.dump(output, f, ensure_ascii=False, separators=(",", ":"))

    size_kb = os.path.getsize(OUT_PATH) / 1024.0
    print(f"Wrote {OUT_PATH} ({size_kb:.1f} KB): {len(chars_out)} syllables, {total_chars} char entries, {phrase_count} phrases.")


if __name__ == "__main__":
    main()
