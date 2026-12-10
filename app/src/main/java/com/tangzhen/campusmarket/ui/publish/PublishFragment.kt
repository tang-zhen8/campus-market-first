package com.tangzhen.campusmarket.ui.publish

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.tangzhen.campusmarket.R
import com.tangzhen.campusmarket.data.MarketRepository
import com.tangzhen.campusmarket.data.cloud.CloudApi
import com.tangzhen.campusmarket.databinding.FragmentPublishBinding
import com.tangzhen.campusmarket.ui.MainViewModel
import com.tangzhen.campusmarket.utils.ImageUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * 发布页：填写商品信息后上架
 *
 * 创新点六「AI 拍照发布」：拍照/选图 → 图片压缩 → 云端大模型识别商品名与分类 → 自动填单，
 * 用户确认后发布，同时商品（含压缩图）写入云数据库（创新点「云存储」）。
 *
 * 异步处理（最低复杂度标准第 4 条）：
 *  - 图片压缩、AI 识别都是耗时任务，放在 viewLifecycleOwner.lifecycleScope + Dispatchers.IO，
 *    页面关闭自动取消，不会回调到已销毁的界面上；
 *  - 发布动作交给 Activity 级 MainViewModel，与首页共用同一个实例。
 */
class PublishFragment : Fragment() {

    private var _binding: FragmentPublishBinding? = null
    private val binding get() = _binding!!

    /** 与首页共享的 ViewModel（发布 / 刷新都在这里统一调度协程） */
    private val viewModel: MainViewModel by activityViewModels()

    /** 当前选中的商品图（压缩后的 data URI），发布时随商品一起上云 */
    private var imageDataUri: String = ""

    /** 拍照临时文件（FileProvider 共享给相机） */
    private var photoFile: File? = null

