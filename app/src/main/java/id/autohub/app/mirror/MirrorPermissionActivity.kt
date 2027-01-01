package id.autohub.app.mirror

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle

/** Layar transparan untuk meminta izin rekam layar (otomatis disetujui jika sudah diatur lewat pemasang). */
class MirrorPermissionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mpm = getSystemService(MediaProjectionManager::class.java)
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), 1)
    }

    @Deprecated("Activity API lama, cukup untuk layar sekali pakai")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (MirrorController.dibatalkan) {
            MirrorController.pendingUrl = null; MirrorController.pendingPackage = null
        } else if (resultCode == RESULT_OK && data != null) {
            startForegroundService(Intent(this, MirrorService::class.java)
                .putExtra(MirrorService.EXTRA_CODE, resultCode)
                .putExtra(MirrorService.EXTRA_DATA, data))
            MirrorController.pendingUrl?.let { url ->
                MirrorController.pendingUrl = null
                ChromeLauncher.open(this, url)
            }
            MirrorController.pendingPackage?.let { pkg ->
                MirrorController.pendingPackage = null
                packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        } else {
            MirrorController.canvas?.onMirrorChanged(false, "Izin mirroring ditolak di ponsel")
        }
        finish()
    }
}
