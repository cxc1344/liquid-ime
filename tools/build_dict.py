#!/usr/bin/env python3
"""
LiquidIME Compact Static Trie Compiler (Day 3)
==============================================
Compiles pruned Rime-ice (雾凇拼音) `.dict.yaml` files — or the built-in starter
core lexicon when no external rime-ice directory is supplied — into a zero-copy,
mmap-ready binary Trie (`pinyin_trie.bin`).

Binary Layout (Little-Endian, 100% aligned for MappedByteBuffer):
-----------------------------------------------------------------
Header (32 bytes):
  0..4   : magic = b"LIME"
  4..8   : version = 1 (uint32)
  8..12  : node_count (uint32)
  12..16 : entry_count (uint32)
  16..20 : entry_table_offset (uint32)
  20..24 : string_pool_offset (uint32)
  24..28 : string_pool_size (uint32)
  28..32 : reserved (uint32)

Node Array (node_count * 12 bytes, BFS-ordered so children of any node are contiguous):
  0..4   : first_child_idx (uint32)
  4..8   : entry_start_idx (uint32)
  8..10  : packed_meta (uint16): low 8 bits = char_code (a-z or 0 for root), high 8 bits = child_count
  10..12 : entry_count (uint16)

Entry Table (entry_count * 8 bytes, sorted by freq descending per node):
  0..4   : str_offset (uint32, relative to string_pool_offset)
  4..6   : str_byte_len (uint16)
  6..8   : freq (uint16, 1..65535)

String Pool (UTF-8 packed bytes, deduplicated)

Budget Verification:
  8,000 chars + 70,000 words (~78k entries, ~150k nodes) -> ~3.0 MB total (< 5 MB budget).

Usage:
  # 1. Build starter lexicon out-of-the-box (for immediate Day 3 testing):
  python3 tools/build_dict.py --out app/src/main/assets/dict/pinyin_trie.bin

  # 2. Prune & compile full rime-ice repository (keeps top 8,000 chars + 70,000 words):
  python3 tools/build_dict.py --rime-dir /path/to/rime-ice --max-chars 8000 --max-words 70000 \
      --out app/src/main/assets/dict/pinyin_trie.bin
"""

import argparse
import os
import re
import struct
import sys
from collections import defaultdict, deque
from typing import Dict, List, Tuple

