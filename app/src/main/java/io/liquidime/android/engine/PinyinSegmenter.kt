package io.liquidime.android.engine

/**
 * Fast forward-maximal Mandarin Pinyin syllable segmenter.
 * Formats raw input like "yetaiboli" -> "ye'tai'bo'li" for the composing preview bar
 * and supplies syllable boundaries to [PinyinTrieEngine] for long-sentence decoding.
 */
object PinyinSegmenter {

    private val VALID_SYLLABLES: HashSet<String> = hashSetOf(
        "a", "ai", "an", "ang", "ao",
        "ba", "bai", "ban", "bang", "bao", "bei", "ben", "beng", "bi", "bian", "biao", "bie", "bin", "bing", "bo", "bu",
        "ca", "cai", "can", "cang", "cao", "ce", "cen", "ceng", "cha", "chai", "chan", "chang", "chao", "che", "chen",
        "cheng", "chi", "chong", "chou", "chu", "chua", "chuai", "chuan", "chuang", "chui", "chun", "chuo", "ci",
        "cong", "cou", "cu", "cuan", "cui", "cun", "cuo",
        "da", "dai", "dan", "dang", "dao", "de", "dei", "den", "deng", "di", "dia", "dian", "diao", "die", "ding",
        "diu", "dong", "dou", "du", "duan", "dui", "dun", "duo",
        "e", "ei", "en", "eng", "er",
        "fa", "fan", "fang", "fei", "fen", "feng", "fo", "fou", "fu",
        "ga", "gai", "gan", "gang", "gao", "ge", "gei", "gen", "geng", "gong", "gou", "gu", "gua", "guai", "guan",
        "guang", "gui", "gun", "guo",
        "ha", "hai", "han", "hang", "hao", "he", "hei", "hen", "heng", "hong", "hou", "hu", "hua", "huai", "huan",
        "huang", "hui", "hun", "huo",
        "ji", "jia", "jian", "jiang", "jiao", "jie", "jin", "jing", "jiong", "jiu", "ju", "juan", "jue", "jun",
        "ka", "kai", "kan", "kang", "kao", "ke", "kei", "ken", "keng", "kong", "kou", "ku", "kua", "kuai", "kuan",
        "kuang", "kui", "kun", "kuo",
        "la", "lai", "lan", "lang", "lao", "le", "lei", "leng", "li", "lia", "lian", "liang", "liao", "lie", "lin",
        "ling", "liu", "lo", "long", "lou", "lu", "luan", "lue", "lun", "luo", "lv", "lve",
        "ma", "mai", "man", "mang", "mao", "me", "mei", "men", "meng", "mi", "mian", "miao", "mie", "min", "ming",
        "miu", "mo", "mou", "mu",
        "na", "nai", "nan", "nang", "nao", "ne", "nei", "nen", "neng", "ni", "nian", "niang", "niao", "nie", "nin",
        "ning", "niu", "nong", "nou", "nu", "nuan", "nue", "nun", "nuo", "nv", "nve",
        "o", "ou",
        "pa", "pai", "pan", "pang", "pao", "pei", "pen", "peng", "pi", "pian", "piao", "pie", "pin", "ping", "po",
        "pou", "pu",
        "qi", "qia", "qian", "qiang", "qiao", "qie", "qin", "qing", "qiong", "qiu", "qu", "quan", "que", "qun",
        "ran", "rang", "rao", "re", "ren", "reng", "ri", "rong", "rou", "ru", "rua", "ruan", "rui", "run", "ruo",
        "sa", "sai", "san", "sang", "sao", "se", "sen", "seng", "sha", "shai", "shan", "shang", "shao", "she", "shei",
        "shen", "sheng", "shi", "shou", "shu", "shua", "shuai", "shuan", "shuang", "shui", "shun", "shuo", "si",
        "song", "sou", "su", "suan", "sui", "sun", "suo",
        "ta", "tai", "tan", "tang", "tao", "te", "tei", "teng", "ti", "tian", "tiao", "tie", "ting", "tong", "tou",
        "tu", "tuan", "tui", "tun", "tuo",
        "wa", "wai", "wan", "wang", "wei", "wen", "weng", "wo", "wu",
        "xi", "xia", "xian", "xiang", "xiao", "xie", "xin", "xing", "xiong", "xiu", "xu", "xuan", "xue", "xun",
        "ya", "yan", "yang", "yao", "ye", "yi", "yin", "ying", "yo", "yong", "you", "yu", "yuan", "yue", "yun",
        "za", "zai", "zan", "zang", "zao", "ze", "zei", "zen", "zeng", "zha", "zhai", "zhan", "zhang", "zhao", "zhe",
        "zhei", "zhen", "zheng", "zhi", "zhong", "zhou", "zhu", "zhua", "zhuai", "zhuan", "zhuang", "zhui", "zhun",
        "zhuo", "zi", "zong", "zou", "zu", "zuan", "zui", "zun", "zuo"
    )

    /**
     * Splits a lowercase ASCII pinyin string into valid syllable slices (with partial tail kept intact).
     */
    fun segment(raw: String): List<String> {
        val n = raw.length
        if (n == 0) return emptyList()
        val result = ArrayList<String>(8)
        var i = 0
        while (i < n) {
            var matched = 0
            val maxLen = minOf(6, n - i)
            for (len in maxLen downTo 1) {
                val sub = raw.substring(i, i + len)
                if (VALID_SYLLABLES.contains(sub)) {
                    // Guard ambiguous boundary like "xian" vs "xi'an" or "fangan" -> "fang'an" vs "fan'gan"
                    if (len > 1 && i + len < n) {
                        val remFirst = raw[i + len]
                        val tailChar = sub[len - 1]
                        if (tailChar == 'n' || tailChar == 'g') {
                            val shorter = raw.substring(i, i + len - 1)
                            val nextStart = raw.substring(i + len - 1, minOf(n, i + len + 2))
                            if (VALID_SYLLABLES.contains(shorter) &&
                                !VALID_SYLLABLES.contains(raw.substring(i + len, minOf(n, i + len + 2))) &&
                                VALID_SYLLABLES.any { it.startsWith(nextStart) }
                            ) {
                                continue
                            }
                        }
                    }
                    matched = len
                    break
                }
            }
            if (matched > 0) {
                result.add(raw.substring(i, i + matched))
                i += matched
            } else {
                // Keep unrecognized partial prefix (e.g. "zh", "sh", "q") as a single token
                result.add(raw.substring(i, i + 1))
                i += 1
            }
        }
        return result
    }

    fun formatDisplay(raw: String): String {
        val parts = segment(raw)
        return parts.joinToString("'")
    }
}
