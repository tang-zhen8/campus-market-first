package com.tangzhen.campusmarket.utils

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * 价格格式化（全 App 与桌面小组件共用，保证显示一致）
 *
 * 校园二手商品的成交价基本都是整数，显示成 "¥126.00" 会显得像电商后台数据；
 * 因此整数价去掉无意义的小数尾数（¥126），真有小数时才保留两位（¥126.50）。
 */
object Money {

    fun format(value: Double): String {
        val rounded = value.roundToLong()
        return if (abs(value - rounded) < 0.01) {
            String.format(Locale.CHINA, "¥%d", rounded)
        } else {
            String.format(Locale.CHINA, "¥%.2f", value)
        }
    }
}
