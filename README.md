# 红果轻滑

## 安装

1. 在手机上打开 `hongguo-swipe.apk` 安装，支持 Android 7.0 及以上。
2. 打开「红果轻滑」，点「打开无障碍设置」，启用「红果轻滑」。Android 13 及以上若显示「受限设置」，从系统设置进入「应用 → 红果轻滑 → 应用详情」，在右上角菜单点「允许受限设置」，再回到无障碍设置开启服务。[Android 帮助](https://support.google.com/android/answer/12623953?hl=zh-Hans)
3. 回到「红果轻滑」，确认权限已开启、服务已连接，开启「自动上滑」，再打开「红果免费短剧」。

手机重启并首次解锁后，Android 会重新连接系统设置里已启用的「红果轻滑」无障碍服务。此前开启的「自动上滑」会从本地设置恢复，无需打开首页。

首次等待默认 4.5 秒，补滑间隔默认 5.5 秒，从首滑结束计时。时间浮动默认关闭。带倒计时的广告以首次读数估算复查时间，到了该时间仍读到正数就继续等。出现明确的可滑提示后，达到首次等待设置即可上滑。两项间隔支持 0–60 秒和毫秒精度，保存后从下一条广告开始使用。切走或关闭开关会取消本条广告的待执行动作，回到同一条广告时保持取消状态，避免重复上滑。

开启自动上滑后，服务监听系统窗口变化，以便在离开目标应用时取消手势。仅处理红果（com.phoenix.read）与番茄免费小说（com.dragon.read）的内容变化和滚动事件。两款应用的内容变化事件按页面状态限频。确认正剧后扫描间隔为 2 秒，持续 30 秒后为 3 秒。普通广告间隔为 600 毫秒，长倒计时期间最长为 6 秒，最后 3 秒恢复 600 毫秒。滚动事件间隔为 250 毫秒，窗口切换和手势到期复查独立处理。连续 OCR 无有效结果时，重试间隔从 2.5 秒逐步延长到 8 秒。关闭总开关后停止订阅界面事件。

## 应用内更新

仓库及 Release 已公开。新版首页直接点「检查更新」，无需 GitHub 账号、令牌或 key。正式版下载 `hongguo-swipe.apk`，独立 OCR 测试版下载 `hongguo-swipe-ocr-test.apk`，两种版本分别沿用各自签名，支持覆盖升级。[正式版最新 APK](https://github.com/guol-fnst/skill_hg_ad/releases/latest/download/hongguo-swipe.apk) · [OCR 测试版最新 APK](https://github.com/guol-fnst/skill_hg_ad/releases/latest/download/hongguo-swipe-ocr-test.apk)

旧版若仍显示令牌弹窗，请先用上述公开链接手动安装一次同渠道新版，之后即可在应用内无令牌更新。首页也有「浏览器下载」入口，用于 GitHub API 限流或连接不稳定时直接下载 APK。

发现新版后点「下载 APK」。应用核对 APK 的 SHA-256、包名、版本和签名。下载完成后点「安装已下载的更新」，按系统提示确认。Android 8.0 及以上如果要求授权，请允许「红果轻滑」安装未知应用，再回到首页点安装。更新检查由手动点击触发。

## 识别与诊断

红果免费短剧包名为 `com.phoenix.read`，番茄免费小说为 `com.dragon.read`，两者共用同一套短剧组件与识别规则，各自保存广告状态。切换应用时会取消原应用的待执行手势，返回同一条广告时仍保持取消状态。公开节点样本显示，播放卡片的媒体容器中有「广告」节点，卡片底部另有「上滑继续观看短剧」或「X 秒后可继续上滑观看短剧」。自动上滑要求同一张可见卡片同时提供这两项依据。等待类补滑还要求窗口与可见素材标签一致。若素材标签不足或变化，工具会保留当前广告状态，等待确认正剧后再处理后续广告。[小米应用商店](https://r.app.xiaomi.com/details?id=com.phoenix.read) · [直接可滑样本](https://github.com/user-attachments/files/29092674/file.zip) · [等待样本](https://github.com/user-attachments/files/29092652/file.zip) · [正剧样本](https://github.com/user-attachments/files/32430107/file.zip)

横屏右上角的「上滑继续观看剧集」也可触发一次上滑。Android 14 及以上默认启用局部 OCR：先用无障碍节点确认目标应用在前台、完整卡片内有右上角「广告」标记及同分支素材标签，再截取该窗口，仅将标记左侧的提示区域送入内置 ML Kit 中文模型。无文字控件只用于确定裁剪范围，不用于判断可滑。识别到明确可滑文案后，重新核对前台、窗口和广告归属，再发送一次上滑。没有倒计时、直接可滑的广告同样支持。OCR 不会把倒计时文案当成可滑依据。

OCR 默认至少间隔 2.5 秒，读取到倒计时后会将下次识别延后至接近倒计时结束（最多间隔10秒）。提交上滑手势后停止本条广告的截图。识别结果过期但尚未提交手势时，可按原间隔重新识别；切走红果、锁屏、关闭总开关或 OCR 开关后停止识别。模型按需加载，截图及裁剪图仅在内存处理，不保存或上传。识别错误会退避 5、15、30 秒，系统不允许截图时不会绕过限制。竖屏继续使用原有节点规则。首页可关闭「识别画面上的上滑提示」；Android 13 及以下只使用节点规则。[ML Kit 中文识别](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)

遇到广告未触发、未滑走或误判时，在首页点「复制诊断」，附上对应时刻的页面截图或底部提示原文。日志保存在本机，记录节点判定、局部 OCR 结果及耗时、手势回调和后续页面状态。诊断日志默认关闭，可在首页「更新与诊断」中开启后再记录。系统报告手势完成后，仍需看到正剧控件才会记录「已确认返回正剧」。

广告标记不满足规则时，诊断会分别记录“无卡片归属”“不在媒体容器内”“不在顶部30%区域”，以及节点的卡片、分支编号和相对坐标。活动根节点无法匹配窗口时，会记录根节点窗口 ID，以及当前窗口的 ID、类型、焦点、活动和屏幕编号，便于区分窗口切换与节点层级问题。

### 真机节点采集（Windows）

`tools/probe` 是独立的 ADB 诊断程序，不打包进红果轻滑。需要 JDK 17、Android SDK 35 / Build Tools 35.0.0，以及已授权的 USB 调试设备：

```powershell
./tools/probe/build.ps1
adb -s <设备序列号> install -r build/probe/probe.apk
./tools/probe/capture.ps1 -Serial <设备序列号> -Label landscape -Count 60
```

采集前停在横屏正剧或广告倒计时页面，让广告自然出现可滑提示。`Count` 是采样次数，每次启动独立 instrumentation，实际总耗时取决于节点读取速度。输出保存在 `build/evidence/`，包含带时间戳的节点树，以及采集结束后的系统窗口和无障碍状态。后两份系统状态不与每个节点快照同时取得，不能当成原子快照。节点快照记录各屏幕窗口、活动根节点、文字、描述、资源 ID、坐标、可见性、控件状态和无障碍动作，保留嵌套祖先层级。隐藏节点只保留本层信息，不继续遍历；超时或超限会标记 `truncated`，不能用来证明提示不存在。

诊断程序只采集红果的节点内容，不发送手势，不使用截图或 OCR，使用 `FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES` 保持现有无障碍服务运行。系统 dumpsys 文件可能包含其他应用的窗口信息，采集结果只保存在已被 Git 忽略的 `build/` 下。完成后可执行 `adb -s <设备序列号> uninstall local.hongguo.probe` 移除诊断程序。

## 构建和验证

使用 JDK 17、Android SDK Platform 35 和 Build Tools 35.0.0。项目附 Gradle 8.11.1 wrapper，使用 AGP 8.9.2 与内置中文 OCR 依赖，首次构建需要下载依赖。

推送到 `main` 后，GitHub Actions 自动运行识别测试、公开更新元数据测试和 Lint，编译正式版及 OCR 测试版，沿用各自持久签名，并上传到公开 Release。版本号至少为 `version.properties` 中的版本，若已有相同或更高版本，则自动递增补丁号；Android versionCode 同步递增。所有 APK 与 SHA-256 文件上传完成后才将 Release 设为 Latest，避免客户端读到不完整发布。

Linux 原构建环境执行 `./build.sh` 也会在编译、签名及校验成功后自动上传公开 Release，同时保存到 `/mnt/disk/filebrowser/software/` 与工程 `build/`。SDK 路径从 `ANDROID_SDK_ROOT` 或 `ANDROID_HOME` 读取。可通过 `HONGGUO_PUBLISH_DIR` 调整本机输出目录；`HONGGUO_PUBLISH_RELEASE=0` 只在明确需要本地构建而不发布时使用。直接运行 Gradle 的开发构建只编译，不上传；发布入口为 `build.sh` 或 main 自动工作流。

Windows 上执行 `./gradlew.bat :app:assembleExperimentDebug :app:lintProductionRelease`。独立测试 APK 在 `app/build/outputs/apk/experiment/debug/app-experiment-debug.apk`，包名 `local.hongguo.swipe.ocrtest`，可与原版共存；测试时只启用其中一个无障碍服务，防止重复处理。`productionRelease` 默认生成未签名 APK，正式覆盖更新仍需原有签名密钥。

签名文件保存在原构建主机的 `~/.local/share/hongguo-swipe/`（可用 `HONGGUO_SIGNING_DIR` 指定），包括正式版 `release.p12` / `store.pass` 与测试版 `test-debug.keystore`。发布构建不会重建签名。Actions 使用仓库加密 Secrets：`ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_TEST_KEYSTORE_BASE64`；临时解密文件在任务结束后清理。发布上传使用 GitHub 自动提供的 `GITHUB_TOKEN`，用户安装或下载 APK 无需配置任何密钥。

`./test.sh` 运行识别与调度测试，覆盖直接可滑、等待后返回正剧、补滑、节点不完整、切换应用、关闭开关、参数生效时机、OCR 广告门控、严格提示文案、单次识别、倒计时及错误退避、异步结果失效。

2026-11-29 已在 vivo V2366GA / Android 36 / 红果 7.2.5.32 上验证：最终测试版局部 OCR 在452毫秒内确认可滑，发送一次手势，并由节点确认返回正剧。15分钟有效压力对照中，局部低频 OCR 相比0.5秒一次的全窗口 OCR，累计 CPU 时间下降约87%；每3分钟整机电量计下降17.5–19.7mAh，节点基线为15.7mAh，高频对照为34.9mAh。电量计反映整机短时消耗，不能直接换算为日常新增耗电百分比。正常模式提交手势后停止截图，压力对照会强制持续识别同一广告。

### OCR 功耗对照

`tools/measure-ocr-power.ps1` 仅适用于 experiment debug 测试版。它通过仅向持有 `android.permission.DUMP` 的 shell/system 开放的调试接收器启动测试，release 包不包含该接收器。测试期间禁止手势，同一条横屏广告保持可见，并停止充电、使用无线 ADB。脚本临时固定亮度模式和息屏时间，结束或出错时恢复。

```powershell
./tools/measure-ocr-power.ps1 -Serial <无线ADB地址> -Seconds 180
```

默认先预热，再依次测节点基线、局部 OCR（2.5秒）、全窗口 OCR（0.5秒）、局部 OCR、节点基线。每组记录进程 CPU 时间、完成次数、输入像素、错误、广告门控覆盖情况及电池电量计前后读数，数据保存在 `build/power/`，不重置手机全局电池统计。可用 `tools/summarize-ocr-power.ps1 -Directory <结果目录>` 生成 CSV 汇总。两次节点基线用于观察后台负载漂移；电量差值属于整机，不能将它直接归因于本应用。连续 OCR 是压力对照，日常模式在识别可滑后就停止，不能直接把压力测试的消耗当作日常每小时耗电。结束后通过调试接收器的 `resume` 模式恢复自动手势。
