# LifeLab UI Test v0.3.0

本包实现 Engineering Space V0.4 定稿，覆盖 LL-01 至 LL-06。本轮应用版本为 0.3.0，数据库格式为 3。Android 安装包仅供本机交付后的个人试用。

## 安装与回退

1. 保留已有的 LifeLab 和 LifeLab Test，在 vivo X80 上打开本次签名的 APK，桌面应另出现 **LifeLab UI Test**。它使用 `com.unravel.lifelab.test.ui` 和独立附件 URI。Android 8（API 26）起可安装。
2. 首次测试只恢复随包的 `LifeLab-UI-synthetic-v0.3.json`，也可单独用本机的 v0.1、v0.2 合成文件做迁移回归。测试前需要数据时，先从旧版导出完整 JSON，保留原文件。恢复预览显示备份格式和记录计数，确认时才替换本测试版数据。备份与附件仍含明文。
3. 安装包使用临时证书，重建会生成不同签名。请保留此次 APK；下次同包名的不同证书不能覆盖安装。回到旧版时直接打开原 app。旧版应用及其私有数据和本次测试版分别存在。
4. 新版 JSON 格式为 3，旧版只支持其自身的备份格式。旧版回退需使用你保留的旧版 JSON。读取旧格式时，迁移前留下原始 JSON；确认恢复时，原状态归档后才原子写入。内置备份随应用私有存储保留，另存的 JSON 才可独立于应用持有。
5. 正文及任务长文没有单独产品字数上限。整个数据库最多 48 MiB，单附件最多 8 MiB。达到限制时应用保留已存版本，编辑器保留当前输入并提示重试。浏览器的 localStorage 容量由浏览器另行限制。

## 本轮变更

- 笔记与待办共享抽屉，打开后右侧保留原列表窄条。两页关闭时使用紧凑单列和唯一的新增按钮。抽屉显示实际计数，点击目录、返回键、边缘外的水平手势均可关闭。
- 笔记正文点击即编辑，单星标引用原笔记 ID。编辑工具栏操作 Markdown 源文，阅读页呈现相应格式与本地图片。标题层级、粗体、斜体、列表、引用、撤销和重做均可操作。分类、属性、来源、标签与移动集中在列表管理。
- 待办自定义清单与全部、星标、今日视图独立。清单可改名和重排，删除会先确认后移入 Inbox。任务移动与顺序编辑在详情按需展开。创建标题即可，完成默认折叠，子任务进度不改变主任务状态。计划日期时间、截止日期时间、状态和星标各自保存。
- 保留四底栏、主题、字体、中英文、今日、自评、实验及附件。附件使用 Android 私有目录和只读 URI 授权，敏感文件系统查看前仍需确认；无 Android 联网权限。

## 可复现构建

Windows 使用 JDK 17、Android SDK 平台 36、Build Tools 36.0.0 和 Python，从本工作树根目录执行。

```powershell
.\build.ps1 -Sdk 'E:\70_System\Development\android-sdk' -Jdk 'E:\70_System\Runtimes\jdk17' -OutputDirectory 'E:\40_Workspace\Codex\LifeLab\ui-v04-replay' -ParallelTest
node --test tests/model.cjs
```

浏览器回归使用现有 Edge 和独立工作区的 Playwright Core。设置 `PLAYWRIGHT_PATH`、`CHROMIUM_PATH`，运行 `node tests/ui.cjs` 和 `node tests/markdown-ui.cjs`。将 `LIFELAB_ASSETS` 指向解包后的 APK assets 可直接回归签名包的 WebView 资源。截图用 `LIFELAB_SCREENSHOTS` 指定路径。可复现的前后对照运行 `node tests/capture.cjs`，需要 `LIFELAB_CAPTURE_DIR` 与 `LIFELAB_BASELINE_ASSETS`。该脚本记录实际 Chromium 手机视口的连续截图，可用现有 FFmpeg 编码为无声 MP4。

## 验收范围

- 基线包 v0.2.0 对应源码提交 `1f33ba4`。其签名和原 APK SHA-256 已复核，复跑了 6 组原版手机视口回归。上轮真机已验证安装、正文与待办持久化、v0.2 合成恢复和系统附件查看。原样 v0.1 安卓恢复及完整 JSON 导出仍缺独立真机证据。
- 新版 APK 已真实构建并通过 v2/v3 签名、权限和附件 provider 核验。APK 内 WebView 资产与源码逐字节一致。9 项模型测试和 8 组离线 Chromium 手机视口回归已通过；备份往返、旧格式迁移、失败保护、附件拒绝／允许、1 万与 5 万字符、状态／进度独立和手势均用合成资料覆盖。
- 新版未在 vivo X80 安装或运行。四联图和短视频来自桌面 Chromium 的手机视口。需用户在手机上复查安装、手势和系统返回、键盘、后台切换保存、Android 系统文件选择器和附件，以及 v0.1/v0.2 原样备份恢复后冷启动。GPT 到手机 MCP 未接通，本轮无改动。

## 建议的真机验收顺序

- 安装并确认显示独立的 LifeLab UI Test，导入配套合成 JSON；用菜单和内容区横滑开关两类抽屉，检查右侧保留窄条，并试试纵向滚动和返回。
- 建立一条正文笔记，改变格式并附合成文本或图片，切到系统后台再返回，检查自动保存。加星后从收藏编辑原项，取消星标后在原目录核对。
- 建两条清单，新增标题任务、加星、移动、设置独立截止时间。把子任务完成到全数，主任务仍可为 Review；验证已完成折叠和杀进程后的状态。
- 导出完整合成备份，在新测试版恢复原样 v0.1 或 v0.2 夹具，复查预览版本、正文、原 ID 对应关系、附件及重启数据。抽查飞行模式和中英主题。
