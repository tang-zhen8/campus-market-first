package com.tangzhen.campusmarket.ui.search

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import com.tangzhen.campusmarket.R
import com.tangzhen.campusmarket.data.MarketRepository
import com.tangzhen.campusmarket.databinding.ActivitySearchBinding
import com.tangzhen.campusmarket.ui.MainViewModel
import com.tangzhen.campusmarket.ui.detail.ItemDetailActivity
import com.tangzhen.campusmarket.ui.home.ItemAdapter

/**
 * 搜索页（B1 核心功能：搜索筛选）
 *
 * 三件事：
 *  1. 关键词搜索：输入即搜，匹配商品标题 / 描述 / 分类；
 *  2. 交易类型筛选：全部 / 出售 / 求购 / 交换；
 *  3. 价格排序：默认 / 从低到高 / 从高到低。
 *
 * 数据来自 MarketRepository.search（内存过滤，零网络开销）；
 * 观察 MainViewModel.items，云端同步完成后结果会自动刷新。
 */
class SearchActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySearchBinding
    private lateinit var adapter: ItemAdapter
    private val viewModel: MainViewModel by viewModels()

    private var keyword = ""
    private var dealType = "全部"
    private var sortBy = MarketRepository.SORT_DEFAULT

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySearchBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setNavigationOnClickListener { finish() }

        adapter = ItemAdapter { item ->
            val intent = Intent(this, ItemDetailActivity::class.java)
            intent.putExtra(ItemDetailActivity.EXTRA_ITEM_ID, item.id)
            startActivity(intent)
        }
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
        binding.recyclerView.itemAnimator = null

        // 输入即搜（数据在内存里，过滤很快，不需要防抖）
        binding.etSearch.doAfterTextChanged { text ->
            keyword = text?.toString().orEmpty()
            applyFilter()
        }
        binding.etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard()
                true
            } else {
                false
            }
        }
        binding.btnSearch.setOnClickListener { hideKeyboard() }

        // 交易类型筛选
        binding.chipGroupDeal.setOnCheckedChangeListener { _, checkedId ->
            dealType = when (checkedId) {
                R.id.chipSell -> "出售"
                R.id.chipBuy -> "求购"
                R.id.chipSwap -> "交换"
                else -> "全部"
            }
            applyFilter()
        }

        // 价格排序
        binding.chipGroupSort.setOnCheckedChangeListener { _, checkedId ->
            sortBy = when (checkedId) {
                R.id.chipSortAsc -> MarketRepository.SORT_PRICE_ASC
                R.id.chipSortDesc -> MarketRepository.SORT_PRICE_DESC
                else -> MarketRepository.SORT_DEFAULT
            }
            applyFilter()
        }

        // 数据源变化（例如云端同步完成）时自动重新过滤
        viewModel.items.observe(this) { applyFilter() }

        applyFilter()
    }

    private fun applyFilter() {
        val result = MarketRepository.search(keyword, dealType, sortBy)
        // 提交后滚动回顶部，让排序/筛选结果第一眼可见（否则 DiffUtil 会锚定原来的第一条）
        adapter.submitList(result) {
            binding.recyclerView.scrollToPosition(0)
        }
        binding.emptyView.visibility = if (result.isEmpty()) View.VISIBLE else View.GONE
        binding.tvResultCount.text = "找到 ${result.size} 件"
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(binding.etSearch.windowToken, 0)
    }
}
