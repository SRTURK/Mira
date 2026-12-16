# Mira 1.8.3

Mira 是一款 Android 多帧超分相机。按一次快门，相机会自动采集 20～40 帧 RAW，使用 JCam 10.9 的 JSR-Nano 重建照片，输出宽高各为输入的两倍。

[下载 Mira 1.8.3 APK](https://github.com/SRTURK/Mira/releases/download/v1.8.3/Mira-1.8.3.apk) · [版本说明](CHANGELOG.md) · [校验文件](https://github.com/SRTURK/Mira/releases/download/v1.8.3/SHA256SUMS.txt)

## 安装

需要 Android 10 或更高版本、ARM64 处理器和支持 Camera2 RAW 输出的镜头。可用镜头取决于手机厂商向第三方应用开放的相机接口。建议预留 7 GB 可用空间，首次拍摄可能需要等待模型编译。已安装本仓库发布的 1.7 可直接覆盖升级。

## 拍摄

按下快门时记录手机方向，整组照片共用同一方向。JPG、DNG 通过 EXIF 标记旋转角度，拍摄界面保持竖屏。

- 焦距为 35 mm 等效值。点击取景画面对焦，选择快门、ISO、EV、色温或对焦后拖动滑杆调整。
- 点按快门右侧切换 JPG、RAW、RAW+JPG。双格式共用一次重建。照片保存在 `DCIM/Camera`。
- RAW 保存为无损压缩的 16 位 Linear RGB DNG，包含多帧重建后的线性 RGB 数据。

## 相册

点按快门左侧缩略图查看 Mira 拍摄的照片。左右滑动翻页，双指缩放，双击切换 1:1 与全图，放大后单指拖动。Mira DNG 放大后读取 16 位原图块，显示色调可能与内嵌预览不同。

RAW+JPG 分别显示。确认删除后只永久移除当前文件，另一份保留。

## 图像处理

Mira 按清晰度筛选并选择参考帧，通过 DIS 光流配准，将入选帧交给 JSR-Nano 重建。1.8 系列采用 EMA 274258 模型及 JCam 10.9 的 DIS、RAW 解码和重建库。C++ 负责配准调度、估噪和 DNG 封装，手机端无需 Python。

## 从源码构建

需要 JDK 17、Android SDK 36、NDK 27.2.12479018 和 Python 3.11+。配置 ANDROID_HOME 或 local.properties 中的 sdk.dir。以下命令适用于 Windows，其他平台用 ./gradlew 替代 .\gradlew.bat。

```powershell
python tools/import_engine.py ../JCam-10.9.apk
.\gradlew.bat testDebugUnitTest assembleRelease lintRelease
python tools/verify_engine.py ../JCam-10.9.apk
```

准备 JCam-10.9.apk，SHA-256 为 `358829913a734730267a09ca9ab3e43ea77af9912f99f831fae18b584f7e0beb`。导入脚本校验本地 APK、下载构建依赖并从 Smali 编译清晰度筛选模块。可选参数 --nezha-seed 包含特定小米固件的预编译缓存。默认在设备上生成。

产物位于 app/build/outputs/apk/release/app-release.apk。使用本机 Android 调试签名。不同签名无法直接覆盖安装。

## 来源与许可

Mira 客户端按 GPL-3.0-only 发布。感谢姜尧耕及 JCam、Prism RAW 和各上游贡献者。Mira 在 JCam 10.1 的 N7 调度、推理、颜色与清晰度模块基础上适配了 10.9 的运行库，独立实现相机界面、队列、动态帧数和 DNG 封装。Yanhao Li 的 NEIF 估噪移植见 [noise.cpp](app/src/main/cpp/noise.cpp)，按 AGPL-3.0-or-later 授权，详见 [LICENSES](LICENSES)。

[JCam 10.1 基础源码](https://github.com/y-g-jiang/Jiangtherapee-Cam/tree/b3d54b79886fe2cd9e8fe4ca3d06f4130d372867) · [10.1 原生库构建说明](https://github.com/y-g-jiang/Jiangtherapee-Cam/blob/v10.1/BUILD.md) · [10.1 上游组件声明](https://github.com/y-g-jiang/Jiangtherapee-Cam/blob/v10.1/third_party/README.md)

构建从官方 APK 复用 N7 模型、内核和部分原生库。模型和第三方 SDK 保留各自的许可。OpenCV 4.10.0 精简库的链接步骤及输入校验值见 tools/link_opencv.py，许可见 app/src/main/assets/third-party/opencv。LiteRT 和高通 QNN 依赖版本见 tools/dependencies.json。
