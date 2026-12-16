# 校园二手交易（Campus Market）

面向同校学生的闲置流转 App：**不做支付、不做物流**，交易靠当面验货。
Kotlin + Android 原生开发（View 体系，非跨平台框架）。

## 功能

**浏览与找货**
- 首页分类宫格（教材 / 数码 / 生活电器 / 运动器材 / 衣物 / 其他），点开进分类列表
- 关键词搜索：匹配标题、描述、分类
- 交易类型筛选（全部 / 出售 / 求购 / 交换）+ 价格排序（默认 / 升 / 降），实时显示结果数
- 商品详情：大图、信任标签、卖家、发布时间、描述

**互动与发布**
- 收藏 / 取消收藏，我的页面可查看收藏列表
- 留言互动，消息页汇总我发布的商品收到的留言
- 发布闲置：相册选图或相机拍照 → 自动压缩 → AI 识别品类并填标题 → 一键上架
- 支持求购 / 交换两种校园特色交易模式，可标注交易地点

**云端与离线**
- 商品写入云数据库，换设备 / 重装后仍能同步回来
- 网络优先、本地缓存兜底：断网时仍可浏览上次拉到的商品

**桌面盯盘小组件（伴生模块）**
- 「盯盘」的商品钉在桌面，最多 3 条，最近盯的排最前
- 点任意一条直达该商品详情（App 进程被杀也能打开）
- 标题栏常驻「＋ 发布」按钮，桌面上一步直达发布页（P1 一键快捷入口）
- 盯盘商品降价时价格标红并显示 ↓，同时推送通知
- 空态给出引导文案；支持拖动改尺寸，按高度自动决定显示几行

## 技术栈

- Kotlin + ViewBinding + 单 Activity + 底部导航 + Fragment
- MVVM 轻量分层：UI → `MainViewModel`（协程调度）→ `MarketRepository`（唯一数据源）
- 协程 + LiveData + ListAdapter/DiffUtil
- Retrofit + Gson 调公开商品 API（dummyjson）；OkHttp 直连云数据库与大模型
- Glide 加载网络图片，内存 + 磁盘缓存
- 文件缓存（JSON）+ SharedPreferences 持久化收藏 / 盯盘状态
- AppWidgetProvider 实现桌面小组件

## 目录结构

```
app/src/main/java/com/tangzhen/campusmarket/
├── MainActivity.kt              单 Activity 容器 + 底部导航
├── model/Item.kt                商品 / 留言数据模型
├── data/
│   ├── MarketRepository.kt      仓库层：全部业务逻辑与数据真相
│   ├── ItemCache.kt             网络商品本地缓存
│   ├── remote/                  Retrofit 客户端与商品接口
│   └── cloud/                   云数据库 + 大模型调用
├── ui/
│   ├── MainViewModel.kt         协程调度与状态暴露
│   ├── home/                    首页分类宫格、分类列表、商品卡片
│   ├── search/                  搜索筛选页
│   ├── detail/                  商品详情（收藏 / 留言 / 盯盘）
│   ├── publish/                 发布页、快捷发布 BottomSheet
│   ├── message/  mine/          消息页、我的页
├── utils/                       图片压缩、联网判断、价格格式、降价通知
└── widget/                      桌面盯盘小组件
```

## 运行环境

- Android Studio（Gradle 9.x 需要 **JDK 17+**）
- `compileSdk 34`，`minSdk 24`
- 需要联网（拉取云端商品与 AI 识别）

## 构建与安装

```bash
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

如果命令行构建报 JDK 版本错误，显式指定 Android Studio 自带的 JBR：

```bash
JAVA_HOME="/path/to/Android Studio/jbr" ./gradlew assembleDebug
```

> `local.properties` 记录本机 SDK 路径，不入库（见 `.gitignore`）。
> 云服务地址与密钥已内置在 `data/cloud/CloudConfig.kt`，无需额外配置即可运行。

## 桌面小组件怎么演示

1. 打开 App，进入任意商品详情页，点「盯盘到桌面」
2. 回到桌面，长按空白处 → 小组件 → 找到「校园二手交易」→ 拖到桌面
3. 小组件会显示该商品标题与价格；点这一条可直接进入详情
4. 点小组件标题栏的「＋ 发布」，即使 App 没开也会直接落到发布页
5. 在 App 内取消盯盘，桌面立即同步消失；商品降价时价格变红并出现 ↓

## 权限说明

| 权限 | 用途 | 被拒绝时的处理 |
|---|---|---|
| `INTERNET` / `ACCESS_NETWORK_STATE` | 拉取云端商品、AI 识别 | 无网络时读本地缓存 |
| 通知（Android 13+ 运行时申请） | 盯盘商品降价提醒 | 降级为应用内 Toast 提示 |
| 相机 / 相册 | 拍照发布、选图 | 走系统合约，取消不报错 |

拍照与选图使用 `TakePicture` / `GetContent` 系统合约，不需要额外的敏感权限；
临时文件通过 `FileProvider` 安全共享给相机应用。

## 数据来源说明

- 商品主数据：WorkBuddy 云数据库（用户发布内容）+ dummyjson 公开商品库（演示数据）
- 演示数据经过清洗：只保留校园相关品类、按二手折价、限制价格上限，
  并把英文标题映射为中文，保证图片与标题一致
- AI 识别：云端视觉模型，拍照后自动生成标题与分类
