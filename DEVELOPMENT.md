# Mira 2.6 本地构建

## 一瞬测试版

新增徕卡一瞬 M9。处理完成后自动提交到云端并下载成片，详情见[云端接入文档](docs/moment-cloud.md)。

## 使用

右上角切换普通、超分、夜景以及保存格式。普通采集一张 Bayer DNG，超分通过 JSR-Nano 采集 20～40 帧，夜景通过 Night 601750 采集 20 帧。无滤镜时可选 JPG、RAW、JPG+RAW。选择其他滤镜只保存显影后的 JPG，切回“无”恢复原格式。快门只在采集期间锁定。

底部点按参数展开刻度尺，左右拖动或点按刻度调整。手动调节 F 时，红色轮廓标出高频边缘。峰值仅绘制在取景器中，点 A 恢复自动对焦后消失。左侧箭头复位。使用右下角的滤镜卡片选择风格，点“应用”确认。卡片为示意图。自动白平衡显示根据相机增益估计的色温。

后台将一次拍摄保存在一个独立任务目录中，包含镜头、方向、输出格式、滤镜、原片和小图。队列按拍摄顺序处理，完成时写入 DCIM/Camera。相册可以滑动查看队列，处理中的图片不能删除。双击完成的照片查看原尺寸细节。

## 本地构建

使用 Android SDK 36、NDK 27.2.12479018、JDK 17 和 Python 3.11 或更新版本。另需 PowerShell 7、Git for Windows、Node.js、CMake 3.31 和 Ninja。将 NDK 路径设置为 ANDROID_NDK_HOME，确保 cmake 和 ninja 在 PATH 中。在 Mira 目录下运行以下命令。将相机资源包放到 .inputs/MiuiCamera.apk，将 tools/link_opencv.py 列出的六个静态库放到 .inputs/cvstatic。

```powershell
python tools/import_engine.py ../JCam-11.3-Night601750.apk
python tools/import_camera_ui.py .inputs/MiuiCamera.apk
# 将离线依赖包放在 .inputs/MomentBridge/dist/MomentBridge-Android.apk
python tools/import_moment.py .inputs/MomentBridge
git clone https://github.com/y-g-jiang/Jiangtherapee-To-Leica.git .inputs/jtl
git -C .inputs/jtl checkout 1f1541dd6b8abda0b05c9e96d9f05bc06cb866f7
# 将 JTL 1.3.4 Windows 便携包放在 .inputs/pc134.zip
tar -xf .inputs/pc134.zip -C .inputs/jtl --strip-components=2 JTL-1.3.4/_internal/assets/bayer.onnx JTL-1.3.4/_internal/assets/vivid/tile.onnx
pwsh -File tools/prepare_spectral.ps1 .inputs/jtl
python tools/film.py
pwsh -File tools/build_vivid.ps1 -CvStatic .inputs/cvstatic
.\gradlew.bat -Pshareable=true testDebugUnitTest assembleRelease lintRelease
python tools/verify_engine.py ../JCam-11.3-Night601750.apk
```

使用 `-Pshareable=true` 构建会排除私有云端配置，校验脚本会检查这一点。多帧移植与回归方法见[夜景与超分](docs/night-11.3.md)。

相机资源导入脚本适配此次测试机的 MiuiCamera.apk，其他版本的资源名可能不同。构建只提取 Oxanium 字体与卡片图片。原始相机 APK、模型和测试样片不提交到仓库。

## 显影实现

- 四款胶片的单帧通过 libprism 直接从 Bayer 原片插值得到线性 RGB，避免 AMaZE 的 OpenMP 路径与超分任务连续切换时出现的原生线程崩溃。
- 超分输出临时 Linear DNG。显影读取同一份未压缩 16 位 RGB 光栅，复用 JSR-Nano 色彩标定、镜头增益和曝光数据，避免重复解压。
- M9 和 M10-R 使用 JTL 1.3.4 默认 CPU 光谱显影。单帧使用单位增益 BayerNet，N7 使用线性像素。两者使用固定色彩矩阵、光谱高光重建、色度降噪、四相位控制、边缘感知采样及分块渲染。按桌面版默认关闭颗粒，导出 4:4:4、质量 100 的 sRGB JPEG，保留 Mira EXIF。模型目录 vivid 保留上游命名。
- build_vivid.ps1 使用与 tools/link_opencv.py 相同的六个 OpenCV 4.10.0 ARM64 静态库。加 -Compare 会在 .inputs/vivid-compare 生成可输出各阶段数据的工具，请只在独立测试目录运行。正式版不输出这些数据。
- 四个胶片配置由 Spektrafilm Android e70771cf99e61481feb471d5c4ac827a488c73f6 处理。源码修改由 tools/film.py 生成，包括原版颗粒采样和分带进度。配置及模型来自 JCam 11.3。详见 APK 内 assets/third-party-notices.txt。
- 徕卡 M9 与 M10-R 使用 [Jiangtherapee-to-Leica 1.3.4](https://github.com/y-g-jiang/Jiangtherapee-To-Leica/tree/1f1541dd6b8abda0b05c9e96d9f05bc06cb866f7) 的 81 波段光谱重建数据。M9 使用 KAF-18500 典型响应，M10-R 使用估计响应。两者从未做拍摄白平衡的固定 D65 基底计算目标相机信号和白平衡，JTL 仅提供局部曝光残差。在长边最多 1600 像素的底图上测光，曝光试算后用可见预览复核，成片从全图分层取样估算全局明暗曲线。
- M10-R 的 C++ 测光封装通过 ARM64 Unicorn 2.1.4 在私有内存中运行固定 CA9 计算，未重写固件内部算法。构建时核验数据摘要。授权与来源见 APK 内 jtl-license.md、Spectral-components.txt、Unicorn-COPYING.txt。分发前请核对各组件授权。
- 手机端不依赖 Python。SDK 工具只用于准备资源和构建。
