# 红果轻滑

## 安装

1. 在手机上打开 `hongguo-swipe.apk` 安装，支持 Android 7.0 及以上。
2. 打开「红果轻滑」，点「打开无障碍设置」，启用「红果轻滑」。Android 13 及以上若显示「受限设置」，从系统设置进入「应用 → 红果轻滑 → 应用详情」，在右上角菜单点「允许受限设置」，再回到无障碍设置开启服务。[Android 帮助](https://support.google.com/android/answer/12623953?hl=zh-Hans)
3. 回到「红果轻滑」，确认权限已开启、服务已连接，开启「自动上滑」，再打开「红果免费短剧」。

首次等待默认 4.5 秒，补滑间隔默认 5.5 秒，从首滑结束计时。时间浮动默认关闭。两项间隔支持 0–60 秒和毫秒精度，保存后从下一条广告开始使用。切走或关闭开关会取消本条广告的待执行动作，回到同一条广告时保持取消状态，避免重复上滑。

## 识别与诊断

红果免费短剧包名为 `com.phoenix.read`。公开节点样本显示，播放卡片的媒体容器中有「广告」节点，卡片底部另有「上滑继续观看短剧」或「X 秒后可继续上滑观看短剧」。自动上滑要求同一张可见卡片同时提供这两项依据。等待类补滑还要求窗口与可见素材标签一致。若素材标签不足或变化，工具会保留当前广告状态，等待确认正剧后再处理后续广告。[小米应用商店](https://r.app.xiaomi.com/details?id=com.phoenix.read) · [直接可滑样本](https://github.com/user-attachments/files/29092674/file.zip) · [等待样本](https://github.com/user-attachments/files/29092652/file.zip) · [正剧样本](https://github.com/user-attachments/files/32430107/file.zip)

遇到广告未触发、未滑走或误判时，在首页点「复制诊断」，附上对应时刻的页面截图或底部提示原文。应用仅读取无障碍节点，日志保存在本机，记录页面判定、手势回调和后续页面状态。系统报告手势完成后，仍需看到正剧控件才会记录「已确认返回正剧」。

## 构建和验证

Linux 上使用 JDK 17+、Android SDK Platform 35 和 Build Tools 35.0.0，执行 `./build.sh`。脚本编译、签名、校验并自动发布到 `/mnt/disk/filebrowser/software/hongguo-swipe.apk`，工程内副本在 `build/hongguo-swipe.apk`。SDK 路径从 `ANDROID_SDK_ROOT` 或 `ANDROID_HOME` 读取。

首次构建会生成专用签名密钥，默认保存在 `~/.local/share/hongguo-swipe/`（可用 `HONGGUO_SIGNING_DIR` 指定），源码包不含密钥。覆盖升级时使用同一签名密钥。

`./test.sh` 运行识别与调度测试，覆盖直接可滑、等待后返回正剧、补滑、节点不完整、切换应用、关闭开关及参数生效时机。已用公开节点样本复核两类广告和正剧的分类。当前环境没有连接手机，真机上的无障碍授权、窗口读取、手势发送和实际跳过效果待验证。