# Built-in high-frequency starter Chinese lexicon (pinyin_no_space, word, freq)
# Allows Day 3 APK to type Chinese sentences immediately even before importing full rime-ice.
STARTER_ENTRIES: List[Tuple[str, str, int]] = [
    # High-frequency single characters (core 300+ covering everyday Chinese)
    ("wo", "我", 65000), ("ni", "你", 64500), ("ta", "他", 62000), ("ta", "她", 61500), ("ta", "它", 55000),
    ("de", "的", 65500), ("le", "了", 64000), ("shi", "是", 64800), ("zai", "在", 63500), ("you", "有", 63000),
    ("bu", "不", 63800), ("ren", "人", 62500), ("zhe", "这", 62200), ("na", "那", 60000), ("he", "和", 61800),
    ("da", "大", 60500), ("xiao", "小", 59500), ("zhong", "中", 61000), ("guo", "国", 60800), ("shang", "上", 59800),
    ("xia", "下", 59000), ("lai", "来", 60200), ("qu", "去", 59900), ("dao", "到", 60100), ("shuo", "说", 59600),
    ("yao", "要", 60400), ("jiu", "就", 61200), ("ye", "也", 60600), ("dou", "都", 60300), ("hui", "会", 59700),
    ("ke", "可", 58500), ("yi", "以", 58800), ("yi", "一", 64200), ("er", "二", 56000), ("san", "三", 55800),
    ("si", "四", 54500), ("wu", "五", 54200), ("liu", "六", 53800), ("qi", "七", 53500), ("ba", "八", 53200),
    ("jiu", "九", 53000), ("shi", "十", 54000), ("bai", "百", 51000), ("qian", "千", 50500), ("wan", "万", 52000),
    ("hao", "好", 61500), ("hen", "很", 59200), ("tai", "太", 57500), ("duo", "多", 58200), ("shao", "少", 54800),
    ("neng", "能", 58600), ("xiang", "想", 58400), ("kan", "看", 58300), ("ting", "听", 55200), ("xie", "写", 56400),
    ("zuo", "做", 57800), ("yong", "用", 57600), ("gei", "给", 57400), ("dui", "对", 57900), ("mei", "没", 58900),
    ("ma", "吗", 58100), ("ne", "呢", 56800), ("ba", "吧", 57200), ("a", "啊", 56500), ("o", "哦", 53000),
    ("en", "嗯", 54000), ("ha", "哈", 55000), ("tian", "天", 57700), ("nian", "年", 57300), ("yue", "月", 56200),
    ("ri", "日", 55500), ("shi", "时", 57100), ("fen", "分", 55400), ("miao", "秒", 51200), ("dian", "点", 56900),
    ("jin", "今", 56700), ("ming", "明", 56100), ("zuo", "昨", 53600), ("xian", "现", 56600), ("hou", "后", 56300),
    ("qian", "前", 55900), ("li", "里", 57000), ("wai", "外", 54300), ("zuo", "左", 52800), ("you", "右", 52700),
    ("xin", "新", 56950), ("lao", "老", 54900), ("gao", "高", 55700), ("di", "低", 52600), ("kuai", "快", 56050),
    ("man", "慢", 53400), ("qing", "轻", 53900), ("zhong", "重", 54700), ("mei", "美", 55300), ("zhen", "真", 56450),
    ("ye", "液", 52100), ("tai", "态", 52400), ("bo", "玻", 51800), ("li", "璃", 51700), ("shu", "输", 53100),
    ("ru", "入", 53300), ("fa", "法", 54600), ("an", "安", 55100), ("zhuo", "卓", 51600), ("kai", "开", 56750),
    ("yuan", "源", 53700), ("ji", "极", 53850), ("jian", "简", 53650), ("yin", "隐", 51900), ("si", "私", 52200),
    ("quan", "全", 55600), ("ben", "本", 55450), ("di", "地", 56350), ("ci", "词", 52900), ("ku", "库", 52500),
    ("guang", "光", 54400), ("xue", "学", 55850), ("dong", "动", 55650), ("xiao", "效", 53550), ("zhe", "折", 51400),
    ("she", "射", 51500), ("se", "色", 54100), ("san", "散", 51300), ("tan", "弹", 52300), ("huang", "簧", 50900),
    ("shou", "手", 56150), ("ji", "机", 56250), ("jian", "键", 52850), ("pan", "盘", 52750), ("da", "打", 56550),
    ("zi", "字", 55950), ("si", "丝", 52050), ("hua", "滑", 52950), ("liu", "流", 53950), ("chang", "畅", 52650),
    ("gong", "工", 55350), ("cheng", "程", 54850), ("dai", "代", 54750), ("ma", "码", 53450), ("ce", "测", 53150),
    ("shi", "试", 53250), ("ban", "版", 53050), ("xing", "性", 54650), ("fa", "发", 56850), ("bu", "布", 53350),
    ("xi", "喜", 54550), ("huan", "欢", 54450), ("ai", "爱", 55750), ("chi", "吃", 55250), ("he", "喝", 53750),
    ("wan", "玩", 54250), ("shui", "睡", 53600), ("jiao", "觉", 54350), ("zou", "走", 54950), ("pao", "跑", 53500),
    ("fei", "飞", 53800), ("shui", "水", 54900), ("huo", "火", 53900), ("feng", "风", 54150), ("yu", "雨", 53400),
    ("xue", "雪", 52800), ("shan", "山", 54050), ("hai", "海", 54200), ("cheng", "城", 53650), ("shi", "市", 54300),
    ("jia", "家", 56650), ("lu", "路", 54800), ("che", "车", 55050), ("men", "门", 55150), ("chuang", "窗", 52350),
    ("xin", "心", 56400), ("tou", "头", 55400), ("yan", "眼", 54700), ("kou", "口", 54600), ("er", "耳", 52550),
    ("qing", "请", 55550), ("wen", "问", 55600), ("xie", "谢", 55450), ("dui", "对", 55800), ("qi", "起", 56100),
    ("ge", "个", 62800), ("men", "们", 61400), ("zi", "自", 57450), ("ji", "己", 57350), ("shen", "什", 58700),
    ("me", "么", 58650), ("zen", "怎", 57250), ("yang", "样", 57150), ("wei", "为", 58550), ("yin", "因", 56900),
    ("suo", "所", 56800), ("dan", "但", 57950), ("er", "而", 57550), ("qie", "且", 56000), ("ru", "如", 56500),
    ("guo", "果", 56400), ("zhi", "只", 57650), ("hai", "还", 58450), ("you", "又", 57750), ("zai", "再", 57050),
    ("cai", "才", 57400), ("geng", "更", 57100), ("zui", "最", 58050), ("feichang", "非常", 59000),
    ("bing", "并", 55200), ("cong", "从", 56900), ("xiang", "向", 55700), ("gen", "跟", 55800), ("ba", "把", 58350),
    ("bei", "被", 57850), ("rang", "让", 57500), ("jiao", "叫", 55650), ("shuo", "说", 58950), ("hua", "话", 55900),
    ("shi", "事", 57600), ("qing", "情", 56200), ("yi", "意", 55950), ("si", "思", 55850), ("wen", "文", 55500),
    ("ti", "题", 55400), ("fang", "方", 56050), ("an", "案", 54100), ("ji", "技", 54500), ("shu", "术", 54400),
    ("xiang", "项", 54350), ("mu", "目", 54950), ("ji", "计", 54850), ("hua", "划", 54250), ("wan", "完", 55300),
    ("cheng", "成", 56700), ("kai", "开", 56750), ("shi", "始", 55100), ("jie", "结", 54900), ("shu", "束", 54000),
    ("zheng", "正", 56600), ("chang", "常", 55750), ("zhi", "直", 55650), ("jie", "接", 55850), ("quan", "全", 55600),
    ("bu", "部", 55550), ("yi", "已", 57000), ("jing", "经", 56950), ("xu", "需", 55350), ("yao", "要", 56250),
    ("zhun", "准", 54650), ("bei", "备", 54550), ("jin", "进", 55900), ("xing", "行", 56150), ("yun", "运", 54750),
    ("suan", "算", 54450), ("su", "速", 54300), ("du", "度", 55250), ("nei", "内", 55450), ("cun", "存", 54500),
    ("ti", "体", 55150), ("ji", "积", 53850), ("ya", "压", 53950), ("suo", "缩", 53450), ("jing", "精", 54200),
    ("jian", "简", 53800), ("zhi", "智", 54150), ("neng", "能", 55800), ("yu", "预", 53700), ("ce", "测", 53650),

    # High-frequency everyday & tech multi-character words
    ("nihao", "你好", 65000), ("ninhao", "您好", 58000), ("xiexie", "谢谢", 64000),
    ("duibuqi", "对不起", 61000), ("meiguanxi", "没关系", 60500), ("zaijian", "再见", 60000),
    ("women", "我们", 64500), ("nimen", "你们", 62000), ("tamen", "他们", 62500), ("tamen", "她们", 59000),
    ("zhege", "这个", 64200), ("nage", "那个", 63500), ("shenme", "什么", 64400), ("zenme", "怎么", 63800),
    ("zenmeyang", "怎么样", 61500), ("weishenme", "为什么", 62800), ("yinwei", "因为", 62600), ("suoyi", "所以", 62700),
    ("danshi", "但是", 63200), ("erqie", "而且", 61200), ("ruguo", "如果", 63000), ("suiran", "虽然", 60800),
    ("keyi", "可以", 64100), ("bukeyi", "不可以", 58500), ("meiyou", "没有", 64300), ("bushi", "不是", 63600),
    ("jiushi", "就是", 63400), ("haishi", "还是", 62900), ("huozhe", "或者", 60600), ("yijing", "已经", 63100),
    ("xianzai", "现在", 63300), ("jintian", "今天", 63700), ("mingtian", "明天", 62400), ("zuotian", "昨天", 61400),
    ("shijian", "时间", 62950), ("difang", "地方", 61100), ("shihou", "时候", 62200), ("dongxi", "东西", 61300),
    ("wenti", "问题", 62850), ("fangfa", "方法", 60900), ("fangan", "方案", 60400), ("yisi", "意思", 60700),
    ("zhidao", "知道", 63550), ("buzhidao", "不知道", 61900), ("juede", "觉得", 62300), ("xihuan", "喜欢", 62750),
    ("xuyao", "需要", 62650), ("yinggai", "应该", 62100), ("keneng", "可能", 62350), ("yiding", "一定", 61800),
    ("zhenhao", "真好", 58200), ("taihaole", "太好了", 59500), ("meiwenti", "没问题", 61600), ("haode", "好的", 63900),
    ("xingle", "行了", 57000), ("keyide", "可以的", 59200), ("kankan", "看看", 60300), ("shishi", "试试", 59800),
    ("zhongguo", "中国", 63850), ("beijing", "北京", 61200), ("shanghai", "上海", 61300), ("shenzhen", "深圳", 60800),
    ("hangzhou", "杭州", 60200), ("xinjiapo", "新加坡", 60100), ("pengyou", "朋友", 61700), ("jiaren", "家人", 59600),
    ("gongzuo", "工作", 62450), ("xuexi", "学习", 61850), ("shenghuo", "生活", 61650), ("kaixin", "开心", 61450),
    ("kuaile", "快乐", 60950), ("jiayou", "加油", 61550), ("xinku", "辛苦", 59400), ("xiuxi", "休息", 60150),
    ("chifan", "吃饭", 61250), ("shuijiao", "睡觉", 60750), ("shangban", "上班", 60550), ("xiaban", "下班", 60450),
    ("shouji", "手机", 62550), ("diannao", "电脑", 61350), ("wangluo", "网络", 60650), ("ruanjian", "软件", 60500),
    ("xitong", "系统", 61150), ("chengxu", "程序", 60350), ("daima", "代码", 61750), ("kaiyuan", "开源", 62900),
    ("anzhuo", "安卓", 62250), ("shurufa", "输入法", 63950), ("jianpan", "键盘", 62150), ("dazi", "打字", 62050),
    ("yetaiboli", "液态玻璃", 64900), ("yetai", "液态", 62400), ("boli", "玻璃", 62300), ("toujing", "透镜", 60850),
    ("zheshe", "折射", 60400), ("sesan", "色散", 60300), ("gaoguang", "高光", 60500), ("dongxiao", "动效", 61400),
    ("tanhuang", "弹簧", 60600), ("sihua", "丝滑", 61950), ("liuchang", "流畅", 61850), ("jijian", "极简", 61600),
    ("yinsi", "隐私", 61700), ("anquan", "安全", 62000), ("bendi", "本地", 61500), ("ciku", "词库", 61300),
    ("wusong", "雾凇", 60900), ("pinyin", "拼音", 62600), ("houxuan", "候选", 60700), ("houxuanci", "候选词", 61100),
    ("yuce", "预测", 60950), ("lianxi", "联系", 59800), ("ceshi", "测试", 61900), ("xingneng", "性能", 61650),
    ("tiji", "体积", 60450), ("neicun", "内存", 60850), ("youhua", "优化", 61750), ("xiangmu", "项目", 62100),
    ("jindu", "进度", 60650), ("wancheng", "完成", 62400), ("kaishi", "开始", 62350), ("jieshu", "结束", 61050),
    ("zhijie", "直接", 62250), ("quanbu", "全部", 61950), ("zhengchang", "正常", 61550), ("feichang", "非常", 62650),
    ("tebie", "特别", 61600), ("zhenshi", "真实", 60400), ("wuli", "物理", 60800), ("guangxue", "光学", 60750),
    ("chongci", "冲刺", 60550), ("banben", "版本", 61250), ("fabu", "发布", 61350), ("tishi", "提示", 60250),
    ("shezhi", "设置", 61450), ("qiehuan", "切换", 60950), ("fankui", "反馈", 60600), ("zhendong", "震动", 60350),
    ("shiyong", "使用", 62150), ("tiyan", "体验", 61800), ("sheji", "设计", 61500), ("kaifa", "开发", 62050),
    ("gongcheng", "工程", 60700), ("jiagou", "架构", 60900), ("yinqing", "引擎", 61150), ("suanfa", "算法", 61200),
    ("shuju", "数据", 61900), ("wenjian", "文件", 61400), ("mulu", "目录", 59700), ("biaodian", "标点", 59900),
    ("fuhao", "符号", 60100), ("shuzi", "数字", 60300), ("guangbiao", "光标", 60400), ("huadong", "滑动", 60750),
    ("kongge", "空格", 60500), ("shanchu", "删除", 60850), ("huiche", "回车", 60150), ("shangping", "上屏", 60650),
    ("changju", "长句", 60200), ("lianda", "连打", 60450), ("zixuexi", "自学习", 60300), ("duxinshu", "读心术", 60550),
]

