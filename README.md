# LifeLab

[新版 LifeLab UI Test v0.3.0 安装与验收](UI-V04.md)

# LifeLab Android 0.2.0

LifeLab 在手机本地管理笔记、待办、状态和观察实验。应用 ID 为 `com.unravel.lifelab`，最低 Android 8（API 26），目标 API 35。此版本是个人测试包，构建采用临时签名。

## 并行安装 LifeLab Test

如果手机已有 LifeLab v0.1，优先测试 **LifeLab Test**。系统桌面显示 **LifeLab Test**，独立包名为 `com.unravel.lifelab.test`。原 LifeLab 继续使用 `com.unravel.lifelab`。两者的应用私有数据库和附件缓存各自独立，使用两套附件 URI。测试包与正式包采用相同的数据格式。

1. 将 `LifeLab-Test-v0.2.0-android.apk` 和 `LifeLab-Test-synthetic-v0.1.json` 复制到手机。用系统文件管理器打开测试 APK，安装后确认桌面同时显示原 LifeLab 和 LifeLab Test。已有的 LifeLab 保留原位。
2. 在 **LifeLab Test** 的设置中选择 **恢复备份**，导入随附的合成 JSON 并核对预览。打开目录中的「模拟体检」笔记，允许系统查看器打开 `test.txt`，确认它显示 `LifeLab Test synthetic offline attachment.`。可使用飞行模式验证离线行为。
3. 新建一条纯文字测试笔记，关闭并重新打开 **LifeLab Test**，确认笔记和附件仍在。使用 **导出完整备份** 保存到本机，再导入该合成备份，核对正文、当次新增笔记和附件。导出的测试数据与正式数据分开保管。

并行包使用临时测试证书。后续重建的测试包证书可能不同。保留该 APK 供重复测试。

在 Windows 使用现有 SDK 和 JDK 构建并行包。

```powershell
.\build.ps1 -Sdk 'E:\70_System\Development\android-sdk' -Jdk 'E:\70_System\Runtimes\jdk17' -OutputDirectory 'E:\40_Workspace\Codex\LifeLab\parallel-replay' -ParallelTest
```

## 安装和保留原数据

1. 如手机已有 v0.1，先在旧版打开设置，选择 **导出完整备份**。选择本机存储，将 JSON 复制到安全的位置，核对文件可读且大小合理。备份包含原文和附件，未经额外加密。暂时保留旧 APK 和原始 JSON。
2. 在无旧包的测试设备上，通过系统文件管理器打开 v0.2 APK 并按系统提示安装。手机中已有旧版时，两个包的签名不同，无法覆盖安装。请先保留旧版，等确认备份可用并决定替换后，再手动卸载旧版。卸载会清除手机中原有的应用私有数据。
3. 在 v0.2 的设置中选择 **恢复备份**，选择原始 v0.1 JSON，核对预览并确认。应用会保留原有内容、附件、来源、状态、历史和关联，并迁移到 schema 2。重新启动后抽查笔记和附件、状态、任务和实验历史。失败时保留原始 JSON，停止替换操作。
4. 回滚时，先另存 v0.2 备份以留存新记录。经你明确决定后再移除 v0.2、安装原 v0.1 APK，并恢复原始 v0.1 JSON。v0.1 无法读取 v0.2 schema 2 的备份。

旧数据库仍能由同签名新版读取时，应用会在原子替换前保存原始 JSON 的应用私有快照。用户确认恢复前也会保存现有数据库快照。这些应用私有快照随卸载清除。每次构建会生成新测试证书，签名私钥构建后移除。同一个已交付 APK 可以重复使用。

## 构建和核验

Windows 构建使用 JDK 17、Android SDK 36、Build Tools 36.0.0 和 Python 3。无需 Gradle 或联网构建。以下命令从 LifeLab 源码根目录执行。

```powershell
$stage = 'E:\40_Workspace\Codex\LifeLab'
$sdk = 'E:\70_System\Development\android-sdk'
$jdk = 'E:\70_System\Runtimes\jdk17'
.\build.ps1 -Sdk $sdk -Jdk $jdk -OutputDirectory "$stage\build-replay"
Get-FileHash "$stage\build-replay\LifeLab-v0.2.0-android.apk" -Algorithm SHA256
$env:JAVA_HOME = $jdk
& "$sdk\build-tools\36.0.0\apksigner.bat" verify --verbose --print-certs "$stage\build-replay\LifeLab-v0.2.0-android.apk"
node --test tests/model.cjs tests/mcp-probe.test.cjs tests/mcp-stdio.test.cjs
```

编译和签名用的工具版本可通过 `-BuildTools` 和 `-CompileSdk` 指定。已存在同名 APK 的输出目录会被拒绝。Android 运行时没有 INTERNET 权限，WebView 禁用网络请求。

浏览器回归使用 Edge 和仅安装在当前测试目录的 Playwright Core。截图保存于运行时指定的位置。

```powershell
$env:PLAYWRIGHT_PATH = "$stage\browser-test\node_modules\playwright-core"
$env:CHROMIUM_PATH = 'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe'
$env:LIFELAB_SCREENSHOTS = "$stage\v0.2-test\screenshots"
node tests/ui.cjs
```

## vivo X80 Android 13 真机验收

- 在飞行模式下通过系统安装器安装测试包并打开。检查底栏、系统返回和键盘是否挡住输入与保存。
- 在首页录入一行合成文本并保存。到笔记抽屉的未分类找到它，再补目录、标签和数值属性。验证缩进目录、横滑和搜索。导入测试 PDF，用系统查看器打开。涉及医疗或心理资料的附件会提示确认。
- 用待办页唯一加号创建任务。验证取消不生成任务、子任务状态比例、主任务状态、过滤和重启持久化。
- 检查今日状态、实验暂停和计划历史，切换主题、字号和语言。使用合成数据导出、重启、恢复，并比对。
- 使用旧备份前先核对安装步骤及证书差异。保持原始备份副本。已有数据和调试授权交由设备所有者处理。

## 个人数据与 MCP

本地资料使用应用私有存储，备份没有额外应用级加密，也没有应用锁。敏感标签随目录或记录移动和改名保留。医疗和心理手动 AI 草稿需要分开批准，授权在该次审核后失效。完整备份和外部查看附件都由用户显式发起。

独立 Node 测试验证八个模拟 MCP 工具、stdio 发现和查询、授权过期与撤销、分开限定医疗和心理范围、排除附件、审核及幂等重试。原型只有合成数据，状态存在测试进程内存中，且未加入 APK。手机端运行时、账号和 GPT 到手机的链路待验。当前 OpenAI 客户端公共发布资产未提供 Android 构建。官方文档和发布版见 [Secure MCP Tunnel](https://developers.openai.com/api/docs/guides/secure-mcp-tunnels) 与 [tunnel-client](https://github.com/openai/tunnel-client/releases/latest)。
