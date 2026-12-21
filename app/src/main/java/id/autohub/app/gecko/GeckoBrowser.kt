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

    init {
        val settings = GeckoSessionSettings.Builder()
            .userAgentMode(if (desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .viewportMode(if (desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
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
        session.open(GeckoEngine.runtime(context))
        view.setSession(session)
        addView(view, LayoutParams(-1, -1))
    }

    fun load(url: String) = session.loadUri(url)

    fun close() {
        try { view.releaseSession() } catch (_: Throwable) {}
        try { session.close() } catch (_: Throwable) {}
    }
}
