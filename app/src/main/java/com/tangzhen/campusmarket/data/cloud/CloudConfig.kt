package com.tangzhen.campusmarket.data.cloud

/**
 * 云服务配置（WorkBuddy Cloud Service）
 *
 * 其中 endpoint 与 publishableKey 来自云服务 publicConfig，属于可公开的前端配置：
 * - publishableKey 只标识应用，本身不含权限（服务端按来源校验）
 * - endpoint 是该应用的数据面地址
 *
 * 强制技术点「云存储」：本 App 用云数据库持久保存用户发布的商品（含压缩后的图片），
 * 实现多设备可见；用云端大模型实现「AI 拍照发布」自动填单。
 */
object CloudConfig {
    const val ENDPOINT = "https://campus-market-91333.app.workbuddy.host"
    const val PUBLISHABLE_KEY = "wbpk_X0UhW219EmCQIfageh2wLB_9rkR9U18NgRjh7yTaKCGZ2FnhkTAul3K"

    /** 云数据库：商品共享表（PostgREST 风格） */
    const val ITEMS_PATH = "/.cloud/database/rest/market_items"
    /** 云端大模型：SSE 流式对话（用于 AI 看图识别） */
    const val LLM_PATH = "/.cloud/llm/chat/completions"

    /** 图片识别用的免费视觉模型（支持图片输入，0 积分） */
    const val VISION_MODEL = "hy4flash-free"
}
