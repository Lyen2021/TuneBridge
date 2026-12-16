package com.tunebridge.app.domain.matching

import java.util.Locale

/**
 * 曲名、歌手与版本标签的轻量级文本规范化工具
 */
object TextNormalizer {

    enum class VersionTag {
        LIVE,
        DJ_REMIX,
        INSTRUMENTAL,
        COVER,
        ACOUSTIC,
        DEMO
    }

    data class NormalizedTitle(
        val core: String,
        val fullNormalized: String,
        val versionTags: Set<VersionTag>
    )

    private val bracketRegex = Regex("""[（(【\[]([^）)】\]]+)[）)】\]]""")
    private val featRegex = Regex("""\b(feat\.?|ft\.?|featuring)\b.*$""", RegexOption.IGNORE_CASE)
    private val whitespaceRegex = Regex("""\s+""")
    private val punctuationRegex = Regex("""[·•・,，.。!！?？'‘’"“”:：;；\-—_~～/\\|]+""")
    private val artistSplitter = Regex("""\s*(?:/|、|&|;|；|,|，|\bfeat\.?\b|\bft\.?\b)\s*""", RegexOption.IGNORE_CASE)

    /**
     * 常见音乐领域繁体转简体映射（轻量且无外部字典包依赖）
     */
    private val tradToSimpMap: Map<Char, Char> = mapOf(
        '愛' to '爱', '國' to '国', '華' to '华', '語' to '语', '樂' to '乐',
        '歌' to '歌', '聲' to '声', '聽' to '听', '說' to '说', '這' to '这',
        '個' to '个', '為' to '为', '們' to '们', '來' to '来', '時' to '时',
        '間' to '间', '開' to '开', '關' to '关', '夢' to '梦', '想' to '想',
        '風' to '风', '雲' to '云', '雨' to '雨', '電' to '电', '飛' to '飞',
        '鳥' to '鸟', '魚' to '鱼', '龍' to '龙', '鳳' to '凤', '馬' to '马',
        '車' to '车', '門' to '门', '問' to '问', '題' to '题', '寫' to '写',
        '畫' to '画', '書' to '书', '學' to '学', '習' to '习', '會' to '会',
        '對' to '对', '錯' to '错', '真' to '真', '假' to '假', '紅' to '红',
        '藍' to '蓝', '綠' to '绿', '黃' to '黄', '黑' to '黑', '白' to '白',
        '點' to '点', '線' to '线', '面' to '面', '體' to '体', '頭' to '头',
        '臉' to '脸', '眼' to '眼', '淚' to '泪', '笑' to '笑', '哭' to '哭',
        '痛' to '痛', '傷' to '伤', '戀' to '恋', '情' to '情', '緣' to '缘',
        '離' to '离', '別' to '别', '見' to '见', '忘' to '忘', '記' to '记',
        '憶' to '忆', '思' to '思', '念' to '念', '歸' to '归', '去' to '去',
        '還' to '还', '沒' to '没', '無' to '无', '有' to '有', '與' to '与',
        '和' to '和', '或' to '或', '從' to '从', '向' to '向', '給' to '给',
        '讓' to '让', '被' to '被', '把' to '把', '將' to '将', '總' to '总',
        '實' to '实', '際' to '际', '現' to '现', '在' to '在', '過' to '过',
        '經' to '经', '歷' to '历', '史' to '史', '界' to '界', '世' to '世',
        '塵' to '尘', '埃' to '埃', '光' to '光', '陰' to '阴', '陽' to '阳',
        '夜' to '夜', '晝' to '昼', '星' to '星', '辰' to '辰', '海' to '海',
        '浪' to '浪', '島' to '岛', '山' to '山', '川' to '川', '河' to '河',
        '輪' to '轮', '迴' to '回', '轉' to '转', '動' to '动', '靜' to '静',
        '溫' to '温', '暖' to '暖', '冷' to '冷', '熱' to '热', '單' to '单',
        '雙' to '双', '獨' to '独', '孤' to '孤', '寂' to '寂', '寞' to '寞',
        '歡' to '欢', '喜' to '喜', '悲' to '悲', '哀' to '哀', '怒' to '怒',
        '倫' to '伦', '傑' to '杰', '杰' to '杰', '陳' to '陈', '張' to '张',
        '劉' to '刘', '楊' to '杨', '趙' to '赵', '吳' to '吴', '周' to '周',
        '孫' to '孙', '鄭' to '郑', '謝' to '谢', '鄧' to '邓', '許' to '许',
        '蔡' to '蔡', '葉' to '叶', '蘇' to '苏', '盧' to '卢', '羅' to '罗',
        '梁' to '梁', '蕭' to '萧', '潘' to '潘', '蔣' to '蒋', '鍾' to '钟',
        '奕' to '奕', '迅' to '迅', '榮' to '荣', '輝' to '辉', '達' to '达',
        '詩' to '诗', '韻' to '韵', '調' to '调', '曲' to '曲', '詞' to '词',
        '專' to '专', '輯' to '辑', '版' to '版', '純' to '纯', '伴' to '伴',
        '奏' to '奏', '現' to '现', '場' to '场', '演' to '演', '唱' to '唱',
        '會' to '会', '翻' to '翻', '錄' to '录', '音' to '音', '室' to '室'
    )

