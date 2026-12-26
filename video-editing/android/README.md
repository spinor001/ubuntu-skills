# 修狗剪辑 Android 1.0

本机离线单草稿编辑器，Android 10 起，安装包按 CPU 架构区分。手机选 XGEdit-arm64-v8a.apk，模拟器选 XGEdit-x86_64.apk。内置 FFmpeg 的原生库为 4 KB 页对齐，尚未验证 16 KB 页设备。应用无需联网，无全盘存储权限。

## 使用

1. 导入一个或多个视频，或从其他应用分享视频到修狗剪辑。系统文件选择器只授权所选素材。素材复制到应用私有目录，导出需要额外空间。
2. 轻触缩略图定位，拖动两侧手柄调整入点和出点。在内部定位后点“分割”，长按片段可调整次序、复制或移除。播放预览当前原片，最终速度、混音、字幕和画幅在导出后查看。
3. 独立设置各段原声增益与 0.25 到 4 倍保音调变速。选配一条配音和一条音乐，点已选音轨可调成片起点和音量。可导入一个与最终成片时间一致的 UTF-8 SRT，字幕会压入画面。改变片段和速度后，请重新核对字幕。
4. 选择比例、适配方式和短边像素后，确认剪辑点并导出。MP4 输出到 Movies/修狗剪辑，按首段原名追加时间。后台导出请勿强制关闭应用。
5. 自动保存一份手机草稿。新建会在确认后清空草稿及私有素材副本，不影响相册中的原片与成片。没有桌面版的工程互通、AI 粗剪、自动转写和人声分离。

## 构建

执行 `SDK=/path/to/sdk ./build.sh`。默认需要 JDK 11、Android 34 平台、aapt、D8、zipalign、apksigner、curl、zip、unzip 和 openssl。可用 TOOLS、ANDROID_JAR、R8 覆盖路径。密钥生成到 ~/.local/share/xg-editor/，更新签名需要保留该目录，切勿提交。下载依赖后校验 SHA-256。FFmpegKit full-gpl 6.0-2、smart-exception-java 和 smart-exception-common 0.2.1 的来源与版本见 build.sh，FFmpegKit 及其组件的许可证位于 APK 的 assets/licenses。当前仅本地测试，未在应用商店发布。上游源码 https://github.com/arthenica/ffmpeg-kit 和 https://github.com/tanersener/smart-exception 。

## 回归检查

Android 14 x86_64 模拟器上导入 12.25 秒 4:5 测试视频，拖动手柄、分割、第二段设置 1.25 倍，加入 WAV 和双条中文字幕，选择 9:16 模糊填充。核对重新安装时恢复草稿，分别导出 720×1280 与 1080×1920，后者在导出时按 Home。使用 adb pull 从 Movies/修狗剪辑 取回成片，用 ffprobe 核对 H.264、AAC、24 fps、尺寸与时长，用 FFmpeg 完整解码并抽帧试听。未用目标 ARM64 手机验证。
