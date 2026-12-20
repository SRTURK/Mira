# Mira 2.6

Mira 是一款 Android 后置 RAW 相机。右上角可选择普通、超分或夜景。

| 模式 | 采集 | 输出 |
| --- | --- | --- |
| 普通 | 1 帧 | 原尺寸，Bayer RAW |
| 超分 | 自动 20～40 帧 | JSR-Nano，宽高各两倍，线性 RGB RAW |
| 夜景 | 固定 20 帧 | Night 601750，原尺寸，线性 RGB RAW |

[下载 Mira 2.6 APK](https://github.com/SRTURK/Mira/releases/download/v2.6/Mira-2.6.apk) · [SHA-256](https://github.com/SRTURK/Mira/releases/download/v2.6/SHA256SUMS.txt) · [版本说明](CHANGELOG.md) · [构建指南](DEVELOPMENT.md)

| 主界面 | 滤镜选择 | ISO 调整 | 格式选择 |
|:---:|:---:|:---:|:---:|
| ![主界面](docs/screenshots/camera.png) | ![徕卡 M9 滤镜](docs/screenshots/filters.png) | ![ISO 调整](docs/screenshots/controls.png) | ![JPG、RAW 与双格式](docs/screenshots/format.png) |

图为 2.3 界面示例，取景器已遮黑。

## 安装

需要 Android 10 或更高版本、ARM64 处理器和支持 Camera2 RAW 输出的镜头。可用镜头取决于手机厂商向第三方应用开放的相机接口。建议预留 7 GB 可用空间，首次拍摄可能需要等待模型编译。覆盖安装需要签名一致。

## 拍摄

按下快门时锁定这组照片的对焦、曝光和方向。夜景 JPG 直接按拍摄方向输出，RAW 保留传感器排列和方向标签。

- 点按取景器对焦，上下滑动调曝光，长按锁定对焦与曝光。双击快门速度、ISO、色温或对焦参数恢复自动。
- 无滤镜时可选 JPG、RAW 和 JPG+RAW。多帧 RAW 使用无损压缩的 16 位线性 RGB DNG。
- 左上角设置可开关九宫格、水平仪、直方图、溢出提示、对焦峰值、拍摄反馈、文件名滤镜后缀和多帧预热。
- 采集结束即可继续拍摄。后台按顺序处理，完成后写入 `DCIM/Camera`。可在设置中暂停队列、继续任务或清理处理缓存。

## 六款本地滤镜

| 徕卡 | 柯达 | 富士 |
| --- | --- | --- |
| 徕卡 M9<br>徕卡 M10-R | 柯达 Gold 200<br>柯达 Ektar 100<br>柯达 Portra 400 | 富士 Pro 400H |

点按快门右侧的滤镜按钮，左右滑动并点「应用」。普通模式从单帧 RAW 显影，超分和夜景先合成再显影。六款滤镜均只保存 JPG。切回「无」即可恢复之前的保存格式。

徕卡一瞬 M9 是独立的云端选项。可分享版默认隐藏它和小米账号入口。在「设置 → 云端 → 云端密钥」导入单行 UTF-8 文本文件后，返回相机即可登录小米账号。选择一瞬 M9 拍摄会将照片上传显影。移除密钥后两个入口再次隐藏。见[云端接入说明](docs/moment-cloud.md)。

## 相册

点按快门左侧缩略图查看 Mira 拍摄的照片。左右滑动翻页，双指缩放，双击切换 1:1 与全图，放大后单指拖动。Mira DNG 放大后读取 16 位原图块，显示色调可能与内嵌预览不同。

同一次拍摄的 JPG 和 RAW 合并成一页，点顶部切换。上滑查看参数，支持分享、从 RAW 重新显影和批量显影。新 JPG 单独保存，长按可对照底片。删除只作用于当前文件。

## 图像处理

Mira 按清晰度筛选并选择参考帧，通过 DIS 光流配准，将入选帧交给 JSR-Nano 重建。超分采用 EMA 274258 模型。夜景以第 10 帧为参考，20 帧全部参与配准。两条管线使用 [JCam 11.3 的本地运行库](docs/night-11.3.md)。C++ 负责配准调度、估噪和 DNG 封装，手机端无需 Python。

## 从源码构建

请按[构建指南](DEVELOPMENT.md)准备 JCam、JTL、Spektrafilm 和相机界面资源。仓库不包含拍摄样片、模型权重或手机系统相机安装包。

准备 JCam-11.3-Night601750.apk，SHA-256 为 `21af2d0e9b127c621ba55b81931ef544138d707f6920ed68c7877998fbe797cc`。导入脚本校验本地 APK、下载构建依赖并从 Smali 编译清晰度筛选模块。可选参数 --nezha-seed 包含特定小米固件的预编译缓存。默认在设备上生成。

产物位于 app/build/outputs/apk/release/app-release.apk。使用本机 Android 调试签名。不同签名无法直接覆盖安装。

## 来源与许可

Mira 客户端采用 GPL-3.0-only。光谱显影移植自 [Jiangtherapee-to-Leica](https://github.com/y-g-jiang/Jiangtherapee-To-Leica)，适用其[非商业许可与署名条件](LICENSES/JTL.md)。胶片显影使用 [Spektrafilm](https://github.com/thetechgeekko/Spektrafilm-android)。感谢姜尧耕及 JCam、Prism RAW 和各上游贡献者。Mira 在 JCam 10.1 的 N7 调度、推理、颜色与清晰度模块基础上适配了 11.3 的运行库，独立实现相机界面、队列、动态帧数和 DNG 封装。Yanhao Li 的 NEIF 估噪移植见 [noise.cpp](app/src/main/cpp/noise.cpp)，按 AGPL-3.0-or-later 授权，详见 [LICENSES](LICENSES)。

[JCam 10.1 基础源码](https://github.com/y-g-jiang/Jiangtherapee-Cam/tree/b3d54b79886fe2cd9e8fe4ca3d06f4130d372867) · [10.1 原生库构建说明](https://github.com/y-g-jiang/Jiangtherapee-Cam/blob/v10.1/BUILD.md) · [10.1 上游组件声明](https://github.com/y-g-jiang/Jiangtherapee-Cam/blob/v10.1/third_party/README.md)

构建从官方 APK 复用 N7 模型、内核和部分原生库。模型和第三方 SDK 保留各自的许可。OpenCV 4.10.0 精简库的链接步骤及输入校验值见 tools/link_opencv.py，许可见 app/src/main/assets/third-party/opencv。LiteRT 和高通 QNN 依赖版本见 tools/dependencies.json。
