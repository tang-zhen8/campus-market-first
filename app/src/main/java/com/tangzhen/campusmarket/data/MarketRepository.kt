package com.tangzhen.campusmarket.data

import android.content.Context
import android.util.Base64
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.tangzhen.campusmarket.data.cloud.CloudApi
import com.tangzhen.campusmarket.data.remote.ApiClient
import com.tangzhen.campusmarket.data.remote.ProductDto
import com.tangzhen.campusmarket.data.remote.ProductListResponse
import com.tangzhen.campusmarket.model.Comment
import com.tangzhen.campusmarket.model.Item
import com.tangzhen.campusmarket.utils.NetUtils
import com.tangzhen.campusmarket.utils.PriceAlertNotifier
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 数据仓库层（框架核心）
 *
 * 第一版使用内存模拟数据 + LiveData 对外暴露，
 * 后续版本只需把内部实现替换为 Room / 云端接口，
 * UI 层代码无需改动 —— 这就是分层架构的意义。
 */
object MarketRepository {

    private var nextId = 100L
    private var nextCommentId = 1000L
    private val currentUserName = "唐珍"

    private val timeFormat = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)

    private fun now(): String = timeFormat.format(Date())

    // 内存数据源：模拟商品列表（trustTags = 校园信任标签创新点）
    private val itemList: MutableList<Item> = mutableListOf(
        Item(
            id = 1, title = "高等数学教材（第七版）上下册",
            price = 15.0, description = "大一上学期用的，笔记不多，九成新，考研的同学也可以参考。",
            category = "教材书籍", sellerName = "李同学", publishTime = "11-03 14:20",
            trustTags = listOf("本校学生认证", "可送到宿舍楼下"),
        ),
        Item(
            id = 2, title = "小米台灯 Pro（宿舍神器）",
            price = 59.0, description = "用了一年，功能完好，灯珠无损坏，搬宿舍低价出。",
            category = "生活电器", sellerName = "王同学", publishTime = "11-03 20:05",
            trustTags = listOf("本校学生认证", "支持当面验货"),
        ),
        Item(
            id = 3, title = "蓝牙机械键盘 87键 红轴",
            price = 89.0, description = "编程写作业都很舒服，换了客制化键盘所以出掉。",
            category = "数码产品", sellerName = "张同学", publishTime = "11-04 09:12",
            trustTags = listOf("本校学生认证", "同栋宿舍楼"),
        ),
        Item(
            id = 4, title = "羽毛球拍 尤尼克斯入门款",
            price = 45.0, description = "体育课结束后用不上了，送手胶和拍套。",
            category = "运动器材", sellerName = "刘同学", publishTime = "11-04 18:40",
            trustTags = listOf("本校学生认证", "支持当面验货"),
        ),
        Item(
            id = 5, title = "CET-4/6 真题试卷一套（含解析）",
            price = 10.0, description = "只写了前两套，几乎全新，附赠答题卡。",
            category = "教材书籍", sellerName = "陈同学", publishTime = "11-05 08:30",
            trustTags = listOf("本校学生认证", "可送到宿舍楼下"),
        ),
        Item(
            id = 6, title = "自行车 变速通勤款",
            price = 150.0, description = "毕业学长留下的，刹车已检修，校内代步首选。",
            category = "其他", sellerName = "赵同学", publishTime = "11-05 12:00",
            trustTags = listOf("本校学生认证", "同栋宿舍楼", "支持当面验货"),
        ),
        // 创新点四：求购 / 交换（校园特色交易模式）
        Item(
            id = 7, title = "求购 二手篮球（七号球 100 元内）",
            price = 60.0, description = "想入一个二手七号球平时打室内，成色好一点就行，价格可谈。",
            category = "运动器材", sellerName = "唐珍", publishTime = "11-26 19:30",
            dealType = "求购", location = "宿舍楼下",
            trustTags = listOf("本校学生认证"),
        ),
        Item(
            id = 8, title = "高数手写笔记 换 CET-4 真题",
            price = 10.0, description = "学长整理的高数上下册手写笔记（附错题本），想换一本四级真题，有意的留言。",
            category = "教材书籍", sellerName = "唐珍", publishTime = "11-26 20:15",
            dealType = "交换", location = "图书馆",
            trustTags = listOf("本校学生认证", "同栋宿舍楼"),
        ),
    )

    // 预置两条留言，演示效果
    init {
        itemList[0].comments.add(Comment(nextCommentId++, "赵同学", "请问可以刀一点吗？", "11-03 15:00"))
        itemList[2].comments.add(Comment(nextCommentId++, "李同学", "有线还是只有蓝牙？", "11-04 10:21"))
    }

    // ===== 对 UI 层暴露的 LiveData =====
    private val _items = MutableLiveData<List<Item>>()
    val items: LiveData<List<Item>> = _items

    /**
     * 数据变更回调（供桌面小组件联动）
     *
     * 只要仓库内任何数据发生变化（发布 / 收藏 / 留言 / 盯盘），
     * 都会回调这里，由 MainActivity 注册后把最新盯盘快照推送到桌面小组件，
     * 避免"小组件内容停留在旧数据"的问题。
     */
    var onDataChanged: (() -> Unit)? = null

    private fun notifyChanged() {
        _items.value = itemList.toList()
        onDataChanged?.invoke()
    }

    /** 首页：全部商品（倒序，最新发布在前） */
    fun refresh() = notifyChanged()

    fun getItemById(id: Long): Item? = itemList.find { it.id == id }

    /**
     * 冷启动兜底：从桌面小组件点进某件商品时，内存列表可能还没加载到它
     * （典型是云端商品 —— 本地缓存只存网络商品）。用小组件快照补一条，
     * 保证详情页能正常渲染；之后云端同步若带回同 id 商品，会自动覆盖并保留用户状态。
     */
    fun injectSnapshotItem(item: Item) {
        if (itemList.any { it.id == item.id }) return
        itemList.add(0, item)
        notifyChanged()
    }

    /** 发布商品（发布页）：支持交易类型（出售/求购/交换）与预设交易地点 */
    fun addItem(
        title: String,
        price: Double,
        description: String,
        category: String,
        dealType: String = "出售",
        location: String = "",
        imageDataUri: String = "",
    ) {
        val item = Item(
            id = nextId++,
            title = title,
            price = price,
            description = description,
            category = category,
            sellerName = currentUserName,
            publishTime = now(),
            dealType = dealType,
            location = location,
            imageUrl = imageDataUri,
        )
        itemList.add(0, item)
        notifyChanged()
        // 强制技术点「云存储」：发布的同时把商品（含压缩图片）写入云端数据库，
        // 其他设备 / 重新安装后都能从云端同步回来，实现多设备共享商品池。
        uploadToCloud(item)
    }

    /** 云数据库商品 id 段（3000+），与内置(1~99)、本机发布(100+)、dummyjson(2000+)互不冲突 */
    private const val CLOUD_DB_ID_BASE = 3000L

    /** 商品上传到云端的协程作用域（Application 级：页面关闭也应把上传任务跑完） */
    private val uploadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 把发布的商品写入云端数据库（协程后台执行）。
     * 压缩后的图片以 data URI 存在 image_url 字段，避免额外登录换取云存储凭证。
     */
    private fun uploadToCloud(item: Item) {
        uploadScope.launch {
            try {
                CloudApi.insertItem(
                    CloudApi.CloudItemInsert(
                        title = item.title,
                        price = item.price,
                        description = item.description,
                        category = item.category,
                        deal_type = item.dealType,
                        location = item.location,
                        seller_name = item.sellerName,
                        image_url = item.imageUrl,
                    )
                )
            } catch (_: Exception) {
                // 云写入失败不影响本地发布（本地是第一位的，云端是同步增强）
            }
        }
    }

    /**
     * 从云端数据库同步其他设备发布的商品，合并进列表（协程：IO 拉取 → 主线程更新）。
     * suspend 挂起函数，由 MainViewModel 的 viewModelScope 调用，页面销毁时自动取消。
     *
     * @return 提示消息（成功条数 / 失败原因）
     */
    suspend fun syncFromCloud(): String = withContext(Dispatchers.IO) {
        try {
            val cloudItems = CloudApi.fetchItems()
            val count = withContext(Dispatchers.Main) {
                // 保留云端商品上的用户操作状态（收藏/盯盘/留言）
                val oldStates = itemList.filter { it.id >= CLOUD_DB_ID_BASE }.associateBy { it.id }
                itemList.removeAll { it.id >= CLOUD_DB_ID_BASE }
                val mapped = cloudItems.map { c ->
                    val fresh = Item(
                        id = CLOUD_DB_ID_BASE + c.id,
                        title = c.title,
                        price = c.price,
                        description = c.description,
                        category = c.category.ifBlank { "其他" },
                        sellerName = c.sellerName.ifBlank { "云端同学" },
                        publishTime = c.createdAt.take(16).replace("T", " "),
                        imageUrl = c.imageUrl,
                        dealType = c.dealType.ifBlank { "出售" },
                        location = c.location,
                        isFromCloud = true,
                        trustTags = listOf("本校学生认证", "云端同步"),
                    )
                    oldStates[fresh.id]?.let { old ->
                        fresh.isFavorited = old.isFavorited
                        fresh.isStarred = old.isStarred
                        fresh.starredAt = old.starredAt
                        fresh.comments.addAll(old.comments)
                    }
                    fresh
                }
                // 云数据库商品插到列表最前，突出"多设备同步"效果
                itemList.addAll(0, mapped)
                notifyChanged()
                mapped.size
            }
            "云端同步成功，共享商品 $count 件"
        } catch (e: Exception) {
            "云端同步失败：${e.message ?: "网络异常"}"
        }
    }

    /** 收藏 / 取消收藏（必做功能：收藏） */
    fun toggleFavorite(itemId: Long): Boolean? {
        val item = getItemById(itemId) ?: return null
        item.isFavorited = !item.isFavorited
        persistUserState()
        notifyChanged()
        return item.isFavorited
    }

    /** 我的收藏 */
    fun getFavoriteItems(): List<Item> = itemList.filter { it.isFavorited }

    /** 我的发布 */
    fun getMyItems(): List<Item> = itemList.filter { it.sellerName == currentUserName }

    /** 留言（必做功能：留言） */
    fun addComment(itemId: Long, content: String): Boolean {
        val item = getItemById(itemId) ?: return false
        item.comments.add(Comment(nextCommentId++, currentUserName, content, now()))
        persistUserState()
        notifyChanged()
        return true
    }

    /** 盯盘（创新点：桌面小组件实时展示） */
    fun toggleStar(itemId: Long): Boolean? {
        val item = getItemById(itemId) ?: return null
        item.isStarred = !item.isStarred
        // 记录盯盘时间：最近盯盘的排在小组件最前面
        item.starredAt = if (item.isStarred) System.currentTimeMillis() else 0L
        persistUserState()
        notifyChanged()
        return item.isStarred
    }

    // ==========================================================
    // 用户操作持久化（收藏 / 盯盘）
    //
    // 这两个状态是"用户自己的选择"，重启 App 后必须还在；
    // 同时也是桌面小组件的数据来源，本地持久化后小组件与 App 内状态才不会打架。
    // ==========================================================

    private const val PREFS_USER_STATE = "user_item_state"
    private const val KEY_STARRED_STATE = "starred"
    private const val KEY_FAVORITE_STATE = "favorited"
    private const val KEY_COMMENTS_STATE = "comments"

    /** 把当前收藏 / 盯盘 / 我发出的留言写入 SharedPreferences */
    private fun persistUserState() {
        val ctx = appContext ?: return
        val starred = itemList.filter { it.isStarred }
            .joinToString("|") { "${it.id}:${it.starredAt}" }
        val favorited = itemList.filter { it.isFavorited }
            .joinToString("|") { it.id.toString() }
        // 只持久化当前用户发出的留言：内置的两条演示留言每次启动都会重建，
        // 若一并保存，恢复时会重复出现。正文用 Base64 编码，避免分隔符冲突。
        val comments = itemList.flatMap { item ->
            item.comments.filter { it.user == currentUserName }.map { c ->
                val body = Base64.encodeToString(
                    c.content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP
                )
                "${item.id}#${c.id}#${c.time}#$body"
            }
        }.joinToString("|")
        ctx.getSharedPreferences(PREFS_USER_STATE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_STARRED_STATE, starred)
            .putString(KEY_FAVORITE_STATE, favorited)
            .putString(KEY_COMMENTS_STATE, comments)
            .apply()
    }

    /** 启动时恢复收藏 / 盯盘状态（只改字段，不触发通知，由调用方统一刷新） */
    private fun restoreUserState() {
        val ctx = appContext ?: return
        val prefs = ctx.getSharedPreferences(PREFS_USER_STATE, Context.MODE_PRIVATE)

        prefs.getString(KEY_STARRED_STATE, null)
            ?.takeIf { it.isNotBlank() }
            ?.split("|")
            ?.forEach { entry ->
                val id = entry.substringBefore(":").toLongOrNull() ?: return@forEach
                val at = entry.substringAfter(":", "0").toLongOrNull() ?: 0L
                getItemById(id)?.let {
                    it.isStarred = true
                    it.starredAt = at
                }
            }

        prefs.getString(KEY_FAVORITE_STATE, null)
            ?.takeIf { it.isNotBlank() }
            ?.split("|")
            ?.forEach { entry ->
                entry.toLongOrNull()?.let { id -> getItemById(id)?.isFavorited = true }
            }

        prefs.getString(KEY_COMMENTS_STATE, null)
            ?.takeIf { it.isNotBlank() }
            ?.split("|")
            ?.forEach { entry ->
                val parts = entry.split("#", limit = 4)
                if (parts.size != 4) return@forEach
                val itemId = parts[0].toLongOrNull() ?: return@forEach
                val commentId = parts[1].toLongOrNull() ?: return@forEach
                val body = String(Base64.decode(parts[3], Base64.NO_WRAP), Charsets.UTF_8)
                getItemById(itemId)?.let { item ->
                    if (item.comments.none { it.id == commentId }) {
                        item.comments.add(Comment(commentId, currentUserName, body, parts[2]))
                    }
                    // 防止新留言 id 与恢复出来的旧 id 撞车
                    nextCommentId = maxOf(nextCommentId, commentId + 1)
                }
            }
    }

    /** 所有盯盘商品，按"最近盯盘"倒序（桌面小组件按此顺序展示） */
    fun getStarredItems(): List<Item> =
        itemList.filter { it.isStarred }.sortedByDescending { it.starredAt }

    /** 最近一个盯盘中的商品 */
    fun getLatestStarred(): Item? = getStarredItems().firstOrNull()

    // ==========================================================
    // 搜索与筛选（B1 核心功能：搜索筛选）
    // ==========================================================

    /** 排序方式常量：默认（列表顺序）/ 价格从低到高 / 价格从高到低 */
    const val SORT_DEFAULT = 0
    const val SORT_PRICE_ASC = 1
    const val SORT_PRICE_DESC = 2

    /**
     * 关键词搜索 + 交易类型筛选 + 价格排序（内存过滤，无网络开销）
     *
     * @param keyword  关键词，匹配标题 / 描述 / 分类，忽略大小写；空字符串表示不过滤
     * @param dealType 交易类型：全部 / 出售 / 求购 / 交换
     * @param sortBy   排序方式，见 SORT_* 常量
     */
    fun search(
        keyword: String,
        dealType: String = "全部",
        sortBy: Int = SORT_DEFAULT,
    ): List<Item> {
        val kw = keyword.trim()
        val filtered = itemList.filter { item ->
            val matchKeyword = kw.isEmpty() ||
                item.title.contains(kw, ignoreCase = true) ||
                item.description.contains(kw, ignoreCase = true) ||
                item.category.contains(kw, ignoreCase = true)
            val matchType = dealType == "全部" || item.dealType == dealType
            matchKeyword && matchType
        }
        return when (sortBy) {
            SORT_PRICE_ASC -> filtered.sortedBy { it.price }
            SORT_PRICE_DESC -> filtered.sortedByDescending { it.price }
            else -> filtered
        }
    }

    // ==========================================================
    // 云端数据流（强制技术点「网络」）：Retrofit 拉取 + 本地离线缓存
    // ==========================================================

    /** 云端商品的 id 统一从 2000 起，和本地 id（1~99 内置、100+ 用户发布）互不冲突 */
    private const val REMOTE_ID_BASE = 2000L

    private var appContext: Context? = null

    /**
     * 初始化（MainActivity 启动时调用一次）：
     * 先把上次的云端商品缓存读出来，保证断网/冷启动也能立刻看到商品。
     */
    fun init(context: Context) {
        appContext = context.applicationContext
        val cached = ItemCache.load(appContext!!)
        if (cached.isNotEmpty()) {
            replaceRemoteItems(cached)
        } else {
            // 无缓存也要发一次初始数据，避免首页短暂空白
            notifyChanged()
        }
        // 恢复上次的收藏 / 盯盘状态：这两个是用户的选择，重启后必须还在，
        // 也保证桌面小组件展示的内容与 App 内状态一致
        restoreUserState()
        notifyChanged()
    }

    /** 当前是否已经有云端商品（首页判断要不要静默触发首次网络请求） */
    fun hasCloudData(): Boolean = itemList.any { it.isFromCloud }

    /**
     * 消息页：汇总站内所有商品下的留言（留言墙），按时间倒序。
     *
     * 为什么不是"只取我发布的商品下的留言"？
     *   单机演示里没有别的真实用户来给我留言，而用户自己是在浏览别人商品时留言。
     *   若只取 getMyItems() 的留言，这个页面会永远是空的（这正是之前的 bug）。
     *   汇总全站留言后：内置的两条预置留言直接可见，用户新留言也会立刻出现在最上面。
     */
    fun getCommentMessages(): List<Comment> =
        itemList.flatMap { it.comments }.sortedByDescending { it.time }

    /**
     * 下拉刷新：向云端发起真实网络请求（Retrofit 异步回调）
     *
     * 策略：网络优先，本地兜底
     *  - 成功：更新列表 + 覆盖本地缓存（断网后仍可浏览）
     *  - 失败：保留现有数据，并通过 callback 告知 UI 提示用户
     */
    suspend fun refreshFromNetwork(): String {
        val ctx = appContext ?: return "数据层尚未初始化"
        if (!NetUtils.isOnline(ctx)) {
            return "当前无网络连接，已显示本地缓存"
        }
        return try {
            // 1. 网络请求放在 IO 线程（limit=0 表示拉取云端全部商品）
            val products = withContext(Dispatchers.IO) {
                ApiClient.marketApi.getProducts(0).products.orEmpty()
            }
            // 2. 数据清洗 + 合并 + 通知 UI 回到主线程
            withContext(Dispatchers.Main) {
                val suitable = products
                    .filter { it.category in CAMPUS_CATEGORIES }
                    // 二手折价后再卡上限：学生转让的东西很少有超过几百块的
                    .filter { it.price * RATE_USD_CNY * USED_DISCOUNT <= MAX_CLOUD_PRICE_CNY }
                    .take(60)
                if (suitable.isEmpty()) {
                    "云端返回数据为空，已显示本地缓存"
                } else {
                    // 创新点五：模拟市场行情——云端商品同步时可能降价，
                    // 本地盯盘中的商品卖家也可能主动降价（只降一次）
                    val drops = applyMarketFluctuation(suitable) + simulateLocalPriceDrops()
                    ItemCache.save(ctx, suitable)
                    replaceRemoteItems(suitable)
                    // 盯盘中的商品降价了 → 系统通知提醒用户
                    PriceAlertNotifier.notifyDrops(ctx, drops)
                    "云端同步成功，已获取 ${suitable.size} 件商品"
                }
            }
        } catch (e: Exception) {
            "网络请求失败（${e.javaClass.simpleName}），已显示本地缓存"
        }
    }

    /** 降价信息（创新点五：盯盘降价提醒） */
    data class PriceDrop(
        val itemId: Long,
        val title: String,
        val oldPrice: Double,
        val newPrice: Double,
        val isStarred: Boolean,
    )

    /** 每次同步时单件商品发生降价的概率（模拟真实二手市场的价格波动） */
    private const val DROP_PROBABILITY = 0.15

    /**
     * 模拟市场价格波动：每件商品以一定概率降价 8%~15%。
     * 降价一旦发生就通过缓存保留下来（不会"回升"），
     * 盯盘中的降价商品会触发系统通知 + 小组件降价角标。
     */
    private fun applyMarketFluctuation(products: List<ProductDto>): List<PriceDrop> {
        val oldById = itemList.filter { it.isFromCloud }.associateBy { it.id }
        val drops = mutableListOf<PriceDrop>()
        products.forEach { dto ->
            // Gson 反序列化会把 discount 初始化为 0.0（不走 Kotlin 默认值），先归一为 1.0 再算
            if (dto.discount <= 0) dto.discount = 1.0
            val old = oldById[REMOTE_ID_BASE + dto.id] ?: return@forEach
            val basePrice = (dto.price * RATE_USD_CNY * USED_DISCOUNT).roundToInt().toDouble()
            if (old.price > 0 && old.price < basePrice - 0.5) {
                // 上次已经降价过：沿用低价，不再回升（折扣系数下限 0.5，防止异常值把价格算成 0）
                dto.discount = (old.price / basePrice).coerceIn(0.5, 1.0)
            } else if (kotlin.random.Random.nextDouble() < DROP_PROBABILITY) {
                val factor = 0.85 + kotlin.random.Random.nextDouble() * 0.10
                dto.discount = factor
                dto.justDropped = true
                drops.add(
                    PriceDrop(
                        itemId = REMOTE_ID_BASE + dto.id,
                        title = displayTitle(dto),
                        oldPrice = old.price,
                        newPrice = (basePrice * factor).roundToInt().toDouble(),
                        isStarred = old.isStarred,
                    )
                )
            }
        }
        return drops
    }

    /**
     * 本地商品（内置示例 / 自己发布的）也可能"卖家主动降价"：
     * 只对盯盘中的商品触发（概率 35%，每件最多降一次），
     * 保证不盯盘的商品价格始终稳定。
     */
    private fun simulateLocalPriceDrops(): List<PriceDrop> {
        val drops = mutableListOf<PriceDrop>()
        itemList.filter { !it.isFromCloud && it.isStarred && !it.priceDropped && it.price > 1 }
            .forEach { item ->
                if (kotlin.random.Random.nextDouble() < 0.35) {
                    val newPrice =
                        (item.price * (0.85 + kotlin.random.Random.nextDouble() * 0.10))
                            .roundToInt().toDouble()
                    drops.add(
                        PriceDrop(item.id, item.title, item.price, newPrice, isStarred = true)
                    )
                    item.price = newPrice
                    item.priceDropped = true
                }
            }
        return drops
    }

    /** 云端商品美元 -> 人民币汇率参考 */
    private const val RATE_USD_CNY = 7.0

    /**
     * 二手折价系数：学生转让的都是自用闲置，一般按原价五~六折出。
     * 用它算出来的价格既比原价便宜（符合二手逻辑），又能让贵的原价商品
     * 自然落到学生消费得起的价格区间。
     */
    private const val USED_DISCOUNT = 0.6

    /**
     * 云端商品折算成人民币后的价格上限（校园二手的价格合理范围）：
     * 超过 600 元的东西学生基本不会在校内二手群卖，直接丢弃。
     */
    private const val MAX_CLOUD_PRICE_CNY = 600.0

    /**
     * 云端品类白名单：只保留学生真正会交易的品类。
     * 数据源是通用电商演示库，直接照搬会出现化妆品、香水、生鲜肉、
     * 床、摩托车、名表、首饰等不符合校园二手场景的数据——
     * 白名单 + 价格上限双重过滤是最彻底的清洗方式。
     */
    private val CAMPUS_CATEGORIES = setOf(
        "smartphones", "tablets", "laptops", "mobile-accessories",  // 数码产品
        "sports-accessories",                                       // 运动器材
        "sunglasses",                                               // 数码配件（墨镜）
        "mens-shirts", "tops", "womens-dresses",                    // 衣物用品
        "mens-shoes", "womens-shoes",                               // 鞋
        "womens-bags",                                              // 包包
    )

    /** 用云端商品替换列表里的旧云端数据（保留用户对它们的收藏 / 盯盘 / 留言状态） */
    private fun replaceRemoteItems(products: List<ProductDto>) {
        val oldStates = itemList.filter { it.id >= REMOTE_ID_BASE }.associateBy { it.id }

        itemList.removeAll { it.id >= REMOTE_ID_BASE }

        val mapped = products.map { dto ->
            val fresh = dto.toItem()
            oldStates[fresh.id]?.let { old ->
                fresh.isFavorited = old.isFavorited
                fresh.isStarred = old.isStarred
                fresh.starredAt = old.starredAt
                fresh.comments.addAll(old.comments)
                // 降价标记持久：降过价的商品小组件上一直保留红色 ↓
                fresh.priceDropped = old.priceDropped || dto.justDropped
            }
            fresh
        }

        // 云端商品插在本机发布的商品之后、内置示例之前
        val insertIndex = itemList.indexOfFirst { it.id >= 100L }
        val at = if (insertIndex == -1) 0 else insertIndex + 1
        itemList.addAll(at, mapped)

        notifyChanged()
    }

    /** DTO -> Item：外部数据结构转换为 App 内部模型（解耦：换接口只改这里） */
    private fun ProductDto.toItem(): Item = Item(
        id = REMOTE_ID_BASE + id,
        // 列表标题中文化：优先按云端原始标题精确翻译，保证名字和配图一致；
        // 标题不在映射表里时退回品类名库
        title = displayTitle(this),
        // dummyjson 价格为美元：按汇率折算 → 二手折价 → 市场行情降价系数
        // 注意：Gson 反序列化不调用构造器，discount 的 Kotlin 默认值(1.0)可能不生效而落到 0.0，
        // 这里显式兜底，避免价格被算成 ¥0
        price = (price * RATE_USD_CNY * USED_DISCOUNT * (if (discount > 0) discount else 1.0))
            .roundToInt().toDouble(),
        // 描述按学生发二手帖的口吻生成，详情页仍可查看云端数据源原文
        description = "自用闲置转让，${cloudCondition(id.toLong())}，校内可当面交易，" +
            "可送到宿舍楼下，可小刀，介意勿拍。",
        category = mapCategory(category),
        sellerName = "李同学",
        publishTime = now(),
        trustTags = listOf("本校学生认证", "支持当面验货"),
        imageUrl = thumbnail ?: images?.firstOrNull() ?: "",
        isFromCloud = true,
        priceDropped = justDropped,
    )

    /** 云端标题的中文显示名：精确映射优先，兜底品类名库 */
    private fun displayTitle(dto: ProductDto): String =
        CLOUD_TITLE_MAP[dto.title.trim()] ?: cloudTitle(dto.category, dto.id.toLong())

    /** 品相描述词（按 id 轮换，用在描述里，让每条文案不完全一样） */
    private val CLOUD_CONDITIONS =
        listOf("九成新", "几乎全新", "仅用一学期", "轻度使用痕迹", "成色不错", "功能完好")

    private fun cloudCondition(id: Long): String =
        CLOUD_CONDITIONS[((id % CLOUD_CONDITIONS.size).toInt())]

    /**
     * 云端商品的具体商品名库：模仿学生真实发帖的命名（品名 + 型号/细节），
     * 按 id 轮换取名，保证同一个商品每次刷新名字稳定不变。
     */
    private val CLOUD_TITLES: Map<String, List<String>> = mapOf(
        "mobile-accessories" to listOf(
            "蓝牙耳机 半入耳式", "充电宝 2万毫安快充", "机械键盘 87键红轴", "无线游戏鼠标",
            "手机支架 桌面折叠", "迷你蓝牙音箱", "Type-C 有线耳机", "三合一数据线",
            "智能手环 运动计步款", "手机壳 硅胶防摔", "桌面小台灯 USB充电", "车充 双口快充",
        ),
        "sports-accessories" to listOf(
            "篮球 7号 室内外通用", "足球 5号 训练款", "羽毛球拍 单拍送手胶", "乒乓球拍 双拍套装",
            "计数跳绳", "加厚瑜伽垫", "运动护膝", "棒球手套", "握力器", "臂力棒",
            "羽毛球一筒 12只装", "网球拍 初学款", "篮球包 大容量", "排球 5号软式",
        ),
        "mens-shirts" to listOf(
            "纯棉白T恤 基础款", "长袖格子衬衫", "polo衫 休闲款", "加绒连帽卫衣",
            "水洗牛仔衬衫", "针织开衫 纯色",
        ),
        "tops" to listOf(
            "圆领卫衣 宽松版", "印花短袖 情侣款", "套头毛衣", "纯色长袖T恤",
            "连帽衫 宽松款", "衬衫 条纹款",
        ),
        "womens-dresses" to listOf(
            "碎花连衣裙", "针织长裙", "白衬衫裙", "长袖收腰连衣裙", "小个子连衣裙",
        ),
        "mens-shoes" to listOf(
            "帆布鞋 低帮", "休闲板鞋", "轻便跑鞋", "小白鞋 百搭款", "实战篮球鞋", "训练鞋 透气款",
        ),
        "womens-shoes" to listOf(
            "厚底小白鞋", "粉色帆布鞋", "运动跑鞋", "复古乐福鞋", "百搭板鞋",
        ),
        "womens-bags" to listOf(
            "双肩包 书包款", "托特包 大容量", "单肩小方包", "帆布斜挎包", "手提通勤包",
        ),
        "sunglasses" to listOf(
            "偏光墨镜 骑行款", "圆框太阳镜", "黑框墨镜 百搭", "金丝细框眼镜",
        ),
    )

    private const val FALLBACK_TITLE = "闲置好物"

    /**
     * 云端英文标题 -> 中文商品名（精确映射）
     *
     * 为什么按标题映射而不是按品类套模板？因为配图是数据源自带的实拍图，
     * 只有名字跟着标题翻译，图片和名字才能对得上（AirPods 的图就叫"蓝牙耳机"，
     * Nike 的钉鞋就叫"Nike 棒球钉鞋"），否则会出现"手机支架"配一张耳机图的怪现象。
     */
    private val CLOUD_TITLE_MAP: Map<String, String> = mapOf(
        // 数码配件（图是充电器 / 音箱 / 耳机实物）
        "Apple Airpods" to "Apple AirPods 蓝牙耳机",
        "Beats Flex Wireless Earphones" to "Beats Flex 无线耳机",
        "Apple iPhone Charger" to "iPhone 原装充电器",
        "Apple Airpower Wireless Charger" to "Apple 无线充电板",
        "Apple MagSafe Battery Pack" to "MagSafe 磁吸充电宝",
        "Amazon Echo Plus" to "Amazon Echo Plus 智能音箱",
        "Apple HomePod Mini Cosmic Grey" to "HomePod mini 智能音箱 深空灰",
        "iPhone 12 Silicone Case with MagSafe Plum" to "iPhone 12 硅胶保护壳 梅子色",
        "Selfie Stick Monopod" to "自拍杆 伸缩款",
        "Monopod" to "相机独脚架",
        "Selfie Lamp with iPhone" to "手机补光灯 自拍款",
        // 运动器材
        "Basketball" to "篮球 7号 室内外通用",
        "Football" to "足球 5号 训练款",
        "Volleyball" to "排球 5号 软式",
        "Baseball Ball" to "棒球 硬式",
        "Baseball Glove" to "棒球手套 右手款",
        "Metal Baseball Bat" to "金属棒球棒 铝合金",
        "Basketball Rim" to "篮球框 壁挂式",
        "American Football" to "美式橄榄球",
        "Cricket Ball" to "板球 训练用",
        "Cricket Bat" to "板球拍 木质",
        "Cricket Helmet" to "板球头盔",
        "Cricket Wicket" to "板球三柱门",
        "Feather Shuttlecock" to "羽毛球 一筒12只装",
        "Tennis Ball" to "网球 训练球",
        "Tennis Racket" to "网球拍 初学款",
        "Golf Ball" to "高尔夫球 一盒装",
        "Iron Golf" to "高尔夫铁杆",
        // 鞋
        "Nike Baseball Cleats" to "Nike 棒球钉鞋",
        "Puma Future Rider Trainers" to "Puma Future Rider 复古跑鞋",
        "Sports Sneakers Off White & Red" to "运动板鞋 米白拼红",
        "Sports Sneakers Off White Red" to "运动板鞋 米白红",
        "Black & Brown Slipper" to "黑棕拼色拖鞋",
        "Calvin Klein Heel Shoes" to "Calvin Klein 高跟鞋",
        "Golden Shoes Woman" to "金色女士单鞋",
        "Pampi Shoes" to "Pampi 女士单鞋",
        "Red Shoes" to "红色女士单鞋",
        // 衣 / 裙
        "Blue & Black Check Shirt" to "蓝黑格纹衬衫",
        "Men Check Shirt" to "男士格子衬衫",
        "Man Plaid Shirt" to "男士格纹衬衫",
        "Man Short Sleeve Shirt" to "男士短袖衬衫",
        "Gigabyte Aorus Men Tshirt" to "技嘉 Aorus 纪念T恤",
        "Blue Frock" to "蓝色连衣裙",
        "Girl Summer Dress" to "夏日少女连衣裙",
        "Gray Dress" to "灰色连衣裙",
        "Short Frock" to "短款连衣裙",
        "Tartan Dress" to "格纹连衣裙",
        "Black Women's Gown" to "黑色长礼服裙",
        "Corset Leather With Skirt" to "皮质束身上衣 配半裙",
        "Corset With Black Skirt" to "束身上衣 配黑裙",
        "Dress Pea" to "豌豆印花连衣裙",
        // 包
        "Blue Women's Handbag" to "蓝色女士手提包",
        "Women Handbag Black" to "黑色女士手提包",
        "Heshe Women's Leather Bag" to "Heshe 真皮女包",
        "White Faux Leather Backpack" to "白色 PU 双肩包",
        // 墨镜
        "Black Sun Glasses" to "黑框太阳镜",
        "Classic Sun Glasses" to "经典款太阳镜",
        "Green and Black Glasses" to "绿黑拼色墨镜",
        "Party Glasses" to "派对装饰眼镜",
        "Sunglasses" to "墨镜 黑框百搭",
    )

    /** 按品类 + id 取一个具体的二手商品名（同一商品名字永远稳定） */
    private fun cloudTitle(category: String, id: Long): String {
        val pool = CLOUD_TITLES[category] ?: return FALLBACK_TITLE
        return pool[(id % pool.size).toInt()]
    }

    /** 云端分类映射到本 App 的六个分类 */
    private fun mapCategory(raw: String): String = when (raw) {
        "smartphones", "mobile-accessories", "laptops", "tablets" -> "数码产品"
        "furniture", "home-decoration", "kitchen-accessories" -> "生活电器"
        "sports-accessories", "motorcycle", "vehicle" -> "运动器材"
        "mens-shirts", "tops", "womens-dresses", "womens-bags",
        "mens-shoes", "womens-shoes", "sunglasses" -> "衣物用品"
        else -> "其他"
    }

    // 分类常量（供发布页下拉框使用）
    val CATEGORIES = listOf("教材书籍", "数码产品", "生活电器", "运动器材", "衣物用品", "其他")

    // 交易类型常量（创新点：校园特色交易模式）
    val DEAL_TYPES = listOf("出售", "求购", "交换")

    // 预设交易地点（发布时选择，方便校内当面交易）
    val DEAL_LOCATIONS = listOf("不限", "宿舍楼下", "教学楼", "图书馆", "食堂", "操场", "校门口")
}
