package vn.wafu.mobile.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import rikka.shizuku.Shizuku
import vn.wafu.mobile.input.ITouch
import vn.wafu.mobile.input.TouchService

/**
 * Owns the Shizuku connection: permission, UserService binding, loss
 * detection. Losing Shizuku never touches saved configuration; it only
 * stops the running macro (via [onLost]) and reports how to reconnect.
 */
class ShizukuManager(
    private val context: Context,
    private val ui: Handler,
    private val onLost: () -> Unit,
) {
    @Volatile var port: ITouch? = null
        private set
    var status: String = "Đang tìm Shizuku…"
        private set
    var listener: (() -> Unit)? = null
    private var binding = false

    private fun message(s: String) {
        status = s
        listener?.invoke()
    }

    private fun lost(s: String) {
        port = null
        binding = false
        onLost()
        message(s)
    }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName, b: IBinder) {
            ui.post {
                port = ITouch.Stub.asInterface(b)
                binding = false
                runCatching {
                    b.linkToDeath(
                        { ui.post { if (port?.asBinder() === b) lost("Mất dịch vụ cảm ứng. Mở Shizuku rồi chạm Kết nối Shizuku.") } },
                        0,
                    )
                }
                message("Shizuku đã kết nối")
            }
        }

        override fun onServiceDisconnected(n: ComponentName) {
            ui.post { lost("Mất dịch vụ cảm ứng. Mở Shizuku rồi chạm Kết nối Shizuku.") }
        }
    }

    fun start() {
        Shizuku.addBinderReceivedListenerSticky { ui.post { connect(false) } }
        Shizuku.addBinderDeadListener { ui.post { lost("Shizuku đã dừng. Khởi chạy lại Shizuku (Wireless Debugging) rồi chạm Kết nối Shizuku.") } }
        Shizuku.addRequestPermissionResultListener { _, r ->
            ui.post {
                if (r == PackageManager.PERMISSION_GRANTED) connect(false)
                else lost("Chưa cấp quyền Shizuku")
            }
        }
        ui.postDelayed({ if (!Shizuku.pingBinder()) lost("Chưa thấy Shizuku. Khởi chạy Shizuku rồi chạm Kết nối Shizuku.") }, 1500)
    }

    val connected: Boolean get() = port != null

    fun connect(ask: Boolean) {
        try {
            if (!Shizuku.pingBinder()) {
                lost("Hãy khởi chạy Shizuku (nút Wireless Debugging để mở cài đặt gỡ lỗi không dây)")
                return
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                message("Chưa cấp quyền Shizuku")
                if (ask) Shizuku.requestPermission(15)
                return
            }
            if (binding || port != null) return
            binding = true
            message("Đang mở dịch vụ cảm ứng…")
            Shizuku.bindUserService(
                Shizuku.UserServiceArgs(ComponentName(context, TouchService::class.java))
                    .processNameSuffix("touch")
                    .daemon(false)
                    .version(3),
                conn,
            )
            ui.postDelayed(
                {
                    if (binding && port == null) {
                        binding = false
                        message("Hết thời gian kết nối. Chạm Kết nối Shizuku để thử lại.")
                    }
                },
                12000,
            )
        } catch (e: Exception) {
            lost(e.message ?: e.toString())
        }
    }
}
