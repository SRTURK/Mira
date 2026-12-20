# 徕卡一瞬云端接入

## 可分享版

在「设置 → 云端 → 云端密钥」选择已获授权的密钥文件。使用 UTF-8 纯文本，限 4 KiB，单行且不含内部空白。允许 BOM 和末尾换行。导入仅检查格式，云端是否接受要等到实际使用。

应用使用 Android Keystore 生成的密钥加密保存导入值。选中的源文件仍归用户管理。重新导入可替换密钥，移除后隐藏一瞬 M9 和账号入口。移除密钥不会退出小米账号或删除相册照片。内置配置的本地版没有导入选项。

## 处理流程

徕卡一瞬 M9 使用 MOMENT_M9。原有的 Look.M9 仍使用本地 JTL 引擎。普通和超分均锁定最终输出为 JPG。

在取景器左上角打开小米账号页。网页使用系统 WebView 保存站点会话，可在小米网站退出。当前构建注册了小米云端适配器；拍摄任务完成本地封装后会自动提交并下载成片。未登录或云端服务令牌不可用时，任务保留为“一瞬处理失败”，不再有手工提交或重试按钮。

## 本地封装

普通模式取单帧 DNG，超分模式取 JSR-Nano 的线性 DNG。MomentBundle.prepare 把底片交给 MomentBridge Android 的 Pipeline.convert，使用原版解码、画布转换、马赛克、封面及一瞬附件写入逻辑。产物是原始 IMG 文件名的 JPG 容器。封装过程会按 MomentBridge 的默认画幅、分辨率和中心裁切规则处理。中间 JPG 不是显影成片，不会直接发布到相册。

MomentRequest.archive 指向该 JPG，提交时保留文件名和完整字节，不要重编码、编辑 EXIF 或改名。request.id 用于去重。request.model 为 M9。

旧 2.4 ZIP 仅作为历史任务的迁移输入。应用抽取其中的 DNG 重新封装，保留旧底片直至任务保存成功或用户删除。新任务不写 ZIP。清除应用数据或卸载将移除未完成的任务。

## 构建准备

运行 python tools/import_moment.py 并传入本地 MomentBridge 项目目录，导入同版本 Android APK 中的 libmbraw.so 和两份离线资源。只使用离线封装模块。

## 接入步骤

1. 应用已为小米网页登录声明联网权限。在 com.mira.capture 包内实现 MomentProvider，使用获得授权的 HTTPS 服务与用户登录令牌。不要在 APK 内嵌服务密钥。登录和授权应在前台完成。
2. 在 MiraApp.onCreate 中，先由 MomentKey.init 按配置决定是否注册 MomentCloud.provider，再调用 JobStore.init。当前适配器对 M9 返回允许自动提交；拍摄入队后由处理服务直接封装、提交并下载，相册不再显示“提交云端/重试”按钮。应用启动时会把遗留的“已封装”任务重新加入自动处理队列。失败的云端任务保留在队列中，可在相册删除。
3. 在适配器中按服务协议上传、创建任务、查询结果和下载。下面的 Client 为需要自行实现的接口示例，方法名不代表任何现有服务端 API。

```kotlin
internal class AuthorizedProvider(private val client: Client) : MomentProvider {
    override fun develop(request: MomentRequest, destination: File,
                         update: (Float, String) -> Unit) {
        update(0f, "上传底片")
        val task = client.submitOrResume(request.id, request.model, request.archive)
        update(.4f, "云端显影")
        val result = client.awaitResult(task)
        update(.85f, "接收成片")
        destination.outputStream().use { client.downloadJpeg(result, it) }
        update(1f, "接收完成")
    }
}
```

4. 在服务端按账号和 request.id 做幂等处理，重复请求返回同一个任务。客户端需要持久化任务号或支持按 request.id 找回任务。仅允许受信任的下载域名。流式上传和下载，限制 JPEG 为 128 MiB、2 亿像素以内。设置连接和读取超时，轮询需退避且有截止时间。失败时抛异常，日志中不写令牌、照片、私有链接或本机路径。
5. MomentPipeline.run 在后台串行执行，回调进度范围为 0 到 1。适配器只写 destination 并关闭输出流。Mira 检查 JPEG 格式、尺寸和缩略解码，再通过 PhotoSink 保存到 DCIM/Camera。上传失败保留任务，保存失败重用已接收文件。

## 当前适配器

`XiaomiMomentProvider` 在 `MomentKey.init` 确认配置可用后注册，`autoSubmitAllowed` 对 M9 返回 true；拍摄任务在后台处理后自动提交和下载，相册的手动提交按钮已移除。`XiaomiMomentApi` 实现了上传、创建任务、退避轮询和受白名单约束的成片下载。公开构建只导入离线资源，用户在设备端自行配置。任务号、requestId 和已上传地址写入任务目录的 `cloud-state.json`，进程重启后可以继续轮询同一个任务。

M9 使用原有的云端处理流程。

实测 M9 任务得到 8192×6144 的 JPEG。

## 验收

测试 M9 的单帧与超分，确认任务型号、JPG 原文件名与完整性。验证断网、令牌过期、任务重启、无效 JPEG、保存失败和重复提交。检查后续普通任务不受等待项阻塞，成功后相册仅保留一份正确方向的 JPG。
