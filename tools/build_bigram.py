#!/usr/bin/env python3
"""
LiquidIME Static Bigram Compiler (Day 7 -> v1.1 Full Corpus)
=============================================================
Compiles up to 30,000 high-frequency Chinese Bigram transitions (`prev_word -> next_word`, weight)
into a zero-copy, mmap-ready binary table (`bigram.bin`, < 1 MB budget).

Supports:
1. `--rime-dir`: Extracts real Chinese collocations from rime-ice `base.dict.yaml`
   (splitting high-frequency 2/3/4-char compounds + merging conversational STARTER_BIGRAMS).
2. `--tsv`: Reads custom `prev_word<TAB>next_word<TAB>freq` TSV.
"""

import argparse
import os
import re
import struct
from collections import defaultdict
from typing import Dict, List, Tuple

HANZI_RE = re.compile(r"^[\u4e00-\u9fff]+$")

STARTER_BIGRAMS: List[Tuple[str, str, int]] = [
    ("我", "喜欢", 64000), ("我", "觉得", 63500), ("我", "想", 63000), ("我", "们", 62800), ("我", "已经", 61500), ("我", "现在", 61000),
    ("你", "好", 65000), ("你", "觉得", 62000), ("你", "现在", 61500), ("你", "可以", 61200), ("你", "们", 61000), ("你", "看", 60500),
    ("你好", "请问", 62000), ("你好", "吗", 61500), ("你好", "呀", 61000), ("你好", "世界", 59000),
    ("我们", "可以", 63500), ("我们", "现在", 62500), ("我们", "一起", 62000), ("我们", "已经", 61500), ("我们", "需要", 61000),
    ("这个", "项目", 62500), ("这个", "方案", 62000), ("这个", "问题", 61800), ("这个", "效果", 61500), ("这个", "设计", 61000),
    ("什么", "时候", 64000), ("什么", "意思", 63000), ("什么", "问题", 62000), ("什么", "情况", 61500),
    ("怎么", "样", 64500), ("怎么", "办", 63500), ("怎么", "做", 62500), ("怎么", "用", 62000),
    ("可以", "直接", 63000), ("可以", "试试", 62000), ("可以", "吗", 61800), ("可以", "的", 61500), ("可以", "开始", 61000),
    ("没有", "问题", 64500), ("没有", "关系", 62500), ("没有", "时间", 61500), ("没有", "办法", 61000),
    ("今天", "天气", 63000), ("今天", "开始", 62500), ("今天", "完成", 62000), ("今天", "晚上", 61500), ("今天", "下午", 61000),
    ("明天", "见", 63500), ("明天", "上午", 62000), ("明天", "继续", 61800), ("明天", "发布", 61200),
    ("现在", "开始", 63000), ("现在", "就", 62500), ("现在", "可以", 62000), ("现在", "已经", 61500),
    ("已经", "完成", 64000), ("已经", "可以", 62500), ("已经", "测试", 62000), ("已经", "发布", 61500),
    ("喜欢", "液态玻璃", 64500), ("喜欢", "这个", 63000), ("喜欢", "简洁", 61500), ("喜欢", "极简", 61000),
    ("液态玻璃", "效果", 64000), ("液态玻璃", "输入法", 63500), ("液态玻璃", "动效", 63000), ("液态玻璃", "折射", 62000),
    ("开源", "项目", 63500), ("开源", "输入法", 63000), ("开源", "安卓", 62500), ("开源", "发布", 62000),
    ("安卓", "输入法", 64500), ("安卓", "手机", 62500), ("安卓", "开发", 62000), ("安卓", "版本", 61500),
    ("输入法", "体验", 63500), ("输入法", "体积", 63000), ("输入法", "词库", 62500), ("输入法", "非常", 62000),
    ("非常", "流畅", 64000), ("非常", "丝滑", 63800), ("非常", "好", 63500), ("非常", "快", 62500), ("非常", "喜欢", 62000),
    ("直接", "开始", 63000), ("直接", "使用", 62500), ("直接", "测试", 62000), ("直接", "发布", 61500),
    ("本地", "词库", 63500), ("本地", "预测", 63000), ("本地", "离线", 62500), ("本地", "隐私", 62000),
    ("隐私", "安全", 65000), ("性能", "优化", 64000), ("性能", "测试", 63000), ("体积", "压缩", 63000),
    ("谢谢", "你", 63500), ("谢谢", "大家", 62500), ("好的", "没问题", 64000), ("好的", "收到", 63000),
    ("工作", "顺利", 63000), ("辛苦", "了", 64500), ("加油", "冲刺", 62500), ("测试", "通过", 63500),
    ("代码", "已经", 63000), ("代码", "提交", 62500), ("版本", "发布", 63000), ("开始", "测试", 62500),
    ("需要", "优化", 62500), ("需要", "测试", 62000), ("需要", "时间", 61500), ("觉得", "非常", 62500),
    ("因为", "所以", 62000), ("如果", "可以", 63000), ("如果", "没有", 62500), ("但是", "现在", 62000),
]


