package id.autohub.app.gecko

import android.content.Context
import android.util.Log
import android.widget.FrameLayout
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView

/** Mesin Firefox (GeckoView) sebagai alternatif WebView untuk situs ber-DRM seperti Netflix. */
object GeckoEngine {
    @Volatile private var runtime: GeckoRuntime? = null

    fun runtime(context: Context): GeckoRuntime = runtime ?: synchronized(this) {
        runtime ?: GeckoRuntime.create(context.applicationContext,
            GeckoRuntimeSettings.Builder()
                .consoleOutput(true)
                .javaScriptEnabled(true)
                .build()).also { runtime = it }
    }
}

class GeckoBrowser(context: Context, desktop: Boolean) : FrameLayout(context) {
    val view = GeckoView(context)
    val session: GeckoSession
    var canGoBack = false; private set
    var url: String? = null; private set
    var onUrl: ((String) -> Unit)? = null
    var onFullScreen: ((Boolean) -> Unit)? = null

    init {
        val settings = GeckoSessionSettings.Builder()
            .userAgentMode(if (desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .viewportMode(if (desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
            // Netflix menolak Firefox (M7702-1003). Mengaku Chrome Linux agar Netflix memakai jalur Widevine Chrome.
            .apply { if (desktop) userAgentOverride(CHROME_LINUX_UA) }
            .build()
        session = GeckoSession(settings)
        session.permissionDelegate = object : GeckoSession.PermissionDelegate {
            override fun onContentPermissionRequest(
                session: GeckoSession, perm: GeckoSession.PermissionDelegate.ContentPermission
            ): GeckoResult<Int>? {
                val allow = perm.permission == GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS ||
                        perm.permission == GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE ||
                        perm.permission == GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE
                Log.i("AutoHubGecko", "izin ${perm.permission} -> $allow")
                return GeckoResult.fromValue(
                    if (allow) GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                    else GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
            }
        }
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { this@GeckoBrowser.canGoBack = canGoBack }
            override fun onLocationChange(session: GeckoSession, url: String?,
                                          perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                                          hasUserGesture: Boolean) {
                this@GeckoBrowser.url = url
                if (url != null) onUrl?.invoke(url)
            }
        }
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) { onFullScreen?.invoke(fullScreen) }
            override fun onCrash(session: GeckoSession) {
                // Anti-crash: buka ulang sesi bila mesin Firefox mati
                try { session.open(GeckoEngine.runtime(context)); url?.let { session.loadUri(it) } } catch (_: Throwable) {}
            }
        }
        session.open(GeckoEngine.runtime(context))
        view.setSession(session)
        addView(view, LayoutParams(-1, -1))
    }

    fun load(url: String) = session.loadUri(url)

    companion object {
        const val CHROME_LINUX_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36"
    }
    fun goBack() = session.goBack()
    fun reload() = session.reload()
    fun setActive(active: Boolean) = try { session.setActive(active) } catch (_: Throwable) {}

    fun close() {
        try { view.releaseSession() } catch (_: Throwable) {}
        try { session.close() } catch (_: Throwable) {}
    }
}
