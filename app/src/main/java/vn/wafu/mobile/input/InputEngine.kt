package vn.wafu.mobile.input

import android.graphics.PointF
import android.os.Binder

/**
 * Touch injection through the Shizuku UserService ([TouchService], shell
 * uid 2000). Supports multi-touch DOWN/MOVE/UP with stable pointer IDs.
 * No AccessibilityService is involved anywhere.
 *
 * Injection is only possible while Shizuku is running, this app holds the
 * Shizuku permission, and the target uid accepts shell-injected events;
 * [send] returns false / throws instead of silently pretending success.
 */
class InputEngine(private val port: ITouch) {
    fun begin(uid: Int) = port.begin(uid, Binder())

    fun finish() = port.finish()

    private fun send(op: Int, pointerId: Int, x: Float, y: Float) {
        check(port.send(TouchWire.encode(op, pointerId), x, y)) {
            "Android từ chối chạm. Kiểm tra ứng dụng đích và vị trí nút nổi."
        }
    }

    /** Calibrated game buttons. W is the move-stick push: down on J, move to W. */
    fun sendKey(key: String, down: Boolean, points: Map<String, PointF>) {
        fun one(op: Int, k: String) {
            val p = points.getValue(k)
            val id = when (k) {
                "A" -> 0; "D" -> 1; "E" -> 2; "Q" -> 3; "J", "W" -> 4
                else -> if (k.matches(Regex("T[0-9]"))) 0 else error("Nút không hợp lệ")
            }
            send(op, id, p.x, p.y)
        }
        if (key == "W" && down) {
            one(0, "J")
            one(2, "W")
        } else one(if (down) 0 else 1, key)
    }

    /** Recorded raw touch, normalized 0..1 coordinates scaled to pixels. */
    fun sendRaw(op: Int, pointerId: Int, nx: Float, ny: Float, width: Int, height: Int) {
        require(width > 1 && height > 1) { "Chưa biết kích thước màn hình để phát bản ghi" }
        send(op, pointerId, nx * (width - 1), ny * (height - 1))
    }
}