def fnv1a_64(text: str) -> int:
    h = 0xCBF29CE484222325
    for b in text.encode("utf-8"):
        h ^= b
        h = (h * 0x100000001B3) & 0xFFFFFFFFFFFFFFFF
    return h


def load_from_rime(rime_dir: str, max_edges: int) -> List[Tuple[str, str, int]]:
    candidates = [
        os.path.join(rime_dir, "cn_dicts", "base.dict.yaml"),
        os.path.join(rime_dir, "base.dict.yaml"),
    ]
    path = next((p for p in candidates if os.path.isfile(p)), None)
    if not path:
        raise FileNotFoundError(f"base.dict.yaml not found under {rime_dir}")

    # Collect valid 1-2 char words so we only split compounds into real words
    known_words: Dict[str, int] = {}
    compounds: List[Tuple[str, int]] = []

    in_body = False
    with open(path, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            if not in_body:
                if line == "...":
                    in_body = True
                continue
            parts = line.split("\t")
            if len(parts) < 2:
                continue
            w = parts[0].strip()
            if not HANZI_RE.match(w):
                continue
            freq = int(parts[2]) if len(parts) >= 3 and parts[2].isdigit() else 100
            if 1 <= len(w) <= 2:
                if freq > known_words.get(w, 0):
                    known_words[w] = freq
            if 2 <= len(w) <= 6 and freq >= 50:
                compounds.append((w, freq))

    # Extract collocation pairs: 4-char -> (2+2), 3-char -> (2+1 or 1+2), 2-char -> (1+1 high-freq)
    pair_scores: Dict[Tuple[str, str], int] = {}
    for w, freq in compounds:
        L = len(w)
        if L == 4:
            p, n = w[:2], w[2:]
            if p in known_words and n in known_words:
                pair_scores[(p, n)] = max(pair_scores.get((p, n), 0), freq)
        elif L == 3:
            p1, n1 = w[:2], w[2:]
            if p1 in known_words:
                pair_scores[(p1, n1)] = max(pair_scores.get((p1, n1), 0), freq)
            p2, n2 = w[:1], w[1:]
            if n2 in known_words:
                pair_scores[(p2, n2)] = max(pair_scores.get((p2, n2), 0), freq)
        elif L == 2 and freq >= 5000:
            pair_scores[(w[:1], w[1:])] = max(pair_scores.get((w[:1], w[1:]), 0), freq // 2)

    top_rime = sorted(pair_scores.items(), key=lambda kv: kv[1], reverse=True)[: max_edges - len(STARTER_BIGRAMS)]
    max_f = max((v for _, v in top_rime), default=1) or 1

    out: List[Tuple[str, str, int]] = list(STARTER_BIGRAMS)
    for (p, n), raw_f in top_rime:
        norm = max(1, min(60000, int((raw_f / max_f) ** 0.35 * 60000)))
        out.append((p, n, norm))
    return out


def load_tsv(path: str, max_edges: int) -> List[Tuple[str, str, int]]:
    rows = []
    with open(path, "r", encoding="utf-8") as f:
        for line in f:
            parts = line.strip().split("\t")
            if len(parts) < 2:
                continue
            prev_w, next_w = parts[0].strip(), parts[1].strip()
            if not prev_w or not next_w:
                continue
            w = int(parts[2]) if len(parts) >= 3 and parts[2].isdigit() else 100
            rows.append((prev_w, next_w, w))
    rows.sort(key=lambda x: x[2], reverse=True)
    rows = rows[:max_edges]
    if not rows:
        return []
    max_w = max(r[2] for r in rows) or 1
    return [(p, n, max(1, min(65535, int((w / max_w) ** 0.4 * 65535)))) for p, n, w in rows]


def compile_bigram_bin(pairs: List[Tuple[str, str, int]], out_path: str) -> dict:
    grouped: Dict[int, Dict[str, int]] = defaultdict(dict)
    for prev_w, next_w, weight in pairs:
        h = fnv1a_64(prev_w)
        cur = grouped[h].get(next_w, 0)
        if weight > cur:
            grouped[h][next_w] = max(1, min(65535, int(weight)))

    sorted_hashes = sorted(grouped.keys())
    str_offsets: Dict[str, Tuple[int, int]] = {}
    str_pool = bytearray()
    key_records: List[Tuple[int, int, int]] = []
    edge_records: List[Tuple[int, int, int]] = []

    for h in sorted_hashes:
        edges = sorted(grouped[h].items(), key=lambda kv: kv[1], reverse=True)[:16]
        start = len(edge_records)
        for next_w, weight in edges:
            if next_w not in str_offsets:
                raw = next_w.encode("utf-8")
                str_offsets[next_w] = (len(str_pool), len(raw))
                str_pool.extend(raw)
            off, blen = str_offsets[next_w]
            edge_records.append((off, blen, weight))
        key_records.append((h, start, len(edges)))

    header_size = 32
    key_table_size = len(key_records) * 16
    edge_table_offset = header_size + key_table_size
    edge_table_size = len(edge_records) * 8
    string_pool_offset = edge_table_offset + edge_table_size
    string_pool_size = len(str_pool)

    os.makedirs(os.path.dirname(os.path.abspath(out_path)), exist_ok=True)
    with open(out_path, "wb") as f:
        f.write(struct.pack(
            "<4sIIIIIII",
            b"LBG1",
            1,
            len(key_records),
            len(edge_records),
            edge_table_offset,
            string_pool_offset,
            string_pool_size,
            0,
        ))
        for h, start, cnt in key_records:
            f.write(struct.pack("<QIHH", h, start, cnt, 0))
        for off, blen, w in edge_records:
            f.write(struct.pack("<IHH", off, blen, w))
        f.write(str_pool)

    return {
        "keys": len(key_records),
        "edges": len(edge_records),
        "bytes": os.path.getsize(out_path),
    }


def main():
    parser = argparse.ArgumentParser(description="Compile static Chinese Bigram table into mmap LBG1 (.bin)")
    parser.add_argument("--rime-dir", type=str, default="", help="Path to rime-ice dir for collocation extraction")
    parser.add_argument("--tsv", type=str, default="", help="Optional TSV file: prev_word<TAB>next_word<TAB>freq")
    parser.add_argument("--max-edges", type=int, default=30000, help="Max bigram transitions to keep")
    parser.add_argument("--out", type=str, required=True, help="Output .bin path")
    args = parser.parse_args()

    if args.rime_dir:
        pairs = load_from_rime(args.rime_dir, args.max_edges)
    elif args.tsv:
        pairs = load_tsv(args.tsv, args.max_edges)
    else:
        pairs = STARTER_BIGRAMS

    stats = compile_bigram_bin(pairs, args.out)
    print(
        f"[LiquidIME Bigram] Compiled -> {args.out} | "
        f"Keys: {stats['keys']:,} | Edges: {stats['edges']:,} | Size: {stats['bytes']:,} bytes ({stats['bytes']/1024:.1f} KB)"
    )


if __name__ == "__main__":
    main()
