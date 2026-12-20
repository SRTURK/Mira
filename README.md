# Mira 2.7

Mira 是一款 Android 后置 RAW 相机。拍摄与显影均在设备上完成，无需联网和账号。右上角可选择普通、超分或夜景。

| 模式 | 采集 | 输出 |
| --- | --- | --- |
| 普通 | 1 帧 | 原尺寸，Bayer RAW |
| 超分 | 自动 20～40 帧 | JSR-Nano，宽高各两倍，线性 RGB RAW |
| 夜景 | 固定 20 帧 | Night 601750，原尺寸，线性 RGB RAW |

[下载 Mira 2.7 APK](https://github.com/SRTURK/Mira/releases/download/v2.7/Mira-2.7.apk) · [SHA-256](https://github.com/SRTURK/Mira/releases/download/v2.7/SHA256SUMS.txt) · [版本说明](CHANGELOG.md) · [构建指南](DEVELOPMENT.md)

| 主界面 | 滤镜选择 | 设置 | 相册调节 |
|:---:|:---:|:---:|:---:|
| ![超分与双格式取景](docs/screenshots/camera.png) | ![徕卡 M9 滤镜](docs/screenshots/filters.png) | ![拍摄与后台设置](docs/screenshots/settings.png) | ![RAW 显影调节](docs/screenshots/adjust.png) |

界面演示图来自 Andrew Parlette 的 [Schwabacher Landing Sunrise](https://commons.wikimedia.org/wiki/File:Schwabacher_Landing_Sunrise_-_Grand_Teton_National_Park_-_Flickr_-_aparlette.jpg)（[CC BY 2.0](https://creativecommons.org/licenses/by/2.0/)）。取景框按比例裁切，调节页显示全图。图片仅用于展示界面，非 Mira 实拍。

## 与 JCam 11.3 的简测

在同一台真我 RMX3800（Android 15）上使用后置主摄，固定机位，关闭滤镜。启动时间取三次强制停止后 `am start -W` 的 TotalTime 中位数。超分从发送快门指令计到应用报告保存完成，每种设置各拍一次，均输出约 5033 万像素的 JPG 和 DNG。

| 项目 | JCam 11.3 | Mira 2.7 |
| --- | ---: | ---: |
| APK 下载大小 | 572.2 MB | 237.8 MB |
| APK 加安装目录中的原生库 | 965.5 MB | 503.0 MB |
| 冷启动至首屏 | 151 ms | 161 ms |
| 20 帧超分双格式 | 18.66 秒 | 17.25 秒 |
| 20 帧成片 JPG / DNG | 7.3 / 152.4 MB | 7.2 / 188.3 MB |

**安装包缩小约 58%，APK 加原生库少占约 463 MB。** 按十进制 MB 统计，未计模型缓存、系统编译文件和用户照片。Mira 精简了推理组件，配准由 C++ 完成，模型无损压缩，无需随包携带 Python 运行环境。

本次 20 帧测试中，Mira 从拍摄到保存少用约 1.4 秒，但启动略慢，DNG 也较大。两次采集的曝光、预热状态不同，单次结果不代表普遍提速。JCam 自动测光约 ISO 106、1/24 秒，Mira 固定 ISO 100、快门约 1/23 秒。Mira 全自动在同一场景选择了 30 帧，耗时 26.2 秒。首屏时间不代表相机已就绪。

**操作上的变化**

- JCam 这次超分处理时提示可拍单帧普通 DNG。Mira 采集结束后可继续拍下一组超分，按顺序后台合成。队列容量受可用空间和内存限制。
- 右上角直接切换普通、超分、夜景和输出格式。只留 JPG 时，这次 20 帧样片可少存约 188.3 MB 的 DNG。
- 相册把同组 JPG 和 RAW 合为一页。一次选择多张 RAW 即可统一套用滤镜与调节参数，原片不变。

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

## 相册

点按快门左侧缩略图查看 Mira 拍摄的照片。左右滑动翻页，双指缩放，双击切换 1:1 与全图，放大后单指拖动。Mira DNG 放大后读取 16 位原图块，显示色调可能与内嵌预览不同。

同一次拍摄的 JPG 和 RAW 合并成一页，点顶部切换。上滑查看参数，支持分享、从 RAW 重新显影和批量显影。新 JPG 单独保存，长按可对照底片。删除只作用于当前文件。

点「显影」直接进入调节，默认显示原色。在底部切换滤镜会保留参数。按住滑杆右侧的对比按钮查看原色，松开回到当前效果。左上角可撤回、前进，右上角可重置当前项或全部调节。保存会生成原尺寸 JPG，保留 RAW。批量显影以第一张预览，整批应用同一组设置。

| 分组 | 调节项 |
| --- | --- |
| 影调 | 智能美化、曝光、亮度、对比度、光感、高光、阴影、白色色阶、黑色色阶 |
| 颜色 | 饱和度、自然饱和度、曲线、HSL、色调分离、色温、色调、褪色 |
| 细节 | 颗粒、锐化、降噪、晕影、色散、噪点 |

智能美化根据平均亮度自动调节影调、对比度和自然饱和度。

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
