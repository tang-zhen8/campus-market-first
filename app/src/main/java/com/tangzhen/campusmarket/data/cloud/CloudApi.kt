package com.tangzhen.campusmarket.data.cloud

import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.annotations.SerializedName
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 云端 REST 客户端（原生 Android 直连，无需 JS SDK）
 *
 * 鉴权：每个请求都带 x-wb-webapp-access-key 头（publishableKey）；
 *       登录后 SDK 还会带 Authorization: Bearer，本 App 课程演示用匿名共享表，不需要会话。
 *
 * 两个能力：
 *  1. 云数据库 market_items：发布商品上云 + 拉取云端共享商品（多设备可见）
 *  2. 云端大模型 LLM：SSE 流式，看图自动填写商品名/分类
 */
object CloudApi {

    private const val TAG = "CloudApi"
    private val gson = Gson()
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS) // LLM 看图较慢，读超时放宽
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    /** 云数据库商品行（与 market_items 表字段一一对应） */
    data class CloudItem(
        @SerializedName("id") val id: Long = 0,
        @SerializedName("title") val title: String = "",
        @SerializedName("price") val price: Double = 0.0,
        @SerializedName("description") val description: String = "",
        @SerializedName("category") val category: String = "",
        @SerializedName("deal_type") val dealType: String = "出售",
        @SerializedName("location") val location: String = "",
        @SerializedName("seller_name") val sellerName: String = "",
        @SerializedName("image_url") val imageUrl: String = "",
        @SerializedName("created_at") val createdAt: String = ""
    )

    /** 插入用的请求体（不含 id / created_at，由数据库生成） */
    data class CloudItemInsert(
        val title: String,
        val price: Double,
        val description: String,
        val category: String,
        val deal_type: String,
        val location: String,
        val seller_name: String,
        val image_url: String
    )

    private fun baseRequest(url: String): Request.Builder =
        Request.Builder()
            .url(url)
            .header("x-wb-webapp-access-key", CloudConfig.PUBLISHABLE_KEY)
            .header("Accept", "application/json")

    /**
     * 拉取云端全部共享商品（最多 200 条，按时间倒序）
     * 注意：OkHttp 同步请求，调用方必须在子线程
     */
    fun fetchItems(): List<CloudItem> {
        val url = CloudConfig.ENDPOINT + CloudConfig.ITEMS_PATH +
            "?select=*&order=created_at.desc&limit=200"
        val request = baseRequest(url).get().build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("云端读取失败 ${resp.code}")
            val body = resp.body?.string().orEmpty()
            val arr = JSONArray(body)
            return (0 until arr.length()).map { gson.fromJson(arr.getJSONObject(it).toString(), CloudItem::class.java) }
        }
    }

    /**
     * 发布商品上云（含压缩后的图片 data URI）
     * 返回数据库生成的行（含 id）
     */
    fun insertItem(item: CloudItemInsert): CloudItem? {
        val payload = gson.toJson(item)
        val request = baseRequest(CloudConfig.ENDPOINT + CloudConfig.ITEMS_PATH)
            .post(payload.toRequestBody(jsonMedia))
            .header("Prefer", "return=representation")
            .build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, "insertItem failed: ${resp.code} ${resp.body?.string()?.take(200)}")
                return null
            }
            val body = resp.body?.string().orEmpty()
            val arr = JSONArray(body)
            return if (arr.length() > 0) gson.fromJson(arr.getJSONObject(0).toString(), CloudItem::class.java) else null
        }
    }

    /**
     * 调用云端大模型识别图片，返回 AI 生成的商品名与分类
     *
     * 走 SSE 流式接口（服务端只支持 stream=true），这里把 delta 片段拼成完整答案。
     * content 用 OpenAI 多模态格式：text + image_url(data URI)。
     */
    fun recognizeItem(imageDataUri: String, hint: String = ""): String {
        val system = "你是校园二手交易平台的商品识别助手。请仔细观察图片里的物品，" +
            "输出一行 JSON：{\"title\":\"商品名\",\"category\":\"分类\"}。" +
            "商品名要具体（含品牌/型号/颜色等可见细节，20字以内，中文）。" +
            "分类只能是：教材书籍、数码产品、生活电器、运动器材、衣物用品、其他 之一。" +
            "只输出 JSON，不要任何解释或 Markdown。"
        val userText = if (hint.isBlank())
            "识别这张图片中的闲置物品。"
        else
            "识别这张图片中的闲置物品。补充信息：$hint"

        val userContent = JSONArray().apply {
            put(JSONObject().put("type", "text").put("text", userText))
            put(JSONObject().put("type", "image_url")
                .put("image_url", JSONObject().put("url", imageDataUri)))
        }
        val payload = JSONObject().apply {
            put("model", CloudConfig.VISION_MODEL)
            put("stream", true)
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", system))
                put(JSONObject().put("role", "user").put("content", userContent))
            })
        }.toString()

        val request = baseRequest(CloudConfig.ENDPOINT + CloudConfig.LLM_PATH)
            .post(payload.toRequestBody(jsonMedia))
            .header("Accept", "text/event-stream")
            .build()

        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, "recognizeItem failed: ${resp.code} ${resp.body?.string()?.take(300)}")
                throw IOException("AI 识别失败 ${resp.code}")
            }
            val sb = StringBuilder()
            val rawStream = resp.body?.string().orEmpty()
            rawStream.lines().forEach { line ->
                if (!line.startsWith("data:")) return@forEach
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]") return@forEach
                try {
                    val chunk = JSONObject(data)
                    val choices = chunk.optJSONArray("choices") ?: return@forEach
                    if (choices.length() == 0) return@forEach
                    val delta = choices.getJSONObject(0).optJSONObject("delta") ?: return@forEach
                    val content = delta.optString("content", "")
                    if (content.isNotEmpty()) sb.append(content)
                } catch (_: Exception) {
                    // 忽略单帧解析失败，继续读后续帧
                }
            }
            val raw = sb.toString()
            Log.d(TAG, "AI raw answer: ${raw.take(200)}")
            return raw
        }
    }
}
