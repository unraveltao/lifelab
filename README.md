# LifeLab v0.1.0 — 个人测试版 / Personal preview

LifeLab 是以手机为中心的轻量健康笔记、记录、待办和个人观察实验工具。首位用户是 Tom。此版本目标是尽快开始日常使用和反馈，不是经过完整设备验证的商店正式版本。

## Android 安装
- APK 包名：com.unravel.lifelab，版本 0.1.0 (1)，Android 8.0/API 26 及以上，目标 API 35。优先在 vivo X80 Android 13 验收。
- 下载 release 中的 APK，点开并按 Android 的常规安装提示安装。只安装来自当前交付的文件。
- 首次使用无数据、无需账号、无网络权限，也无需服务器。先用非敏感模拟内容检查记录、重启、导出及恢复，再录入实际资料。
- 当前 APK 使用临时个人测试签名，不是正式发布签名；源码压缩包不含签名私钥。后续如果签名改变，Android 会拒绝覆盖，须先导出备份，再卸载并安装新版本，随后恢复。卸载会清除本地数据。

## 实现
- 原生 Android Java Activity + 自带 HTML/CSS/JS 的本地 WebView；没有远端网页，没有外部运行时脚本、第三方跟踪或云服务。
- 今日：身体感受、精力、心情（可选 0–10 主观自评）、近期时间线、任务、实验入口；无记录显示缺失而非零；不等同医学分数。
- 笔记：身体、心理、运动、营养、睡眠、医疗六个分类；目录卡片、嵌套子文件夹、文件式笔记，新增/编辑/移动/删除、全局搜索。删除文件夹前须先移走内容。文本/Markdown 源文编辑；可附 PDF、图片、纯文本/Markdown 文件（每个 8 MB）。打开附件交给系统文件查看器。
- 待办：新增、编辑、删除、日期、分类、完成状态和筛选。
- 实验：问题、计划、可自定义的一个数值指标和单位、原始观察、趋势条、计划版本历史、暂停/完成；不诊断、不提供自动医疗方案。记录可以删除；本版不是不可篡改的临床档案。
- 主题：青绿、浅色、深色、雾蓝、柔粉、暖黄、跟随系统；字体五种类别和三级大小，系统没有对应字体时回退；简体中文/英语/跟随系统。
- 本地 JSON 使用 Android 应用私有目录 AtomicFile 写入（上限 48 MB），系统自动备份禁用，不请求权限。完整 JSON 备份包含附件，未做独立加密；由用户选择导出位置并保管。文件恢复需确认。
- AI 协作：用户主动导出指定实验 JSON；导入格式 `{"category":"mind","text":"观察草稿"}` 的 AI 记录，显示可编辑预览，确认后保存并标记来源。本版无实时 MCP 或 AI 模型服务。
- 设计：原始温暖色彩、轻量像素式状态条、圆润底部导航、堆叠文件卡片。Figma 参考：https://www.figma.com/design/KDhcxSqQxfrq6sOJspeGhQ?node-id=8-88 。

## 构建
需要 Java（本次 JRE 21）、Eclipse ECJ JAR、Android SDK API 35、Build Tools 35（含 core-lambda-stubs.jar、aapt2、D8、zipalign、apksigner），zip/keytool，bash。
```sh
ANDROID_JAR=/path/android-35/android.jar \
BUILD_TOOLS=/path/build-tools/35.0.0 \
ECJ_JAR=/path/ecj.jar \
./build.sh
```
构建脚本默认生成本机个人测试 keystore，务必仅私下保存；正式发布需另行管理签名。可通过 LIFELAB_KEYSTORE、LIFELAB_KEY_ALIAS、LIFELAB_KEY_PASS 指定测试/自有密钥。不要把正式密钥、口令、健康数据添加到代码仓库。

## 验收证据（2026-12-24）
- `node tests/model.cjs`：9 组模型测试通过。
- `node tests/ui.cjs`：12 组 Chromium 159 手机视口（390×844）测试通过；需要 npm playwright（PATH 或 PLAYWRIGHT_PATH）及可用 Chromium（CHROMIUM_PATH），截图与日志见 tests/ 和 test-log.txt。使用模拟数据、浏览器 localStorage 替代 Android bridge。真实 Android 的 WebView、文件选择、私有文件持久化、系统返回与附件查看器没有在真机运行验证。
- Android API 35 下完成资源编译、Java 编译、DEX 生成、zipalign、APK 签名，apksigner v2/v3 验证成功，aapt2 检查包名、版本、min/target API，无 uses-permission 声明。编译有 Android 系统栏 API 弃用警告，后续处理。
- 交付前修复了页面全局 top 命名冲突会导致空白的问题，复跑 UI 测试通过。
- 真机验收：安装启动并飞行模式；写笔记/嵌套目录/附件，关闭后重开；记录状态、勾选待办；建立实验、添加数据和修改计划；切换配色字体语言；导出备份、还原模拟数据；检查 Android 返回键、键盘、状态/导航栏、PDF 打开。失败时记录截图、机型、Android 与 WebView 版本，不提交真实隐私数据。

## 后续
真机验证后迭代；增进医疗档案独立授权、应用锁、加密备份/存储、删除恢复、Markdown 渲染与导入导出、更多语言、可访问性、数据容量；MCP 设计先评估授权和移动端连接方式；iOS 与商店分发、地区合规、正式签名和跨设备测试单独安排。当前未建立代码仓库、没有对外发布。
