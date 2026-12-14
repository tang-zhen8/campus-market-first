package com.tangzhen.campusmarket.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.tangzhen.campusmarket.MainActivity
import com.tangzhen.campusmarket.R
import com.tangzhen.campusmarket.data.MarketRepository
import com.tangzhen.campusmarket.model.Item
import com.tangzhen.campusmarket.utils.Money
import org.json.JSONArray
import org.json.JSONObject

/**
 * 「桌面星标闪送」小组件（伴生模块 P1 + 创新点一）
 *
 * 把用户"盯盘"中的商品钉在桌面上：解锁手机即可看到标题与价格，
 * 实现"信息找用户"，无需反复打开 App 刷新。
 *
 * ── 数据同步机制 ─────────────────────────────────────────────
 * 1. 单一数据源：仓库层 MarketRepository 是唯一真相，数据一变就回调；
 * 2. 快照持久化：把最多 3 条盯盘商品以 JSON 写入 SharedPreferences，
 *    应用进程被杀 / 手机重启后小组件依然有内容；
 * 3. 排序按「盯盘时间」倒序（不是发布时间），
 *    这样新盯的商品一定排在第一位，不会出现"内容锁死不变"；
 * 4. 每次数据变更 + 系统周期刷新（30 分钟）+ 手动刷新，都会重绘小组件。
 *
 * ── 产品化细节 ───────────────────────────────────────────────
 * · 快照里保留完整商品信息（含 id / 描述 / 分类），
 *   点击任意一行可直达该商品详情，且 App 进程被杀后依然能打开；
 * · 按实际尺寸决定显示 1~3 行，用户把小组件缩到 1 格高时不会出现内容被裁；
 * · 空态给出明确引导文案，而不是一句干巴巴的"暂无数据"；
 * · 标题栏常驻「＋ 发布」按钮，对应伴生模块 P1 要求的"一键快捷入口"。
 */
class StarredWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        ensureSnapshot(context)
        render(context, appWidgetManager, appWidgetIds)
    }

    /** 用户拖动改变小组件尺寸时触发，按新高度重新决定显示几行 */
    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        render(context, appWidgetManager, intArrayOf(appWidgetId))
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_REFRESH) {
            pushUpdate(context)
        } else {
            super.onReceive(context, intent)
        }
    }

    /** 快照中的一条盯盘商品（比只存标题价格多带 id 等信息，用于点击直达详情） */
    private data class Row(
        val id: Long,
        val title: String,
        val price: Double,
        val description: String,
        val category: String,
        val seller: String,
        val dealType: String,
        val location: String,
        val tags: List<String>,
        val dropped: Boolean,
    ) {
        /** 还原成完整 Item，供详情页在冷启动时使用 */
        fun toItem(): Item = Item(
            id = id,
            title = title,
            price = price,
            description = description,
            category = category,
            sellerName = seller,
            publishTime = "盯盘商品",
            dealType = dealType,
            location = location,
            trustTags = tags.ifEmpty { listOf("本校学生认证") },
            isFromCloud = true,
            isStarred = true,
            priceDropped = dropped,
        )
    }

    companion object {
        /** 手动刷新（也用于 App 内数据变化后广播刷新） */
        const val ACTION_REFRESH = "com.tangzhen.campusmarket.action.WIDGET_REFRESH"

        private const val PREFS = "starred_widget"
        private const val KEY_SNAPSHOT = "snapshot"
        private const val MAX_ROWS = 3

        /** 行点击的 PendingIntent requestCode 基数（每行用 基数 + 行号，避免相互覆盖） */
        private const val REQ_DETAIL_BASE = 1000

        /**
         * App 内数据变化时调用：把最新盯盘列表写成快照并立即重绘小组件。
         * 发布、收藏、留言、盯盘切换都会走到这里（由 MainActivity 注册的回调触发）。
         */
        fun pushUpdate(context: Context) {
            val app = context.applicationContext
            val items = MarketRepository.getStarredItems().take(MAX_ROWS)
            val array = JSONArray()
            items.forEach { item ->
                array.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("title", item.title)
                        put("price", item.price)
                        put("desc", item.description)
                        put("category", item.category)
                        put("seller", item.sellerName)
                        put("deal", item.dealType)
                        put("location", item.location)
                        put("dropped", item.priceDropped)
                        put("tags", JSONArray(item.trustTags))
                    }
                )
            }
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_SNAPSHOT, array.toString())
                .apply()

            refreshAll(app)
        }

        /** 只重绘，不改数据（onUpdate / 手动刷新时用） */
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, StarredWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                StarredWidgetProvider().render(context, manager, ids)
            }
        }

        /**
         * 按 id 从快照里取出商品。
         * 用途：App 进程被系统回收后，用户从桌面点进小组件，
         * 内存列表里可能还没有这件商品（尤其是云端商品），用它兜底，避免详情页打开即关闭。
         */
        fun snapshotItemFor(context: Context, id: Long): Item? =
            readSnapshot(context).firstOrNull { it.id == id }?.toItem()

        /** 首次添加小组件且从未同步过时，先用仓库当前状态兜底 */
        private fun ensureSnapshot(context: Context) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (!prefs.contains(KEY_SNAPSHOT)) {
                pushUpdate(context)
            }
        }

        private fun readSnapshot(context: Context): List<Row> {
            val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_SNAPSHOT, null) ?: return emptyList()
            return try {
                val array = JSONArray(raw)
                (0 until array.length()).map { i ->
                    val obj = array.getJSONObject(i)
                    val tags = obj.optJSONArray("tags")?.let { ta ->
                        (0 until ta.length()).map { ta.getString(it) }
                    }.orEmpty()
                    Row(
                        id = obj.optLong("id", -1L),
                        title = obj.optString("title"),
                        price = obj.optDouble("price", 0.0),
                        description = obj.optString("desc"),
                        category = obj.optString("category"),
                        seller = obj.optString("seller", "本校同学"),
                        dealType = obj.optString("deal", "出售"),
                        location = obj.optString("location"),
                        tags = tags,
                        dropped = obj.optBoolean("dropped", false),
                    )
                }
            } catch (e: Exception) {
                emptyList()
            }
        }

        /**
         * 按系统给出的可用高度换算可显示行数：1 格高只放 1 行，避免文字被裁。
         * 取 MIN/MAX 高度的较大值 —— 各家桌面回报不一致，
         * 有的只给"可缩到多小"（Lawnchair），有的给"当前格子多高"，
         * 取最大值才能反映真实可用空间。
         */
        private fun maxRowsFor(options: Bundle?): Int {
            val minH = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
            val maxH = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0
            val heightDp = maxOf(minH, maxH)
            // 完全拿不到尺寸时不做裁剪，按默认 4×2 显示全部行
            if (heightDp <= 0) return MAX_ROWS
            return when {
                heightDp >= 110 -> MAX_ROWS
                heightDp >= 85 -> 2
                else -> 1
            }
        }
    }

    private fun render(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val snapshot = readSnapshot(context)

        val openAppIntent = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val refreshIntent = PendingIntent.getBroadcast(
            context, 1,
            Intent(context, StarredWidgetProvider::class.java).apply { action = ACTION_REFRESH },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // 伴生模块 P1「一键快捷入口」：桌面上一步进发布页，不用先打开 App 再点导航
        val publishIntent = PendingIntent.getActivity(
            context, 2,
            Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_PUBLISH, true)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val rowIds = listOf(
            Triple(R.id.row1, R.id.tvTitle1, R.id.tvPrice1),
            Triple(R.id.row2, R.id.tvTitle2, R.id.tvPrice2),
            Triple(R.id.row3, R.id.tvTitle3, R.id.tvPrice3),
        )

        for (id in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_starred)
            val limit = maxRowsFor(manager.getAppWidgetOptions(id))
            val visible = snapshot.take(limit)

            views.setTextViewText(
                R.id.tvWidgetCount,
                if (visible.isEmpty()) "" else context.getString(R.string.widget_count, visible.size)
            )

            rowIds.forEachIndexed { index, (rowId, titleId, priceId) ->
                val entry = visible.getOrNull(index)
                if (entry == null) {
                    views.setViewVisibility(rowId, View.GONE)
                } else {
                    val priceText = Money.format(entry.price)
                    views.setViewVisibility(rowId, View.VISIBLE)
                    views.setTextViewText(titleId, entry.title)
                    views.setContentDescription(rowId, "${entry.title}，$priceText，点击查看详情")

                    // 创新点：降价商品价格显示为红色 ↓，一眼看到捡漏机会
                    if (entry.dropped) {
                        views.setTextViewText(priceId, "$priceText ↓")
                        views.setTextColor(priceId, context.getColor(R.color.price_drop))
                    } else {
                        views.setTextViewText(priceId, priceText)
                        views.setTextColor(priceId, context.getColor(R.color.text_secondary))
                    }

                    // 点这一行直达该商品详情（而不是笼统地回到首页）
                    views.setOnClickPendingIntent(rowId, detailIntent(context, index, entry.id))
                }
            }

            val empty = visible.isEmpty()
            views.setViewVisibility(R.id.layoutEmpty, if (empty) View.VISIBLE else View.GONE)

            views.setOnClickPendingIntent(R.id.widgetRoot, openAppIntent)
            views.setOnClickPendingIntent(R.id.btnWidgetPublish, publishIntent)
            // 点计数区手动刷新（系统 30 分钟一次，用户也可能想立刻看到最新价）
            views.setOnClickPendingIntent(R.id.tvWidgetCount, refreshIntent)
            manager.updateAppWidget(id, views)
        }
    }

    /**
     * 生成"打开某件商品详情"的 PendingIntent。
     * 走 MainActivity 中转而不是直接拉起详情页：
     * MainActivity 会先初始化数据仓库，避免进程被杀时详情页拿不到数据直接闪退关闭。
     */
    private fun detailIntent(context: Context, rowIndex: Int, itemId: Long): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_OPEN_ITEM_ID, itemId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context, REQ_DETAIL_BASE + rowIndex, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