    /**
     * 常见跨语言歌手别名映射（小写 -> 统一键）
     */
    private val artistAliasMap: Map<String, String> = mapOf(
        "jay chou" to "周杰伦",
        "周杰伦" to "周杰伦",
        "eason chan" to "陈奕迅",
        "陈奕迅" to "陈奕迅",
        "jj lin" to "林俊杰",
        "林俊杰" to "林俊杰",
        "g.e.m." to "邓紫棋",
        "gem" to "邓紫棋",
        "邓紫棋" to "邓紫棋",
        "mayday" to "五月天",
        "五月天" to "五月天",
        "jolin tsai" to "蔡依林",
        "蔡依林" to "蔡依林",
        "faye wong" to "王菲",
        "王菲" to "王菲",
        "jacky cheung" to "张学友",
        "张学友" to "张学友",
        "andy lau" to "刘德华",
        "刘德华" to "刘德华",
        "leslie cheung" to "张国荣",
        "张国荣" to "张国荣",
        "david tao" to "陶喆",
        "陶喆" to "陶喆",
        "leehom wang" to "王力宏",
        "王力宏" to "王力宏",
        "stefanie sun" to "孙燕姿",
        "孙燕姿" to "孙燕姿",
        "fish leong" to "梁静茹",
        "梁静茹" to "梁静茹",
        "sodagreen" to "苏打绿",
        "苏打绿" to "苏打绿",
        "silence wang" to "汪苏泷",
        "汪苏泷" to "汪苏泷",
        "joker xue" to "薛之谦",
        "薛之谦" to "薛之谦",
        "li ronghao" to "李荣浩",
        "李荣浩" to "李荣浩",
        "mao buyi" to "毛不易",
        "毛不易" to "毛不易",
        "zhou shen" to "周深",
        "周深" to "周深",
        "yoga lin" to "林宥嘉",
        "林宥嘉" to "林宥嘉",
        "hebe tien" to "田馥甄",
        "田馥甄" to "田馥甄",
        "khalil fong" to "方大同",
        "方大同" to "方大同",
        "crowd lu" to "卢广仲",
        "卢广仲" to "卢广仲"
    )

    fun toSimplified(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            sb.append(tradToSimpMap[ch] ?: ch)
        }
        return sb.toString()
    }

    fun normalizeBasic(input: String): String {
        val simp = toSimplified(input).lowercase(Locale.ROOT).trim()
        return simp
            .replace(punctuationRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()
    }

    fun normalizeTitle(rawTitle: String): NormalizedTitle {
        val simp = toSimplified(rawTitle).lowercase(Locale.ROOT).trim()
        val tags = detectVersionTags(simp)

        val withoutBrackets = simp.replace(bracketRegex, " ")
        val withoutFeat = withoutBrackets.replace(featRegex, " ")
        val core = withoutFeat
            .replace(punctuationRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()

        val fullNormalized = normalizeBasic(simp)
        return NormalizedTitle(
            core = core.ifBlank { fullNormalized },
            fullNormalized = fullNormalized,
            versionTags = tags
        )
    }

    fun normalizeArtists(rawArtists: List<String>): List<String> {
        return rawArtists
            .flatMap { it.split(artistSplitter) }
            .map { toSimplified(it).lowercase(Locale.ROOT).trim() }
            .filter { it.isNotBlank() }
            .map { artist ->
                val compact = artist.replace(whitespaceRegex, " ")
                artistAliasMap[compact] ?: normalizeBasic(compact)
            }
            .distinct()
    }

    fun detectVersionTags(lowerText: String): Set<VersionTag> {
        val tags = mutableSetOf<VersionTag>()
        if (lowerText.contains("live") || lowerText.contains("现场") || lowerText.contains("演唱会")) {
            tags += VersionTag.LIVE
        }
        if (lowerText.contains("dj") || lowerText.contains("remix") || lowerText.contains("电音") || lowerText.contains("混音")) {
            tags += VersionTag.DJ_REMIX
        }
        if (lowerText.contains("伴奏") || lowerText.contains("instrumental") || lowerText.contains("纯音乐") || lowerText.contains("karaoke")) {
            tags += VersionTag.INSTRUMENTAL
        }
        if (lowerText.contains("cover") || lowerText.contains("翻唱")) {
            tags += VersionTag.COVER
        }
        if (lowerText.contains("acoustic") || lowerText.contains("不插电")) {
            tags += VersionTag.ACOUSTIC
        }
        if (lowerText.contains("demo")) {
            tags += VersionTag.DEMO
        }
        return tags
    }

    /**
     * 计算两个规范化字符串的相似度 [0.0, 1.0]
     */
    fun similarity(a: String, b: String): Double {
        if (a == b) return if (a.isEmpty()) 0.0 else 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val maxLen = maxOf(a.length, b.length)
        val dist = levenshtein(a, b)
        return (1.0 - dist.toDouble() / maxLen.toDouble()).coerceIn(0.0, 1.0)
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = minOf(
                    dp[j] + 1,
                    dp[j - 1] + 1,
                    prev + cost
                )
                prev = temp
            }
        }
        return dp[b.length]
    }
}
