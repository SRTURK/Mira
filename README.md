# Mira 2.3

Mira 是一款 Android 后置 RAW 相机。普通模式拍摄单帧，超分模式自动采集 20～40 帧 RAW，使用 JCam 10.9 的 JSR-Nano 将照片宽高各提升到输入的两倍。

[下载 Mira 2.3 APK](https://github.com/SRTURK/Mira/releases/download/v2.3/Mira-2.3.apk) · [SHA-256](https://github.com/SRTURK/Mira/releases/download/v2.3/SHA256SUMS.txt) · [版本说明](CHANGELOG.md) · [构建指南](DEVELOPMENT.md)

| 主界面 | 滤镜选择 | ISO 调整 | 格式选择 |
|:---:|:---:|:---:|:---:|
| ![主界面](docs/screenshots/camera.png) | ![徕卡 M9 滤镜](docs/screenshots/filters.png) | ![ISO 调整](docs/screenshots/controls.png) | ![JPG、RAW 与双格式](docs/screenshots/format.png) |

界面示例使用纯黑取景器，镜头和曝光参数为演示值。

## 安装

需要 Android 10 或更高版本、ARM64 处理器和支持 Camera2 RAW 输出的镜头。可用镜头取决于手机厂商向第三方应用开放的相机接口。建议预留 7 GB 可用空间，首次拍摄可能需要等待模型编译。覆盖安装需要签名一致。

## 拍摄

按下快门时记录手机方向，整组照片共用同一方向。JPG、DNG 通过 EXIF 标记旋转角度，拍摄界面保持竖屏。

- 焦距为 35 mm 等效值。点击取景画面对焦，选择快门、ISO、EV、色温或对焦后拖动滑杆调整。
- 在右上角选择普通或超分模式。无滤镜时可选 JPG、RAW 和 JPG+RAW。普通模式保存 Bayer DNG，超分保存无损压缩的 16 位线性 RGB DNG。
- 手动调焦时，取景器用红色标出清晰边缘。照片按拍摄顺序在后台处理，可以继续拍摄。结果保存在 `DCIM/Camera`。

## 六款滤镜

| 徕卡 | 柯达 | 富士 |
| --- | --- | --- |
| 徕卡 M9<br>徕卡 M10-R | 柯达 Gold 200<br>柯达 Ektar 100<br>柯达 Portra 400 | 富士 Pro 400H |

点按快门右侧的滤镜按钮，左右滑动并点「应用」。普通模式从单帧 RAW 显影，超分模式先合成多帧再显影。六款滤镜均只保存 JPG。切回「无」即可恢复之前的保存格式。

## 相册

点按快门左侧缩略图查看 Mira 拍摄的照片。左右滑动翻页，双指缩放，双击切换 1:1 与全图，放大后单指拖动。Mira DNG 放大后读取 16 位原图块，显示色调可能与内嵌预览不同。

RAW+JPG 分别显示。确认删除后只永久移除当前文件，另一份保留。

## 图像处理

Mira 按清晰度筛选并选择参考帧，通过 DIS 光流配准，将入选帧交给 JSR-Nano 重建。超分采用 EMA 274258 模型及 JCam 10.9 的 DIS、RAW 解码和重建库。C++ 负责配准调度、估噪和 DNG 封装，手机端无需 Python。

## 从源码构建

请按[构建指南](DEVELOPMENT.md)准备 JCam、JTL、Spektrafilm 和相机界面资源。仓库不包含拍摄样片、模型权重或手机系统相机安装包。

准备 JCam-10.9.apk，SHA-256 为 `358829913a734730267a09ca9ab3e43ea77af9912f99f831fae18b584f7e0beb`。导入脚本校验本地 APK、下载构建依赖并从 Smali 编译清晰度筛选模块。可选参数 --nezha-seed 包含特定小米固件的预编译缓存。默认在设备上生成。

产物位于 app/build/outputs/apk/release/app-release.apk。使用本机 Android 调试签名。不同签名无法直接覆盖安装。

## 来源与许可

Mira 客户端采用 GPL-3.0-only。光谱显影移植自 [Jiangtherapee-to-Leica](https://github.com/y-g-jiang/Jiangtherapee-To-Leica)，适用其[非商业许可与署名条件](LICENSES/JTL.md)。胶片显影使用 [Spektrafilm](https://github.com/thetechgeekko/Spektrafilm-android)。感谢姜尧耕及 JCam、Prism RAW 和各上游贡献者。Mira 在 JCam 10.1 的 N7 调度、推理、颜色与清晰度模块基础上适配了 10.9 的运行库，独立实现相机界面、队列、动态帧数和 DNG 封装。Yanhao Li 的 NEIF 估噪移植见 [noise.cpp](app/src/main/cpp/noise.cpp)，按 AGPL-3.0-or-later 授权，详见 [LICENSES](LICENSES)。

[JCam 10.1 基础源码](https://github.com/y-g-jiang/Jiangtherapee-Cam/tree/b3d54b79886fe2cd9e8fe4ca3d06f4130d372867) · [10.1 原生库构建说明](https://github.com/y-g-jiang/Jiangtherapee-Cam/blob/v10.1/BUILD.md) · [10.1 上游组件声明](https://github.com/y-g-jiang/Jiangtherapee-Cam/blob/v10.1/third_party/README.md)

构建从官方 APK 复用 N7 模型、内核和部分原生库。模型和第三方 SDK 保留各自的许可。OpenCV 4.10.0 精简库的链接步骤及输入校验值见 tools/link_opencv.py，许可见 app/src/main/assets/third-party/opencv。LiteRT 和高通 QNN 依赖版本见 tools/dependencies.json。
