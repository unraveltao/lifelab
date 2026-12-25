# LifeLab

## Native Preview 0.4.0-native-preview.1

See the [native preview guide](native-android/PREVIEW.md) for the new Kotlin/Compose/Room build, installation, acceptance checklist and limitations. The previous Java/WebView release and instructions below are preserved.


LifeLab 是一个离线优先的 Android 笔记、待办和观察实验应用。项目使用 Java Activity、本地 WebView 和应用私有存储。

## 下载测试包

在 [LifeLab UI Test v0.3.0](https://github.com/unraveltao/lifelab/releases/tag/v0.3.0) 下载 APK 和合成测试备份。登录有仓库访问权限的 GitHub 账号后即可下载。

- **安装包** `LifeLab-Test-v0.3.0-android.apk`
- **合成测试备份** `LifeLab-UI-synthetic-v0.3.json`
- **APK 校验** `SHA256SUMS.txt`

测试包在 Android 上显示为 **LifeLab UI Test**，包名为 `com.unravel.lifelab.test.ui`。它与旧版使用不同的应用私有存储。设备需要 Android 8 或更新版本。

## 文档与维护

[UI V0.4 变更、构建、备份回退与验收](UI-V04.md) 记录当前实现和真机待验项目。

- `app/src/main/assets/` 是 WebView 页面、数据模型与样式。
- `app/src/main/java/` 是 Android 桥接、原子写入和附件查看。
- `tests/` 是合成夹具、模型测试、手机视口回归和截图复现脚本。
- `main` 保存验收候选源码与维护文档。需要试用的签名 APK 和配套合成资料放在私有 Releases。

维护时使用合成资料。备份导出的 JSON 为明文；真实健康数据、应用存储、密钥及签名文件应保留在受控本地位置。当前测试包的实机验收仍待完成。
