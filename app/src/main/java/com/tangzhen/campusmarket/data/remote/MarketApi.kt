package com.tangzhen.campusmarket.data.remote

import retrofit2.http.GET
import retrofit2.http.Query

/**
 * 云端商品接口（Retrofit 声明式网络请求）
 *
 * 强制技术点「网络」的核心：
 * 用注解描述 HTTP 接口，Retrofit + OkHttp 在底层完成请求、序列化与错误处理。
 *
 * 这里用 suspend 挂起函数（协程版）：调用方在协程里 `await` 结果，
 * 不需要自己写 Callback 回调，Retrofit 会自动在 IO 线程执行、回到主线程。
 */
interface MarketApi {

    /**
     * 拉取云端商品列表
     * @param limit 一次拉取多少条（0 = 全部，再由仓库层按校园场景过滤）
     */
    @GET("products")
    suspend fun getProducts(@Query("limit") limit: Int): ProductListResponse
}
