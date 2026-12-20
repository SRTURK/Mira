package com.mira.capture

import android.accounts.Account
import android.accounts.AccountManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.CookieManager
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal class XiaomiMomentProvider(private val context: Context) : MomentProvider {
    private data class Credential(val cookie: String, val account: String, val source: String)

    override fun autoSubmitAllowed(model: String): Boolean =
        model == "M9"

    override fun develop(request: MomentRequest, destination: File, update: (Float, String) -> Unit) {
        require(request.model == "M9") { "不支持的云端型号" }
        val secret = MomentKey.read(context)
        val credential = selectCredential()
            ?: throw IOException("请先登录小米账号")
        Log.i("MiraMoment", "Cloud ${request.model} credential=${credential.source}")
        val api = XiaomiMomentApi(credential.cookie, credential.account, secret)
        val folder = destination.absoluteFile.parentFile ?: throw IOException("任务目录不可用")
        val state = CloudState(File(folder, "cloud-state.json"))

        runV1Stage(api, request.archive, destination, state, update, 0f, 1f)
        state.clear()
        update(1f, "接收完成")
    }

    private fun runV1Stage(
        api: XiaomiMomentApi,
        archive: File,
        output: File,
        state: CloudState,
        update: (Float, String) -> Unit,
        base: Float,
        span: Float,
    ) {
        fun progress(p: Float, label: String) = update(base + span * p, label)
        update(base + span * 0.03f, "上传一瞬底片")
        var taskId = state.get("m9.taskId")
        var requestId = state.get("m9.requestId")
        if (taskId == null) {
            if (requestId == null) {
                requestId = UUID.randomUUID().toString()
                state.put("m9.requestId", requestId)
            }
            val imgUrl = state.get("m9.imgUrl") ?: api.uploadV1(archive).also {
                state.put("m9.imgUrl", it)
            }
            progress(0.32f, "提交 M9 任务")
            taskId = try {
                api.createV1(imgUrl, requestId!!)
            } catch (e: Exception) {
                state.put("m9.requestId", null)
                state.put("m9.imgUrl", null)
                throw e
            }
            state.put("m9.taskId", taskId)
        }
        val resultUrl = try {
            api.awaitV1(taskId!!, requestId ?: "") { p, label -> progress(0.4f + 0.48f * p, label) }
        } catch (e: Exception) {
            state.put("m9.taskId", null)
            state.put("m9.requestId", null)
            state.put("m9.imgUrl", null)
            throw e
        }
        progress(0.92f, "接收 M9 成片")
        api.download(resultUrl, output)
        state.put("m9.taskId", null)
        state.put("m9.requestId", null)
        state.put("m9.imgUrl", null)
    }

    private fun selectCredential(): Credential? {
        val web = webCredential()
        val native = nativeCredential()
        val account = accountCredential(web?.account)
        Log.i("MiraMoment", "Credential web=${web != null} native=${native != null} account=${account != null}")
        return web ?: native ?: account
    }

    private fun nativeCredential(): Credential? {
        val file = File(context.filesDir, "moment-sts.txt")
        if (!file.isFile) return null
        val raw = try {
            file.readText().trim().replace("\n", " ").replace("\r", " ")
        } catch (_: Exception) {
            return null
        }
        if (raw.isEmpty() || !raw.contains("serviceToken=")) return null
        val uid = raw.split(';').map { it.trim() }
            .firstOrNull { it.startsWith("userId=") }
            ?.substringAfter("=")?.trim().orEmpty()
        if (uid.isEmpty()) return null
        return Credential(raw, uid, "native")
    }

    private fun webCredential(): Credential? {
        var raw = ""
        val latch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            try {
                val manager = CookieManager.getInstance()
                val account = manager.getCookie("https://account.xiaomi.com").orEmpty().trim()
                val api = manager.getCookie("https://api.miui.com").orEmpty().trim()
                raw = if (api.isBlank()) account else "$account; $api"
            } catch (_: Throwable) {
            } finally {
                latch.countDown()
            }
        }
        if (!latch.await(5, TimeUnit.SECONDS)) return null
        if (!raw.contains("passToken=") || !raw.contains("userId=")) return null
        val uid = raw.split(";").map { it.trim() }
            .firstOrNull { it.startsWith("userId=") }
            ?.substringAfter("=")?.trim().orEmpty()
        if (uid.isEmpty()) return null
        return Credential(
            raw.replace("\n", " ").replace("\r", " "),
            uid,
            "web",
        )
    }

    private fun accountCredential(preferredName: String? = null): Credential? = try {
        val manager = AccountManager.get(context)
        var found: Credential? = null
        val accounts = manager.getAccountsByType("com.xiaomi").toMutableList()
        if (!preferredName.isNullOrBlank() && accounts.none { it.name == preferredName }) {
            // Android 17 hides the account list from third-party apps, but a token for a
            // known account name may still be available through the account service.
            accounts.add(Account(preferredName, "com.xiaomi"))
        }
        Log.i("MiraMoment", "Xiaomi accounts=${accounts.size}")
        for (account in accounts) {
            val token = authToken(manager, account)
            if (!token.isNullOrBlank()) {
                found = Credential(
                    "userId=${account.name}; serviceToken=$token",
                    account.name,
                    "account",
                )
                break
            }
        }
        Log.i("MiraMoment", "Account token=${found != null}")
        found
    } catch (error: Throwable) {
        Log.i("MiraMoment", "Account credential unavailable: ${error.javaClass.simpleName}")
        null
    }

    private fun authToken(manager: AccountManager, account: Account): String? = try {
        val future = manager.getAuthToken(
            account, "hyperos_sec_common", null, false, null, Handler(Looper.getMainLooper())
        )
        future.result.getString(AccountManager.KEY_AUTHTOKEN)
    } catch (error: Throwable) {
        Log.i("MiraMoment", "Auth token failed: ${error.javaClass.simpleName}")
        null
    }

    private class CloudState(private val file: File) {
        private var json = load()

        private fun load(): JSONObject = try {
            if (file.isFile) JSONObject(file.readText()) else JSONObject()
        } catch (_: Exception) {
            JSONObject()
        }

        fun get(key: String): String? =
            if (json.has(key)) json.optString(key).takeIf { it.isNotBlank() } else null

        fun put(key: String, value: String?) {
            if (value == null) json.remove(key) else json.put(key, value)
            save()
        }

        fun clear() {
            json = JSONObject()
            file.delete()
        }

        private fun save() {
            try {
                val temp = File(file.parentFile, file.name + ".tmp")
                temp.writeText(json.toString())
                if (!temp.renameTo(file)) {
                    file.writeText(temp.readText())
                    temp.delete()
                }
            } catch (_: Exception) {
            }
        }
    }
}
