package com.tangzhen.campusmarket

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.tangzhen.campusmarket.data.MarketRepository
import com.tangzhen.campusmarket.databinding.ActivityMainBinding
import com.tangzhen.campusmarket.ui.detail.ItemDetailActivity
import com.tangzhen.campusmarket.ui.home.HomeFragment
import com.tangzhen.campusmarket.ui.message.MessageFragment
import com.tangzhen.campusmarket.ui.mine.MineFragment
import com.tangzhen.campusmarket.ui.publish.PublishFragment
import com.tangzhen.campusmarket.widget.StarredWidgetProvider

/**
 * 主界面：单 Activity + 底部导航 + 四个 Fragment
 *
 * 架构说明：
 *  ui/home     首页 - 商品列表
 *  ui/publish  发布 - 上架二手商品
 *  ui/message  消息 - 留言消息汇总
 *  ui/mine     我的 - 收藏与发布
 *  data/       数据仓库层
 *  model/      数据模型层
 */
class MainActivity : AppCompatActivity() {

    companion object {
        /**
         * 桌面小组件点击某条商品时带过来的商品 id。
         * 不直接拉起详情页而先经过 MainActivity：主界面会初始化数据仓库，
         * 避免 App 进程被系统回收后，详情页拿不到数据而直接关闭。
         */
        const val EXTRA_OPEN_ITEM_ID = "open_item_id"

        /**
         * 桌面小组件「＋ 发布」按钮带过来的指令。
         * 不直接拉起发布 Activity，因为这个项目是单 Activity 架构：
         * 先经过这里初始化仓库，再切到发布 Fragment 并同步底部导航选中态。
         */
        const val EXTRA_OPEN_PUBLISH = "open_publish"
    }

    private lateinit var binding: ActivityMainBinding

    /** 强制技术点「权限」：Android 13+ 通知需要运行时授权（盯盘降价提醒用） */
    private val requestNotification =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                Toast.makeText(this, "降价提醒已开启，盯盘降价会通知你", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)

        // 请求通知权限（降价提醒创新点依赖；未授权时通知静默跳过）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotification.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        // 1. 初始化数据层：先读取云端商品的本地离线缓存（断网也能浏览）
        MarketRepository.init(applicationContext)

        // 2. 数据一变（发布 / 收藏 / 留言 / 盯盘切换 / 云端同步）就把盯盘快照推到桌面小组件，
        //    保证桌面内容永远跟 App 内状态一致，不会停留在旧数据上
        MarketRepository.onDataChanged = {
            StarredWidgetProvider.pushUpdate(applicationContext)
        }
        // 启动时按仓库真实状态重建快照：避免上次残留的盯盘内容与当前状态不一致
        StarredWidgetProvider.pushUpdate(applicationContext)

        if (savedInstanceState == null) {
            switchTo(HomeFragment(), "首页")
        }

        // 3. 响应桌面小组件的两类快捷入口：点商品进详情 / 点「＋ 发布」进发布页
        if (!handleOpenItem(intent)) {
            handleOpenPublish(intent)
        }

        binding.bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_home -> switchTo(HomeFragment(), "首页")
                R.id.nav_publish -> switchTo(PublishFragment(), "发布闲置")
                R.id.nav_message -> switchTo(MessageFragment(), "消息")
                R.id.nav_mine -> switchTo(MineFragment(), "我的")
            }
            true
        }
    }

    /** 已经在主界面时再次点桌面小组件，会走到这里而不是重新创建 Activity */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!handleOpenItem(intent)) {
            handleOpenPublish(intent)
        }
    }

    /**
     * 处理"从桌面小组件点进某件商品"。
     * 三种情况都兜住：
     *  1. 商品还在内存列表里 → 直接打开；
     *  2. 进程被杀后列表里没有（尤其云端商品）→ 用小组件快照的数据临时补一条；
     *  3. 快照里也找不到 → 给提示，而不是让详情页闪一下就关闭。
     */
    private fun handleOpenItem(intent: Intent?): Boolean {
        val raw = intent ?: return false
        val itemId = raw.getLongExtra(EXTRA_OPEN_ITEM_ID, -1L)
        if (itemId <= 0L) return false
        // 消费掉这个指令，避免屏幕旋转等重建场景重复打开详情页
        raw.removeExtra(EXTRA_OPEN_ITEM_ID)

        val item = MarketRepository.getItemById(itemId)
            ?: StarredWidgetProvider.snapshotItemFor(this, itemId)
        if (item == null) {
            Toast.makeText(this, "这件商品已经不在了，看看其他闲置吧", Toast.LENGTH_SHORT).show()
            return true
        }
        MarketRepository.injectSnapshotItem(item)
        startActivity(
            Intent(this, ItemDetailActivity::class.java)
                .putExtra(ItemDetailActivity.EXTRA_ITEM_ID, itemId)
        )
        return true
    }

    /**
     * 处理桌面小组件「＋ 发布」：切到发布页，并让底部导航的选中态跟上。
     * 消费掉 extra 是为了屏幕旋转重建时不重复切换。
     */
    private fun handleOpenPublish(intent: Intent?) {
        val raw = intent ?: return
        if (!raw.getBooleanExtra(EXTRA_OPEN_PUBLISH, false)) return
        raw.removeExtra(EXTRA_OPEN_PUBLISH)

        switchTo(PublishFragment(), "发布闲置")
        binding.bottomNav.menu.findItem(R.id.nav_publish)?.isChecked = true
    }

    private fun switchTo(fragment: Fragment, title: String) {
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, fragment)
            .commit()
        binding.toolbar.title = title
    }
}