HANZI_RE = re.compile(r"^[\u4e00-\u9fff]+$")
PINYIN_CLEAN_RE = re.compile(r"[^a-z]")


def load_rime_ice(rime_dir: str, max_chars: int, max_words: int) -> List[Tuple[str, str, int]]:
    """
    Prunes a rime-ice repository (`cn_dicts/8105.dict.yaml` + `cn_dicts/base.dict.yaml`)
    strictly keeping top `max_chars` single characters + top `max_words` multi-char words.
    """
    candidates = [
        os.path.join(rime_dir, "cn_dicts", "8105.dict.yaml"),
        os.path.join(rime_dir, "cn_dicts", "base.dict.yaml"),
        os.path.join(rime_dir, "8105.dict.yaml"),
        os.path.join(rime_dir, "base.dict.yaml"),
    ]
    existing = [p for p in candidates if os.path.isfile(p)]
    if not existing:
        raise FileNotFoundError(f"No rime-ice dict.yaml found under {rime_dir}")

    single_chars: Dict[Tuple[str, str], int] = {}
    multi_words: Dict[Tuple[str, str], int] = {}

    for path in existing:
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
                word = parts[0].strip()
                if not HANZI_RE.match(word):
                    continue
                py = PINYIN_CLEAN_RE.sub("", parts[1].lower())
                if not py or len(py) > 32:
                    continue
                raw_freq = int(parts[2]) if len(parts) >= 3 and parts[2].isdigit() else 100
                key = (py, word)
                target = single_chars if len(word) == 1 else multi_words
                if raw_freq > target.get(key, -1):
                    target[key] = raw_freq

    top_chars = sorted(single_chars.items(), key=lambda kv: kv[1], reverse=True)[:max_chars]
    top_words = sorted(multi_words.items(), key=lambda kv: kv[1], reverse=True)[:max_words]

    # Normalize frequencies into uint16 [1, 65535] preserving rank order
    combined = top_chars + top_words
    if not combined:
        return []
    max_f = max(v for _, v in combined) or 1
    out: List[Tuple[str, str, int]] = []
    for (py, word), raw_f in combined:
        norm = max(1, min(65535, int((raw_f / max_f) ** 0.35 * 65535)))
        out.append((py, word, norm))
    return out


