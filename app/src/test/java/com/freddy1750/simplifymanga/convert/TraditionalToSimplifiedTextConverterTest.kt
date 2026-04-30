package com.freddy1750.simplifymanga.convert

import org.junit.Assert.assertEquals
import org.junit.Test

class TraditionalToSimplifiedTextConverterTest {
    private val converter = TraditionalToSimplifiedTextConverter()

    @Test
    fun convert_prefers_phrase_replacement_before_characters() {
        assertEquals("欢迎光临漫画图书馆", converter.convert("歡迎光臨漫畫圖書館"))
    }

    @Test
    fun convert_falls_back_to_character_mapping() {
        assertEquals("这个开关会变化吗", converter.convert("這個開關會變化嗎"))
    }
}
