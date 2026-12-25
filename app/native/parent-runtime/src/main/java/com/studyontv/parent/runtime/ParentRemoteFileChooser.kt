package com.studyontv.parent.runtime

import android.app.Activity
import android.app.Application
import android.app.Fragment
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.Toast
import com.studyontv.parent.host.ParentHostBridge
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

/**
 * 家长端远程控制 WebView 文件选择器桥接：
 * 通过临时无界面 Fragment 托管 `startActivityForResult`，无需修改旧宿主 `ParentHomeActivity` 即可热更生效；
 * 选文件期间同步清理 `outState` 里的 `android:fragments`，避免旧宿主在低内存被杀重建时因找不到热更类而崩溃。
 */
object ParentRemoteFileChooser {
    const val REQ_FILE_CHOOSER = 4301
    internal const val FRAGMENT_TAG = "sotv_remote_file_picker"
    private const val FRAGMENTS_STATE_KEY = "android:fragments"

    private val IMAGE_EXTS = setOf(".png", ".jpg", ".jpeg", ".webp", ".gif", ".bmp", ".heic", ".heif", ".svg")
    private val AUDIO_EXTS = setOf(".mp3", ".wav", ".m4a", ".aac", ".ogg", ".flac", ".opus")
    private val VIDEO_EXTS = setOf(".mp4", ".webm", ".mkv", ".mov", ".m4v")

    // 仅当全部 accept 条目属于同一媒体大类时才收窄 MIME；
    // 文档与 JSON 在国产 ROM 上常被标成 application/octet-stream，统一走通配 MIME 防止文件发灰无法选中。
    fun resolveFileChooserMimeType(acceptTypes: Array<String>?): String {
        val tokens = acceptTypes.orEmpty()
            .flatMap { it.split(',') }
            .map { it.trim().lowercase(Locale.US) }
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return "*/*"
        return when {
            tokens.all { it.startsWith("image/") || it in IMAGE_EXTS } -> "image/*"
            tokens.all { it.startsWith("audio/") || it in AUDIO_EXTS } -> "audio/*"
            tokens.all { it.startsWith("video/") || it in VIDEO_EXTS } -> "video/*"
            else -> "*/*"
        }
    }

    fun extractSelectedUris(resultCode: Int, data: Intent?): Array<Uri>? {
        if (resultCode != Activity.RESULT_OK || data == null) return null
        val uris = ArrayList<Uri>()
        val clip = data.clipData
        if (clip != null && clip.itemCount > 0) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { uris.add(it) }
            }
        }
        if (uris.isEmpty()) {
            data.data?.let { uris.add(it) }
        }
        return if (uris.isEmpty()) null else uris.toTypedArray()
    }

    internal fun buildCandidateIntents(fileChooserParams: WebChromeClient.FileChooserParams): List<Intent> {
        val allowMultiple = fileChooserParams.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
        val mimeType = resolveFileChooserMimeType(fileChooserParams.acceptTypes)
        val openDoc = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeType
            if (allowMultiple) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        val getContent = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeType
            if (allowMultiple) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        val fallback = try { fileChooserParams.createIntent() } catch (_: Exception) { null }
        return listOfNotNull(openDoc, getContent, fallback)
    }

    internal fun stripFragmentStateIfTarget(target: Activity, candidate: Activity, outState: Bundle) {
        if (candidate === target) {
            outState.remove(FRAGMENTS_STATE_KEY)
        }
    }
}

