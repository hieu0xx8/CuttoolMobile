package vn.wafu.mobile.input

/** Wire protocol: low byte logical DOWN/UP/MOVE; next byte stable pointer ID.
 * Android pointer indices are calculated from current insertion order, not IDs. */
internal object TouchWire {
    fun encode(op: Int, id: Int): Int {
        require(op in 0..2 && id in 0..9)
        return op or (id shl 8)
    }
    fun decode(code: Int): Pair<Int, Int> {
        require(code in 0..0x902)
        val op = code and 255
        val id = code ushr 8
        require(op in 0..2 && id in 0..9)
        return op to id
    }
}
internal data class Finger(val id: Int, val x: Float, val y: Float)
internal data class TouchFrame(val action: Int, val fingers: List<Finger>, val remaining: List<Finger>)
internal class TouchState {
    var fingers: List<Finger> = emptyList()
        private set
    fun prepare(code: Int, x: Float, y: Float): TouchFrame {
        require(x.isFinite() && y.isFinite() && x >= 0 && y >= 0)
        val (op, id) = TouchWire.decode(code)
        val index = fingers.indexOfFirst { it.id == id }
        val finger = Finger(id, x, y)
        return when (op) {
            0 -> {
                require(index == -1 && fingers.size < 10) { "Điểm chạm đã giữ hoặc quá giới hạn" }
                val next = fingers + finger
                TouchFrame(if (fingers.isEmpty()) 0 else 5 or (fingers.size shl 8), next, next)
            }
            1 -> {
                require(index >= 0) { "Nhả điểm chạm chưa giữ" }
                val next = fingers.toMutableList().apply { this[index] = finger }
                TouchFrame(if (next.size == 1) 1 else 6 or (index shl 8), next, next.filterNot { it.id == id })
            }
            else -> {
                require(index >= 0) { "Di chuyển điểm chạm chưa giữ" }
                val next = fingers.toMutableList().apply { this[index] = finger }
                TouchFrame(2, next, next)
            }
        }
    }
    fun commit(frame: TouchFrame) { fingers = frame.remaining.toList() }
    fun clear() { fingers = emptyList() }
}
