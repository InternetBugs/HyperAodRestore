<p align="center">
  <img src="app/src/main/res/drawable-nodpi/sunset.png" width="108" height="108" alt="落日与新月">
</p>

<h1 align="center">HyperAodRestore · 全屏 AOD 恢复</h1>

<p align="center">
  <a href="https://github.com/InternetBugs/HyperAodRestore/releases/latest">下载 APK</a> ·
  <a href="#安装">安装</a> ·
  <a href="#兼容性">兼容性</a> ·
  <a href="https://github.com/InternetBugs/HyperAodRestore/issues">反馈问题</a>
</p>

在小米澎湃 OS 上，从锁屏打开相机或钱包，再直接按电源键息屏，有时只剩下黑底小钟，原来的全屏壁纸消失了。HyperAodRestore 是一个 LSPosed 模块，用来恢复系统原生的全屏息屏显示（AOD）。

## 修复内容

- **全屏壁纸**　当相机、钱包等遮挡锁屏的页面关闭时，重新检查系统的显示条件，恢复全屏 AOD。
- **息屏过渡**　在关屏时提前准备壁纸，减少先黑屏、再出现壁纸的等待。
- **景深和时钟**　切换到息屏布局时收起亮屏专用的景深前景，避免小时数字被遮住，同时恢复状态栏和通知的位置。

如果页面在关屏约 500 毫秒后仍遮挡锁屏，模块会先退回普通 AOD，等遮挡解除后再检查。这个时间用于处理持续遮挡，正常过渡可以立即开始。

## 安装

1. 在系统设置中开启全屏息屏显示，确认从普通锁屏按电源键能看到全屏壁纸。
2. 前往 [Releases](https://github.com/InternetBugs/HyperAodRestore/releases/latest)，下载并安装 `HyperAodRestore-1.0.apk`。
3. 在 LSPosed 中启用「全屏 AOD 恢复」，作用域只勾选 **系统界面**（`com.android.systemui`）。
4. 重启系统界面或重启手机。

模块通过 LSPosed 管理。安装后可在锁屏打开相机，直接按电源键息屏，检查壁纸和完整的时钟能否一起显示。

**从早期测试版迁移**　如果装过 `dev.aodrestore.hyperos`，请在 LSPosed 中先停用旧模块，再启用 `io.github.internetbugs.HyperAodRestore`。Android 会将这两个包名识别为两个应用。

## 兼容性

需要设备原生支持并已开启全屏 AOD。最低安装版本为 Android 14，实际兼容性取决于 HyperOS 系统界面的内部实现。

| 真机验证环境 | 版本 |
| --- | --- |
| 设备 | 小米 15（dada） |
| 系统 | HyperOS `OS4.0.4.0.XOCCNXM` · Android 17 |
| 系统界面 | `17.03.260226.r` |
| LSPosed | `2.2.1` |

已在上述设备验证普通锁屏、锁屏相机和钱包关屏场景。持续遮挡时的回退逻辑经过模拟测试。其他机型或系统版本可能需要单独适配。

遇到问题时，请在 [Issues](https://github.com/InternetBugs/HyperAodRestore/issues) 中提供机型、完整系统版本、系统界面版本和复现步骤。可用以下命令查看模块日志。

```sh
adb logcat -s HyperAodRestore
```

## 从源码构建

使用 JDK 21 和 Android SDK 36，在项目根目录运行以下命令。

```sh
./gradlew :app:assembleDebug
```

Windows 下使用 `gradlew.bat :app:assembleDebug`。调试包位于 `app/build/outputs/apk/debug/app-debug.apk`，与发布版使用不同的签名。
