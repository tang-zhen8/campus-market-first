package com.tangzhen.campusmarket

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.tangzhen.campusmarket.data.MarketRepository
import com.tangzhen.campusmarket.databinding.ActivityMainBinding
import com.tangzhen.campusmarket.ui.home.HomeFragment
import com.tangzhen.campusmarket.ui.message.MessageFragment
import com.tangzhen.campusmarket.ui.mine.MineFragment
import com.tangzhen.campusmarket.ui.publish.PublishFragment

/**
 * 主界面：单 Activity + 底部导航 + 四个 Fragment
 *
 * 基础版与增强版功能完全一致（云同步/AI/搜索/收藏/留言/盯盘降价提醒/图片处理），
 * 唯一区别：基础版**不含桌面小组件**，因此这里没有小组件快照推送与点击转发逻辑。
 */
class MainActivity : AppCompatActivity() {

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

        // 请求通知权限（降价提醒依赖；未授权时通知静默跳过，可降级运行）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotification.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        // 初始化数据层：读取云端商品本地缓存 + 恢复收藏/盯盘/留言状态
        MarketRepository.init(applicationContext)

        if (savedInstanceState == null) {
            switchTo(HomeFragment(), "首页")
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

    private fun switchTo(fragment: Fragment, title: String) {
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, fragment)
            .commit()
        binding.toolbar.title = title
    }
}
