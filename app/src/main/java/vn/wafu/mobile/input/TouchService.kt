package vn.wafu.mobile.input

import android.os.*
import android.view.*
import kotlin.system.exitProcess

class TouchService : ITouch.Stub() {
    private val manager by lazy {
        Class.forName("android.hardware.input.InputManagerGlobal").getMethod("getInstance").invoke(null)
    }
    private val inject by lazy {
        manager.javaClass.getMethod("injectInputEvent", InputEvent::class.java,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
    }
    private val death = IBinder.DeathRecipient { finish() }
    private var uid = -1
    private var token: IBinder? = null
    private var start = 0L
    private val state = TouchState()

    internal fun checkBackend() {
        check(android.os.Process.myUid() == 2000) { "Dịch vụ cần quyền shell" }
        inject
    }
    @Synchronized
    override fun begin(uid: Int, owner: IBinder) {
        finish()
        require(uid >= 10000)
        checkBackend()
        owner.linkToDeath(death, 0)
        token = owner
        this.uid = uid
    }
    private fun emit(action: Int, fingers: List<Finger>): Boolean {
        val masked = action and MotionEvent.ACTION_MASK
        val index = action ushr MotionEvent.ACTION_POINTER_INDEX_SHIFT
        val properties = fingers.map { finger -> MotionEvent.PointerProperties().apply {
            id = finger.id; toolType = MotionEvent.TOOL_TYPE_FINGER
        } }.toTypedArray()
        val coords = fingers.mapIndexed { i, finger -> MotionEvent.PointerCoords().apply {
            x = finger.x; y = finger.y; size = 1f
            pressure = if (masked == MotionEvent.ACTION_CANCEL || masked == MotionEvent.ACTION_UP ||
                (masked == MotionEvent.ACTION_POINTER_UP && i == index)) 0f else 1f
        } }.toTypedArray()
        val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, fingers.size,
            properties, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        return try { inject.invoke(manager, event, 1, uid) == true }
        catch (ex: ReflectiveOperationException) { throw IllegalStateException(ex.cause?.message ?: ex.toString()) }
        finally { event.recycle() }
    }
    @Synchronized
    override fun send(action: Int, x: Float, y: Float): Boolean {
        require(token?.isBinderAlive == true)
        val frame = state.prepare(action, x, y)
        if (state.fingers.isEmpty()) start = SystemClock.uptimeMillis()
        // If injection fails, cancel both the previous gesture and any uncertain new pointer.
        return try {
            val ok = emit(frame.action, frame.fingers)
            if (ok) {
                state.commit(frame)
                if (state.fingers.isEmpty()) start = 0L
            } else {
                val cancel = if (state.fingers.isNotEmpty()) state.fingers else frame.fingers
                runCatching { emit(MotionEvent.ACTION_CANCEL, cancel) }
                finish()
            }
            ok
        } catch (e: Exception) {
            val cancel = if (state.fingers.isNotEmpty()) state.fingers else frame.fingers
            runCatching { emit(MotionEvent.ACTION_CANCEL, cancel) }
            finish()
            throw e
        }
    }
    @Synchronized
    override fun finish() {
        if (state.fingers.isNotEmpty()) runCatching { emit(MotionEvent.ACTION_CANCEL, state.fingers) }
        state.clear(); start = 0L
        token?.let { runCatching { it.unlinkToDeath(death, 0) } }
        token = null; uid = -1
    }
    override fun destroy() { finish(); exitProcess(0) }
}
