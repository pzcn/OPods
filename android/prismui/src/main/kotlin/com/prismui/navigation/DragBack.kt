package com.prismui.navigation

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.pointer.util.VelocityTracker
import com.prismui.animation.AnimationController
import com.prismui.animation.AnimationStatus
import com.prismui.animation.ArrivingSimulation
import com.prismui.animation.SpringDescription
import com.prismui.animation.SpringSimulation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** iOS 27's interactive pop, as measured on the simulator (drag_back.dart). */
internal val followSpring = SpringDescription.withDurationAndBounce(80, bounce = 0.15)
private val releaseSpring = SpringDescription.withDurationAndBounce(300, bounce = 0.15)
private const val POP_REACH = 0.4665
private const val POP_LEAD = 0.35
private const val FLICK_SPEED = 1.5
private const val FLICK_RAMP_START = 1.0
private const val FLICK_BOOST = 4.25
private const val TOUCH_SLOP = 30f
private const val RUBBER_STIFFNESS = 0.55
private const val RUBBER_REACH = 0.5
private const val DRAG_EDGE = 1e-6

/** A zoom's dismiss locks to an axis within about 22° of it, and never sets off upward. */
private const val LOCK_SLOPE = 0.4f

enum class DragAxis { Horizontal, Vertical }

/** Trails a target on springs, on a frame loop that keeps running while it moves. */
internal class DragFollower(private val route: Route<*>, private val onChanged: () -> Unit) {
    var value = Offset.Zero
    var velocity = Offset.Zero
    private var x: SpringSimulation? = null
    private var y: SpringSimulation? = null
    private var now = 0.0
    private var setOff = 0.0
    private var arrival: Float? = null
    private var rest: CompletableDeferred<Unit>? = null
    private var job: Job? = null
    val isMoving get() = job?.isActive == true

    fun reset() { stop(); value = Offset.Zero; velocity = Offset.Zero }

    fun moveTo(target: Offset, spring: SpringDescription, velocity: Offset? = null, endsOnArrival: Boolean = false): CompletableDeferred<Unit> {
        val from = velocity ?: this.velocity
        arrival = if (endsOnArrival && target.x != value.x) target.x else null
        x = SpringSimulation(spring, value.x.toDouble(), target.x.toDouble(), from.x.toDouble(), snapToEnd = true)
        y = SpringSimulation(spring, value.y.toDouble(), target.y.toDouble(), from.y.toDouble(), snapToEnd = true)
        if (isMoving) {
            setOff = now
        } else {
            now = 0.0
            // Flutter's ticker starts a frame back.
            setOff = -1.0 / 60
            job = route.navigator.scope.launch {
                var origin = -1L
                while (true) {
                    val done = withFrameNanos { t ->
                        if (origin < 0) origin = t
                        tick((t - origin) / 1e9)
                    }
                    if (done) break
                }
            }
        }
        return rest ?: CompletableDeferred<Unit>().also { rest = it }
    }

    fun stop() { job?.cancel(); job = null; x = null; y = null; settle() }

    private fun settle() { val r = rest; rest = null; r?.complete(Unit) }

    private fun tick(elapsed: Double): Boolean {
        now = elapsed
        val xs = x ?: return true
        val ys = y ?: return true
        val time = elapsed - setOff
        val from = value.x
        value = Offset(xs.x(time).toFloat(), ys.x(time).toFloat())
        velocity = Offset(xs.dx(time).toFloat(), ys.dx(time).toFloat())
        val a = arrival
        val arrived = a != null && (value.x - a) * (from - a) <= 0
        if (arrived) value = Offset(a, value.y)
        if (arrived || (xs.isDone(time) && ys.isDone(time))) {
            velocity = Offset.Zero
            job = null
            onChanged()
            settle()
            return true
        }
        onChanged()
        return false
    }
}

/**
 * DragBackRouteMixin: a press anywhere on the route drags it toward the
 * reading end to pop. A horizontal scroller, slider or text field under the
 * pointer consumes first and keeps the drag. Routes refine it through the
 * open hooks, as a zoom does for its dismiss.
 */
abstract class DragBackRoute<T> : Route<T>() {
    var isDragBackActive by mutableStateOf(false)
        private set

    /** Whether the finger is still down on a drag back. */
    var isDragBackHeld = false
        private set

    private var popRequested = false

    // A route removed or replaced is no longer active either, but must not be driven out.
    private val isPopped: Boolean
        get() = !isActive && (popRequested || (controller.status != AnimationStatus.Forward && controller.status != AnimationStatus.Completed))

