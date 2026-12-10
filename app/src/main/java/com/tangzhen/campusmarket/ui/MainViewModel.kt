package com.tangzhen.campusmarket.ui

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tangzhen.campusmarket.data.MarketRepository
import com.tangzhen.campusmarket.model.Item
import kotlinx.coroutines.launch

/**
 * 主界面 ViewModel（最低复杂度标准第 4 条：协程 + ViewModel）
 *
 * 为什么要有它？
 *  - Fragment / Activity 只负责"显示"和"收集用户操作"，不直接碰网络和线程；
 *  - 所有耗时任务（网络刷新、云端同步、发布上传）都放进 viewModelScope：
 *      · 页面销毁时协程自动取消，不会把结果回调到已经消失的界面上（防内存泄漏）；
 *      · 协程默认跑在 IO 线程，主线程不卡顿。
 *  - 屏幕旋转重建时 ViewModel 不销毁，正在进行的刷新不会中断。
 *
 * 数据真相仍然在 MarketRepository（桌面小组件也读它），
 * ViewModel 只是"协程调度 + 状态暴露"这一层。
 */
class MainViewModel : ViewModel() {

    /** 商品列表：直接观察仓库层的 LiveData（单向数据流，UI 不修改源数据） */
    val items: LiveData<List<Item>> = MarketRepository.items

    /** 是否正在刷新（控制下拉刷新的转圈动画） */
    private val _refreshing = MutableLiveData(false)
    val refreshing: LiveData<Boolean> = _refreshing

    /** 一次性提示消息（Toast 用，界面消费后调用 clearMessage 置空，避免重复弹） */
    private val _message = MutableLiveData<String?>()
    val message: LiveData<String?> = _message

    /**
     * 刷新：同时请求两路数据
     *  1. dummyjson 公开商品库（网络技术点）
     *  2. 云数据库共享商品池（云存储技术点，多设备同步）
     * 两个请求串行放在同一个协程里，全部结束后统一收起刷新动画。
     */
    fun refreshAll() {
        if (_refreshing.value == true) return
        viewModelScope.launch {
            _refreshing.value = true
            val networkMsg = MarketRepository.refreshFromNetwork()
            val cloudMsg = MarketRepository.syncFromCloud()
            // 网络这路失败时优先提示失败原因，否则提示云端同步结果
            _message.value =
                if (networkMsg.contains("失败") || networkMsg.contains("无网络")) networkMsg
                else cloudMsg
            _refreshing.value = false
        }
    }

    /** 发布商品（在协程里执行；addItem 内部会把商品上云） */
    fun publish(
        title: String,
        price: Double,
        description: String,
        category: String,
        dealType: String,
        location: String,
        imageDataUri: String,
    ) {
        viewModelScope.launch {
            MarketRepository.addItem(title, price, description, category, dealType, location, imageDataUri)
            _message.value = "发布成功，已同步到云端"
        }
    }

    /** 提示已被界面消费，清空避免旋转屏幕后重复弹出 */
    fun clearMessage() {
        _message.value = null
    }
}
