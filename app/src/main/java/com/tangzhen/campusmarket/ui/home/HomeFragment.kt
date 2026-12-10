package com.tangzhen.campusmarket.ui.home

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.GridLayoutManager
import com.tangzhen.campusmarket.R
import com.tangzhen.campusmarket.data.MarketRepository
import com.tangzhen.campusmarket.databinding.FragmentHomeBinding
import com.tangzhen.campusmarket.ui.MainViewModel
import com.tangzhen.campusmarket.ui.search.SearchActivity

/**
 * 首页：分类宫格（第一级）
 *
 * 打开 App 先看到搜索入口和六个分类卡片（教材书籍 / 数码产品 / 生活电器 /
 * 运动器材 / 衣物用品 / 其他），点进分类后才是具体的商品列表（CategoryActivity）。
 *
 * 数据与刷新全部交给 MainViewModel：协程在 viewModelScope 里跑，
 * Fragment 只负责观察状态和转发用户操作。
 */
class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!
    private lateinit var adapter: CategoryAdapter

    /** Activity 级 ViewModel：和发布页共享同一个实例，发布后首页能立刻收到提示 */
    private val viewModel: MainViewModel by activityViewModels()

    /** 六个分类与对应的配图（与 MarketRepository.CATEGORIES 保持一致） */
    private val categoryIcons = mapOf(
        "教材书籍" to R.drawable.img_cat_textbook,
        "数码产品" to R.drawable.img_cat_digital,
        "生活电器" to R.drawable.img_cat_appliance,
        "运动器材" to R.drawable.img_cat_sports,
        "衣物用品" to R.drawable.img_cat_clothes,
        "其他" to R.drawable.img_cat_other,
    )

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        adapter = CategoryAdapter { category ->
            // 点分类卡片 -> 进入该分类的商品列表
            val intent = Intent(requireContext(), CategoryActivity::class.java)
            intent.putExtra(CategoryActivity.EXTRA_CATEGORY, category)
            startActivity(intent)
        }
        binding.recyclerView.layoutManager = GridLayoutManager(requireContext(), 2)
        binding.recyclerView.adapter = adapter
        binding.recyclerView.itemAnimator = null

        // B1 核心功能：点击搜索框进入搜索页
        binding.searchEntry.setOnClickListener {
            startActivity(Intent(requireContext(), SearchActivity::class.java))
        }

        binding.swipeRefresh.setColorSchemeColors(
            ContextCompat.getColor(requireContext(), R.color.primary)
        )
        // 下拉刷新：交给 ViewModel 的协程去请求网络
        binding.swipeRefresh.setOnRefreshListener { viewModel.refreshAll() }

        // 观察分类数据，统计每个分类的在售件数（LiveData 单向数据流）
        viewModel.items.observe(viewLifecycleOwner) { list ->
            val uiList = categoryIcons.map { (name, icon) ->
                CategoryUi(name, icon, list.count { it.category == name })
            }
            adapter.submitList(uiList)
            binding.emptyView.visibility =
                if (list.isEmpty()) View.VISIBLE else View.GONE
        }

        // 刷新状态由 ViewModel 控制（旋转屏幕 / 切页后状态不会错乱）
        viewModel.refreshing.observe(viewLifecycleOwner) { refreshing ->
            binding.swipeRefresh.isRefreshing = refreshing
        }

        // 一次性提示（网络失败 / 同步结果），弹完立即消费掉
        viewModel.message.observe(viewLifecycleOwner) { msg ->
            if (!msg.isNullOrBlank()) {
                Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                viewModel.clearMessage()
            }
        }

        // 首次进入：云端商品缓存为空时静默触发一次网络请求
        if (!MarketRepository.hasCloudData()) {
            viewModel.refreshAll()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