internal class ParentRemoteFilePickerSession(
    private val activity: Activity,
    private val bridge: ParentHostBridge
) {
    private val pendingCallback = AtomicReference<ValueCallback<Array<Uri>>?>(null)
    private val lifecycleGuard = AtomicReference<Application.ActivityLifecycleCallbacks?>(null)

    fun open(
        filePathCallback: ValueCallback<Array<Uri>>,
        fileChooserParams: WebChromeClient.FileChooserParams
    ): Boolean {
        if (activity.isFinishing || activity.isDestroyed) return false
        cancel()

        @Suppress("DEPRECATION")
        val fm = activity.fragmentManager
        val frag = ParentRemoteFilePickerFragment().apply {
            onResult = { code, data -> deliver(code, data) }
        }
        try {
            val tx = fm.beginTransaction()
            fm.findFragmentByTag(ParentRemoteFileChooser.FRAGMENT_TAG)?.let { tx.remove(it) }
            tx.add(frag, ParentRemoteFileChooser.FRAGMENT_TAG)
            tx.commitAllowingStateLoss()
            fm.executePendingTransactions()
        } catch (e: Exception) {
            frag.onResult = null
            bridge.log("warn", "RemoteFileChooser", "attach fragment failed: ${e.javaClass.simpleName}")
            showPickerUnavailableToast()
            return false
        }
        if (!frag.isAdded) {
            frag.onResult = null
            bridge.log("warn", "RemoteFileChooser", "fragment not attached after commit")
            cleanupHost()
            showPickerUnavailableToast()
            return false
        }

        val guard = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, outState: Bundle) {
                ParentRemoteFileChooser.stripFragmentStateIfTarget(activity, a, outState)
            }
            override fun onActivityDestroyed(a: Activity) {
                if (a === activity) cancel()
            }
        }
        lifecycleGuard.getAndSet(guard)?.let {
            try { activity.application?.unregisterActivityLifecycleCallbacks(it) } catch (_: Exception) { }
        }
        try { activity.application?.registerActivityLifecycleCallbacks(guard) } catch (_: Exception) { }

        pendingCallback.set(filePathCallback)

        val acceptRaw = fileChooserParams.acceptTypes.orEmpty().joinToString(",")
        val mimeType = ParentRemoteFileChooser.resolveFileChooserMimeType(fileChooserParams.acceptTypes)
        val allowMultiple = fileChooserParams.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
        val candidates = ParentRemoteFileChooser.buildCandidateIntents(fileChooserParams)
        for (candidate in candidates) {
            try {
                @Suppress("DEPRECATION")
                frag.startActivityForResult(candidate, ParentRemoteFileChooser.REQ_FILE_CHOOSER)
                bridge.log(
                    "info",
                    "RemoteFileChooser",
                    "launched action=${candidate.action} mime=$mimeType accept=$acceptRaw multi=$allowMultiple"
                )
                return true
            } catch (e: Exception) {
                bridge.log("warn", "RemoteFileChooser", "action=${candidate.action} failed: ${e.javaClass.simpleName}")
            }
        }

        // 返回 false 时由 WebView 自行结束本次选择，绝不重复回调 filePathCallback
        pendingCallback.set(null)
        cleanupHost()
        bridge.log("warn", "RemoteFileChooser", "no file picker available accept=$acceptRaw mime=$mimeType")
        showPickerUnavailableToast()
        return false
    }

    fun cancel() {
        val cb = pendingCallback.getAndSet(null)
        cleanupHost()
        if (cb != null) {
            try { cb.onReceiveValue(null) } catch (_: Exception) { }
        }
    }

    private fun deliver(resultCode: Int, data: Intent?) {
        val cb = pendingCallback.getAndSet(null)
        cleanupHost()
        if (cb == null) return
        val uris = ParentRemoteFileChooser.extractSelectedUris(resultCode, data)
        bridge.log(
            "info",
            "RemoteFileChooser",
            if (uris == null) "canceled resultCode=$resultCode" else "selected count=${uris.size}"
        )
        try { cb.onReceiveValue(uris) } catch (_: Exception) { }
    }

    private fun cleanupHost() {
        lifecycleGuard.getAndSet(null)?.let {
            try { activity.application?.unregisterActivityLifecycleCallbacks(it) } catch (_: Exception) { }
        }
        try {
            @Suppress("DEPRECATION")
            val fm = activity.fragmentManager
            val existing = fm.findFragmentByTag(ParentRemoteFileChooser.FRAGMENT_TAG)
            if (existing != null) {
                (existing as? ParentRemoteFilePickerFragment)?.onResult = null
                if (!activity.isDestroyed) {
                    fm.beginTransaction().remove(existing).commitAllowingStateLoss()
                }
            }
        } catch (_: Exception) { }
    }

    private fun showPickerUnavailableToast() {
        Toast.makeText(activity, "打不开文件选择器，请改用局域网或浏览器导入", Toast.LENGTH_LONG).show()
    }
}

@Suppress("DEPRECATION")
class ParentRemoteFilePickerFragment : Fragment() {
    @Transient
    internal var onResult: ((Int, Intent?) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null && onResult == null) {
            try {
                fragmentManager?.beginTransaction()?.remove(this)?.commitAllowingStateLoss()
            } catch (_: Exception) { }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != ParentRemoteFileChooser.REQ_FILE_CHOOSER) return
        val cb = onResult
        onResult = null
        cb?.invoke(resultCode, data)
    }

    override fun onDestroy() {
        onResult = null
        super.onDestroy()
    }
}