    var dragBackOrigin = Offset.Zero
        private set
    var dragBackExtent = Size.Zero
        private set
    var dragBackAxis = DragAxis.Horizontal
        private set
    private var dragBackTranslation = Offset.Zero
    private var follower: DragFollower? = null

    /** How far the page has been pulled past rest, as a share of the width. */
    var dragBackOverdrag by mutableDoubleStateOf(0.0)
        internal set

    val dragBackFollowVelocity: Offset get() = follower?.velocity ?: Offset.Zero

    /** Whether a drag down dismisses too, locking to the axis it sets off on. */
    open val dragBackDownward: Boolean get() = false

    /** The slop, in dp, past which a drag sets off. */
    open val dragBackSlop: Float get() = TOUCH_SLOP

    internal open val canDragBack: Boolean
        get() = isCurrent && popGestureEnabled && secondaryAnimation.status == AnimationStatus.Dismissed &&
            !navigator.userGestureInProgress

    open fun dragBackTargetOf(translation: Offset): Offset {
        val width = dragBackExtent.width
        val reach = (RUBBER_REACH * width).toFloat()
        val dx = translation.x
        return Offset(
            if (dx >= 0) min(dx, width) else (-(1 - 1 / (RUBBER_STIFFNESS * -dx / reach + 1)) * reach).toFloat(),
            0f,
        )
    }

    open fun dragBackFollowSpring(first: Boolean): SpringDescription = followSpring

    open fun didFollowDragBack(followed: Offset) {
        if (dragBackExtent.width == 0f) return
        val value = 1 - followed.x / dragBackExtent.width
        val held = value.toDouble().coerceIn(DRAG_EDGE, 1 - DRAG_EDGE)
        controller.value = held
        dragBackOverdrag = max(0.0, value - held)
    }

    open fun dragBackPops(translation: Offset, velocity: Offset): Boolean =
        translation.x + POP_LEAD * velocity.x >= POP_REACH * dragBackExtent.width

    /** Completes once the route rests after the release, or is null if it does. */
    open fun settleDragBack(pops: Boolean, velocity: Offset): CompletableDeferred<Unit>? {
        val width = dragBackExtent.width
        val speed = releaseSpeedOf(if (width == 0f) 0.0 else (velocity.x / width).toDouble())
        val target = if (pops) 0.0 else 1.0
        if (pops && isCurrent) navigator.pop()
        val goesPastRest = !pops || dragBackOverdrag > 0
        if (goesPastRest) {
            controller.stop()
            val done = CompletableDeferred<Unit>()
            follower!!.moveTo(Offset(((1 - target) * width).toFloat(), 0f), releaseSpring, Offset((speed * width).toFloat(), 0f), endsOnArrival = pops)
                .invokeOnCompletion {
                    if (follower != null && (pops || !isPopped)) controller.value = target
                    done.complete(Unit)
                }
            return done
        }
        // Flutter's pop has set the controller reversing; the release spring takes it from there.
        controller.animateBackWith(ArrivingSimulation(SpringSimulation(releaseSpring, controller.value, target, -speed), target))
        return whenStopped(controller)
    }

    private fun releaseSpeedOf(speed: Double): Double {
        val boost = ((speed - FLICK_RAMP_START) / (FLICK_SPEED - FLICK_RAMP_START)).coerceIn(0.0, 1.0)
        return speed * (1 + (FLICK_BOOST - 1) * boost)
    }

    fun followDragBackTo(target: Offset, spring: SpringDescription): CompletableDeferred<Unit>? = follower?.moveTo(target, spring)

    /** Completes in the frame [controller] stops in, or is null if it has. */
    fun whenStopped(controller: AnimationController): CompletableDeferred<Unit>? {
        if (!controller.isAnimating) return null
        val stopped = CompletableDeferred<Unit>()
        lateinit var listener: (AnimationStatus) -> Unit
        listener = { s -> if (!s.isAnimating) { controller.removeStatusListener(listener); stopped.complete(Unit) } }
        controller.addStatusListener(listener)
        return stopped
    }

    open fun didStartDragBack() {}

    /** Called once the route has settled after a drag back, popped or not. */
    open fun didEndDragBack() {}

