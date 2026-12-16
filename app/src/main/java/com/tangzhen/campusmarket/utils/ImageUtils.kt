package com.tangzhen.campusmarket.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream

/**
 * 图片处理工具（强制技术点「图片处理」的深度实现）
 *
 * AI 拍照发布流程：拍照/选图 → 按最大边等比缩放 → JPEG 有损压缩 → data URI。
 * 目的：
 *  1. 控制图片体积（原始照片几 MB，压缩后约几十 KB），便于存云数据库与网络传输
 *  2. 统一转成 JPEG，避免 HEIC/WebP 等格式兼容问题
 *  3. 输出 data URI，可直接交给 Glide 显示，也可直接发给云端大模型识别
 */
object ImageUtils {

    private const val MAX_EDGE = 1024      // 最大边像素
    private const val JPEG_QUALITY = 72    // JPEG 质量

    /**
     * 从 URI 读取图片并压缩，返回 data URI（data:image/jpeg;base64,...）
     */
    fun uriToCompressedDataUri(context: Context, uri: Uri): String {
        val source = BitmapFactory.decodeStream(context.contentResolver.openInputStream(uri))
            ?: return ""
        try {
            // 等比缩放：只缩小不放大
            val ratio = minOf(1f, MAX_EDGE.toFloat() / maxOf(source.width, source.height))
            val w = (source.width * ratio).toInt().coerceAtLeast(1)
            val h = (source.height * ratio).toInt().coerceAtLeast(1)
            val scaled = if (ratio < 1f) Bitmap.createScaledBitmap(source, w, h, true) else source

            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, baos)
            if (scaled !== source) scaled.recycle()
            return "data:image/jpeg;base64," +
                android.util.Base64.encodeToString(baos.toByteArray(), android.util.Base64.NO_WRAP)
        } finally {
            if (!source.isRecycled) source.recycle()
        }
    }
}
