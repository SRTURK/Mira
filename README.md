# Mira 1.7

Android 多帧超分相机，基于 [JCam 10.1](https://github.com/y-g-jiang/Jiangtherapee-Cam/releases/tag/v10.1) 的 JSR N7。支持 Android 10 及以上的 ARM64 设备，需要 Camera2 RAW 输出。

[下载安装包](https://github.com/SRTURK/Mira/releases/download/v1.7/Mira-1.7.apk) · [版本记录](https://github.com/SRTURK/Mira/releases)

## 拍摄

- 自动采集 20～40 帧，根据清晰度、配准可靠性和位移筛选。极暗或缺少纹理时可能只保留参考帧。
- 点按快门左侧切换 JPG、RAW、RAW+JPG。RAW 为无损压缩的 16 位 Linear RGB DNG，宽高各为输入的两倍。双格式共用一次重建。
- 焦距为 35 mm 等效值。点击取景画面对焦，选择快门、ISO、EV、色温或对焦后拖动滑杆调整。
- 照片保存在 DCIM/Camera。建议预留 7 GB 工作空间。首次使用可能需要编译模型。

## 1.7

采用 EMA 197000、紧凑辅助帧解码、并行解码与推理缓存复用。配准、估噪和 DNG 封装使用 C++，手机端无需 Python。小米 17 Ultra 徕卡版 23 mm 主摄已验证 20 帧 JPG、20 帧 RAW 和 40 帧双格式。天玑路径尚未实测。

## 从源码构建

需要 JDK 17、Android SDK 36、NDK 27.2.12479018 和 Python 3.11+。配置 ANDROID_HOME 或 local.properties 中的 sdk.dir。以下命令适用于 Windows，其他平台用 ./gradlew 替代 .\gradlew.bat。

```powershell
python tools/import_engine.py
.\gradlew.bat testDebugUnitTest assembleRelease lintRelease
python tools/verify_engine.py
```

首条命令下载并校验官方 JCam 10.1 APK 与构建依赖，从公开 Smali 编译清晰度筛选模块。已有官方包时可将路径作为参数传给两条 Python 命令。可选参数 --nezha-seed 包含特定小米固件的预编译缓存。默认在设备上生成。

产物位于 app/build/outputs/apk/release/app-release.apk。使用本机 Android 调试签名。不同签名无法直接覆盖安装。

## 来源与许可

Mira 客户端按 GPL-3.0-only 发布。感谢姜尧耕及 JCam、Prism RAW 和各上游贡献者。2026-12-14 版保留并修改了 JCam 的 N7 调度、推理、颜色与清晰度模块，使用独立的相机界面、队列、动态帧数、筛选和 DNG 封装。Yanhao Li 的 NEIF 估噪移植见 app/src/main/cpp/noise.cpp，按 AGPL-3.0-or-later 授权，详见 LICENSES。

[JCam 对应源码](https://github.com/y-g-jiang/Jiangtherapee-Cam/tree/b3d54b79886fe2cd9e8fe4ca3d06f4130d372867) · [原生库构建说明](https://github.com/y-g-jiang/Jiangtherapee-Cam/blob/v10.1/BUILD.md) · [上游组件声明](https://github.com/y-g-jiang/Jiangtherapee-Cam/blob/v10.1/third_party/README.md)

构建从官方 APK 复用 N7 模型、内核和部分原生库。模型和第三方 SDK 保留各自的许可。OpenCV 4.10.0 精简库的链接步骤及输入校验值见 tools/link_opencv.py，许可见 app/src/main/assets/third-party/opencv。LiteRT 和高通 QNN 依赖版本见 tools/dependencies.json。