    private fun startDragBack(origin: Offset, extent: Size, axis: DragAxis) {
        isDragBackActive = true
        isDragBackHeld = true
        dragBackOrigin = origin
        dragBackExtent = extent
        dragBackAxis = axis
        dragBackTranslation = Offset.Zero
        val f = follower ?: DragFollower(this) { follower?.let { didFollowDragBack(it.value) } }.also { follower = it }
        f.reset()
        didStartDragBack()
        navigator.didStartUserGesture()
    }

    private fun updateDragBack(delta: Offset) {
        val f = follower ?: return
        val first = dragBackTranslation == Offset.Zero && !f.isMoving
        dragBackTranslation += delta
        f.moveTo(dragBackTargetOf(dragBackTranslation), dragBackFollowSpring(first))
    }

    protected fun onDragBackPop() {
        popRequested = true
        if (isDragBackActive && !isDragBackHeld) {
            follower?.stop()
        }
    }

    override fun didPop(result: T?): Boolean {
        val popped = super.didPop(result)
        if (popped) onDragBackPop()
        return popped
    }

    private fun endDragBack(velocity: Offset) {
        isDragBackHeld = false
        follower?.stop()
        val pops = if (isCurrent) dragBackPops(dragBackTranslation, velocity) else isPopped
        val settled = settleDragBack(pops, velocity)
        // A route that has left, popped or replaced, no longer stands between
        // pointers and the page; one that springs back still does.
        val left = !isActive
        if (left) navigator.didStopUserGesture()
        fun finish() {
            val f = follower
            if (!left && f != null && isPopped) {
                endDragBack(f.velocity)
                return
            }
            finishDragBack()
            if (!left) navigator.didStopUserGesture()
        }
        if (settled == null) finish() else settled.invokeOnCompletion { finish() }
    }

    private fun finishDragBack() {
        if (!isDragBackActive) return
        isDragBackActive = false
        dragBackOverdrag = 0.0
        didEndDragBack()
    }

    override fun dispose() {
        follower?.stop()
        follower = null
        super.dispose()
    }

    /**
     * The detector over the route's page (dp throughout): a drag toward the
     * reading end past the slop, or with [dragBackDownward] one down too.
     */
    fun dragBackModifier(rtl: Boolean): Modifier = Modifier.pointerInput(rtl, dragBackDownward) {
        val towardEnd = if (rtl) -1f else 1f
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!canDragBack) return@awaitEachGesture
            val slop = dragBackSlop * density
            var total = Offset.Zero
            var axis: DragAxis? = null
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            fun logical(o: Offset) = Offset(o.x / density * towardEnd, o.y / density)
            while (true) {
                val ev = awaitPointerEvent(if (axis != null) PointerEventPass.Initial else PointerEventPass.Main)
                val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                tracker.addPosition(c.uptimeMillis, c.position)
                if (!c.pressed) {
                    if (axis != null) {
                        c.consume()
                        val v = tracker.calculateVelocity()
                        // Flutter drops a fling under 50 and caps one at 8000 logical px/s.
                        // A horizontal drag's recognizer reports its own axis only.
                        var vel = logical(if (dragBackDownward) Offset(v.x, v.y) else Offset(v.x, 0f))
                        if (vel.getDistance() < 50f) vel = Offset.Zero
                        val speed = vel.getDistance()
                        if (speed > 8000f) vel *= 8000f / speed
                        endDragBack(vel)
                    }
                    return@awaitEachGesture
                }
                if (axis == null) {
                    if (c.isConsumed) return@awaitEachGesture
                    total += c.positionChange()
                    if (!dragBackDownward) {
                        if (total.x * towardEnd > slop) axis = DragAxis.Horizontal
                        else if (abs(total.y) > slop && abs(total.y) > abs(total.x)) return@awaitEachGesture
                    } else if (total.getDistance() > slop) {
                        val along = total.x * towardEnd
                        axis = when {
                            total.y < 0 -> null
                            along > 0 && total.y <= along * LOCK_SLOPE -> DragAxis.Horizontal
                            total.y > 0 && abs(total.x) <= total.y * LOCK_SLOPE -> DragAxis.Vertical
                            else -> null
                        }
                        if (axis == null) return@awaitEachGesture
                    }
                    if (axis != null) {
                        c.consume()
                        startDragBack(down.position / density, Size(size.width / density, size.height / density), axis)
                    }
                } else {
                    // Read before consuming: a consumed change reports no movement.
                    val delta = c.positionChangeIgnoreConsumed()
                    c.consume()
                    updateDragBack(logical(delta))
                }
            }
            if (axis != null) endDragBack(Offset.Zero)
        }
    }
}