class TrieBuilderNode:
    __slots__ = ("char_code", "children", "entries")

    def __init__(self, char_code: int = 0):
        self.char_code = char_code
        self.children: Dict[int, "TrieBuilderNode"] = {}
        self.entries: List[Tuple[str, int]] = []


def compile_trie_bin(entries: List[Tuple[str, str, int]], out_path: str) -> dict:
    # Deduplicate (py, word) keeping max freq
    dedup: Dict[Tuple[str, str], int] = {}
    for py, word, freq in entries:
        clean_py = PINYIN_CLEAN_RE.sub("", py.lower())
        if not clean_py or not word:
            continue
        k = (clean_py, word)
        if freq > dedup.get(k, -1):
            dedup[k] = max(1, min(65535, int(freq)))

    root = TrieBuilderNode(0)
    for (py, word), freq in dedup.items():
        node = root
        for ch in py:
            code = ord(ch)
            nxt = node.children.get(code)
            if nxt is None:
                nxt = TrieBuilderNode(code)
                node.children[code] = nxt
            node = nxt
        node.entries.append((word, freq))

    # BFS flattening so every node's children are stored contiguously and sorted by char_code
    nodes: List[TrieBuilderNode] = []
    first_child_indices: List[int] = []
    queue = deque([root])
    nodes.append(root)
    first_child_indices.append(0)

    idx = 0
    while idx < len(nodes):
        cur = nodes[idx]
        if cur.children:
            first_child_indices[idx] = len(nodes)
            for code in sorted(cur.children.keys()):
                nodes.append(cur.children[code])
                first_child_indices.append(0)
        else:
            first_child_indices[idx] = 0
        idx += 1

    # Build deduplicated UTF-8 string pool + entry table
    str_offsets: Dict[str, Tuple[int, int]] = {}
    str_pool = bytearray()
    entry_records: List[Tuple[int, int, int]] = []  # (str_offset, byte_len, freq)
    node_records: List[Tuple[int, int, int, int]] = []  # (first_child, entry_start, packed_meta, entry_count)

    for i, node in enumerate(nodes):
        child_count = len(node.children)
        assert child_count <= 255, f"Too many children: {child_count}"
        packed_meta = (child_count << 8) | (node.char_code & 0xFF)

        if node.entries:
            node.entries.sort(key=lambda x: x[1], reverse=True)
            # Cap per-pinyin candidates to 64 to keep binary tight & lookup O(1)
            trimmed = node.entries[:64]
            entry_start = len(entry_records)
            for word, freq in trimmed:
                if word not in str_offsets:
                    raw = word.encode("utf-8")
                    str_offsets[word] = (len(str_pool), len(raw))
                    str_pool.extend(raw)
                off, blen = str_offsets[word]
                entry_records.append((off, blen, freq))
            entry_count = len(trimmed)
        else:
            entry_start = 0
            entry_count = 0

        node_records.append((first_child_indices[i], entry_start, packed_meta, entry_count))

    header_size = 32
    node_table_size = len(node_records) * 12
    entry_table_offset = header_size + node_table_size
    entry_table_size = len(entry_records) * 8
    string_pool_offset = entry_table_offset + entry_table_size
    string_pool_size = len(str_pool)

    os.makedirs(os.path.dirname(os.path.abspath(out_path)), exist_ok=True)
    with open(out_path, "wb") as f:
        f.write(struct.pack(
            "<4sIIIIIII",
            b"LIME",
            1,
            len(node_records),
            len(entry_records),
            entry_table_offset,
            string_pool_offset,
            string_pool_size,
            0,
        ))
        for first_child, entry_start, packed_meta, entry_count in node_records:
            f.write(struct.pack("<IIHH", first_child, entry_start, packed_meta, entry_count))
        for off, blen, freq in entry_records:
            f.write(struct.pack("<IHH", off, blen, freq))
        f.write(str_pool)

    total_bytes = os.path.getsize(out_path)
    return {
        "nodes": len(node_records),
        "entries": len(entry_records),
        "unique_words": len(str_offsets),
        "bytes": total_bytes,
    }


def main():
    parser = argparse.ArgumentParser(description="Compile rime-ice or starter lexicon into mmap LIME Trie (.bin)")
    parser.add_argument("--rime-dir", type=str, default="", help="Path to cloned rime-ice repo (optional)")
    parser.add_argument("--max-chars", type=int, default=8000, help="Max single Chinese chars to retain")
    parser.add_argument("--max-words", type=int, default=70000, help="Max multi-char words to retain")
    parser.add_argument("--out", type=str, required=True, help="Output .bin path")
    args = parser.parse_args()

    if args.rime_dir:
        entries = load_rime_ice(args.rime_dir, args.max_chars, args.max_words)
        source = f"rime-ice ({args.rime_dir})"
    else:
        entries = STARTER_ENTRIES
        source = "built-in starter core lexicon"

    stats = compile_trie_bin(entries, args.out)
    print(f"[LiquidIME Dict] Compiled {source} -> {args.out}")
    print(
        f"  Nodes: {stats['nodes']:,} | Entries: {stats['entries']:,} | "
        f"Unique words: {stats['unique_words']:,} | Size: {stats['bytes']:,} bytes ({stats['bytes']/1024:.1f} KB)"
    )


if __name__ == "__main__":
    main()