    // ===== 强制技术点「权限」：用系统相机 / 文件选择器，无需手动申请敏感权限 =====
    // 拍照：系统相机写入 app 私有目录，通过 FileProvider 安全共享（无需 CAMERA 运行时权限）
    private val takePicture: ActivityResultLauncher<Uri> =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
            if (success && photoFile != null) {
                onImageReady(Uri.fromFile(photoFile))
            }
        }

    // 相册：系统文件选择器，用户授权选中图片（无需 READ_MEDIA_IMAGES 权限）
    private val pickImage: ActivityResultLauncher<String> =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) onImageReady(uri)
        }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentPublishBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        // 创新点三：一键快捷发布（底部弹窗）
        binding.btnQuickPublish.setOnClickListener {
            QuickPublishSheet().show(parentFragmentManager, "quick_publish")
        }

        // 分类下拉框
        val adapter = ArrayAdapter(
            requireContext(), android.R.layout.simple_list_item_1, MarketRepository.CATEGORIES
        )
        binding.spinnerCategory.setAdapter(adapter)
        binding.spinnerCategory.setText(MarketRepository.CATEGORIES[0], false)

        // 创新点四：交易地点下拉框
        val locationAdapter = ArrayAdapter(
            requireContext(), android.R.layout.simple_list_item_1, MarketRepository.DEAL_LOCATIONS
        )
        binding.spinnerLocation.setAdapter(locationAdapter)
        binding.spinnerLocation.setText(MarketRepository.DEAL_LOCATIONS[0], false)

        // 创新点六：拍照 / 选相册 / AI 识别
        binding.btnTakePhoto.setOnClickListener {
            val dir = File(requireContext().cacheDir, "camera").apply { mkdirs() }
            photoFile = File(dir, "photo_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(
                requireContext(), "${requireContext().packageName}.fileprovider", photoFile!!
            )
            takePicture.launch(uri)
        }
        binding.btnPickImage.setOnClickListener { pickImage.launch("image/*") }
        binding.btnAiRecognize.setOnClickListener { startAiRecognize() }

        binding.btnPublish.setOnClickListener { publish() }

        // 发布成功 / 失败提示统一来自 ViewModel 的一次性消息
        viewModel.message.observe(viewLifecycleOwner) { msg ->
            if (!msg.isNullOrBlank()) {
                Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                viewModel.clearMessage()
            }
        }
    }

    /** 图片已选好：压缩 → 预览 → 开放 AI 识别按钮（协程在 IO 线程压缩） */
    private fun onImageReady(uri: Uri) {
        val appContext = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val dataUri = withContext(Dispatchers.IO) {
                ImageUtils.uriToCompressedDataUri(appContext, uri)
            }
            if (dataUri.isEmpty()) {
                Toast.makeText(requireContext(), "图片读取失败", Toast.LENGTH_SHORT).show()
                return@launch
            }
            imageDataUri = dataUri
            // 用压缩后的 data URI 直接预览（Glide 支持 data URI）
            Glide.with(requireContext()).load(dataUri).into(binding.ivPreview)
            binding.ivPreview.visibility = View.VISIBLE
            binding.btnAiRecognize.isEnabled = true
            binding.tvAiStatus.text = "照片已就绪，点下方按钮让 AI 自动填写"
            binding.tvAiStatus.setTextColor(resolveColor(R.color.primary))
        }
    }

    /** 调用云端大模型识别图片，自动填入标题与分类（协程在 IO 线程请求） */
    private fun startAiRecognize() {
        if (imageDataUri.isBlank()) return
        binding.btnAiRecognize.isEnabled = false
        binding.tvAiStatus.text = "AI 正在看图识别，请稍候…"
        val hint = binding.etDescription.text.toString().trim()

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val raw = withContext(Dispatchers.IO) {
                    CloudApi.recognizeItem(imageDataUri, hint)
                }
                val (title, category) = parseAiResult(raw)
                if (title.isNotBlank()) {
                    binding.etTitle.setText(title)
                    binding.tilTitle.error = null
                }
                if (category in MarketRepository.CATEGORIES) {
                    binding.spinnerCategory.setText(category, false)
                }
                binding.tvAiStatus.text = if (title.isNotBlank())
                    "✓ AI 已填好标题和分类，确认无误即可发布"
                else
                    "AI 没能识别出来，请手动填写标题"
                binding.btnAiRecognize.isEnabled = true
                Toast.makeText(requireContext(), "AI 识别完成", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                binding.tvAiStatus.text = "AI 识别失败：${e.message ?: "网络异常"}，可手动填写"
                binding.btnAiRecognize.isEnabled = true
            }
        }
    }

    /** 从模型输出中解析出 title / category（兼容 ```json``` 包裹与多余文字） */
    private fun parseAiResult(raw: String): Pair<String, String> {
        return try {
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            if (start == -1 || end <= start) return "" to ""
            val json = JSONObject(raw.substring(start, end + 1))
            val title = json.optString("title", "").trim()
                .replace("\n", " ").take(30)
            var category = json.optString("category", "").trim()
            // 模糊匹配到预设分类
            if (category !in MarketRepository.CATEGORIES) {
                category = MarketRepository.CATEGORIES.firstOrNull { it in category }
                    ?: MarketRepository.CATEGORIES.firstOrNull { category in it }
                    ?: ""
            }
            title to category
        } catch (_: Exception) {
            "" to ""
        }
    }

    private fun publish() {
        val title = binding.etTitle.text.toString().trim()
        val priceText = binding.etPrice.text.toString().trim()
        val description = binding.etDescription.text.toString().trim()
        val category = binding.spinnerCategory.text.toString()
        val dealType = when (binding.toggleDealType.checkedButtonId) {
            R.id.btnDealBuy -> "求购"
            R.id.btnDealSwap -> "交换"
            else -> "出售"
        }
        val location = binding.spinnerLocation.text.toString().takeIf { it != "不限" } ?: ""

        if (title.isEmpty()) {
            binding.tilTitle.error = "请填写标题"
            return
        }
        binding.tilTitle.error = null
        val price = priceText.toDoubleOrNull()
        if (price == null || price < 0) {
            binding.tilPrice.error = if (dealType == "求购") "请填写你的预算" else "请填写正确的价格"
            return
        }
        binding.tilPrice.error = null

        // 发布交给 ViewModel：协程里加入列表 + 后台上传云端，成功后回一条提示
        viewModel.publish(title, price, description, category, dealType, location, imageDataUri)
        clearForm()
    }

    private fun resolveColor(colorRes: Int): Int {
        return androidx.core.content.ContextCompat.getColor(requireContext(), colorRes)
    }

    private fun clearForm() {
        binding.etTitle.setText("")
        binding.etPrice.setText("")
        binding.etDescription.setText("")
        binding.spinnerCategory.setText(MarketRepository.CATEGORIES[0], false)
        binding.spinnerLocation.setText(MarketRepository.DEAL_LOCATIONS[0], false)
        binding.toggleDealType.check(R.id.btnDealSell)
        imageDataUri = ""
        photoFile = null
        binding.ivPreview.visibility = View.GONE
        binding.btnAiRecognize.isEnabled = false
        binding.tvAiStatus.text = "先拍一张闲置物品的照片，AI 会自动帮你填好标题和分类"
        binding.tvAiStatus.setTextColor(resolveColor(R.color.text_secondary))
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
