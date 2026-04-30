package com.freddy1750.simplifymanga.convert

/**
 * Minimal in-repo t2s converter used to validate the product loop before a full OpenCC integration.
 * Phrase replacements run before per-character fallback.
 */
class TraditionalToSimplifiedTextConverter : TextConverter {
    override fun convert(text: String): String {
        if (text.isBlank()) return text

        val icuConverted = convertWithIcu(text)
        if (icuConverted != null) {
            return icuConverted
        }

        var converted = text
        for ((traditional, simplified) in phraseMappings) {
            converted = converted.replace(traditional, simplified)
        }
        return buildString(converted.length) {
            converted.forEach { char ->
                append(characterMappings[char] ?: char)
            }
        }
    }

    private fun convertWithIcu(text: String): String? {
        return runCatching {
            val transliteratorClass = Class.forName("android.icu.text.Transliterator")
            val getInstance = transliteratorClass.getMethod("getInstance", String::class.java)
            val transliterator = getInstance.invoke(null, ICU_TRANSFORM_ID)
            val transliterate = transliteratorClass.getMethod("transliterate", String::class.java)
            transliterate.invoke(transliterator, text) as String
        }.getOrNull()
    }

    private companion object {
        const val ICU_TRANSFORM_ID = "Traditional-Simplified"

        val phraseMappings = linkedMapOf(
            "漫畫" to "漫画",
            "對話框" to "对话框",
            "圖書館" to "图书馆",
            "歡迎光臨" to "欢迎光临",
            "沒關係" to "没关系",
            "開關" to "开关",
            "為什麼" to "为什么",
            "這樣子" to "这样子",
            "沒辦法" to "没办法",
            "應該是" to "应该是",
            "聽起來" to "听起来",
        )

        val characterMappings = mapOf(
            '體' to '体',
            '畫' to '画',
            '歡' to '欢',
            '臨' to '临',
            '對' to '对',
            '話' to '话',
            '圖' to '图',
            '書' to '书',
            '館' to '馆',
            '關' to '关',
            '係' to '系',
            '沒' to '没',
            '這' to '这',
            '個' to '个',
            '為' to '为',
            '嗎' to '吗',
            '後' to '后',
            '開' to '开',
            '覺' to '觉',
            '讓' to '让',
            '點' to '点',
            '電' to '电',
            '腦' to '脑',
            '龍' to '龙',
            '貓' to '猫',
            '頭' to '头',
            '門' to '门',
            '國' to '国',
            '語' to '语',
            '還' to '还',
            '實' to '实',
            '時' to '时',
            '會' to '会',
            '樣' to '样',
            '應' to '应',
            '變' to '变',
            '幫' to '帮',
            '現' to '现',
            '進' to '进',
            '發' to '发',
            '來' to '来',
            '愛' to '爱',
            '說' to '说',
            '讀' to '读',
            '譯' to '译',
            '簡' to '简',
            '顯' to '显',
            '將' to '将',
            '與' to '与',
            '離' to '离',
            '線' to '线',
            '測' to '测',
            '試' to '试',
            '滾' to '滚',
            '動' to '动',
            '頁' to '页',
            '單' to '单',
            '擊' to '击',
            '選' to '选',
            '擇' to '择',
            '萬' to '万',
            '與' to '与',
            '專' to '专',
            '業' to '业',
            '東' to '东',
            '絲' to '丝',
            '兩' to '两',
            '嚇' to '吓',
            '豐' to '丰',
            '麗' to '丽',
            '舉' to '举',
            '麼' to '么',
            '義' to '义',
            '習' to '习',
            '買' to '买',
            '亂' to '乱',
            '乾' to '干',
            '爭' to '争',
            '於' to '于',
            '虧' to '亏',
            '雲' to '云',
            '亞' to '亚',
            '產' to '产',
            '親' to '亲',
            '億' to '亿',
            '僅' to '仅',
            '從' to '从',
            '侖' to '仑',
            '倉' to '仓',
            '儀' to '仪',
            '價' to '价',
            '眾' to '众',
            '優' to '优',
            '夥' to '伙',
            '傘' to '伞',
            '偉' to '伟',
            '傳' to '传',
            '傷' to '伤',
            '倫' to '伦',
            '傑' to '杰',
            '側' to '侧',
            '僞' to '伪',
            '儘' to '尽',
            '兒' to '儿',
            '剛' to '刚',
            '劃' to '划',
            '劉' to '刘',
            '勁' to '劲',
            '務' to '务',
            '勸' to '劝',
            '勞' to '劳',
            '勢' to '势',
            '勳' to '勋',
            '區' to '区',
            '醫' to '医',
            '華' to '华',
            '協' to '协',
            '單' to '单',
            '厲' to '厉',
            '厭' to '厌',
            '參' to '参',
            '雙' to '双',
            '發' to '发',
            '變' to '变',
            '聽' to '听',
            '讀' to '读',
            '書' to '书',
            '嗎' to '吗',
            '嗎' to '吗',
        )
    }
}
