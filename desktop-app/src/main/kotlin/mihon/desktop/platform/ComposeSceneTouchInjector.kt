package mihon.desktop.platform

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScene
import androidx.compose.ui.scene.ComposeScenePointer
import java.awt.Component
import java.awt.event.MouseEvent
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * Sends touch pointer events straight into the Compose scene behind an AWT component.
 *
 * Compose Desktop 1.12.0 has no public way to feed touch input from AWT, so this reaches the
 * scene through the mediator's mouse listener. Every reflected member is resolved up front and
 * [resolve] returns null when any is missing, so callers fail closed to the wheel path.
 * [ComposeSceneTouchInjectorDriftTest] pins the members to the Compose version in use.
 */
@OptIn(InternalComposeUiApi::class)
class ComposeSceneTouchInjector private constructor(
    private val scene: ComposeScene,
    private val mediator: Any,
    private val position: Method,
) {
    /** The event position in scene pixels, converted exactly as Compose converts mouse events. */
    fun scenePosition(event: MouseEvent): Offset {
        val packed = position.invoke(mediator, event) as Long
        return Offset(Float.fromBits((packed ushr 32).toInt()), Float.fromBits(packed.toInt()))
    }

    fun send(touch: SyntheticTouch) {
        val type = when (touch.kind) {
            SyntheticTouch.Kind.PRESS -> PointerEventType.Press
            SyntheticTouch.Kind.MOVE -> PointerEventType.Move
            SyntheticTouch.Kind.RELEASE -> PointerEventType.Release
        }
        val pointer = ComposeScenePointer(
            id = PointerId(touch.pointerId),
            position = Offset(touch.x, touch.y),
            pressed = touch.kind != SyntheticTouch.Kind.RELEASE,
            type = PointerType.Touch,
        )
        scene.sendPointerEvent(eventType = type, pointers = listOf(pointer), timeMillis = touch.timeMillis)
    }

    companion object {
        const val MEDIATOR_CLASS = "androidx.compose.ui.scene.ComposeSceneMediator"
        const val LISTENER_CLASS = "$MEDIATOR_CLASS\$mouseListener\$1"
        private const val OUTER_FIELD = "this\$0"
        private const val SCENE_ACCESSOR = "access\$getScene"

        private class Members(val outer: Field, val scene: Method, val position: Method)

        private val members: Members? by lazy {
            runCatching {
                val listener = Class.forName(LISTENER_CLASS)
                val mediator = Class.forName(MEDIATOR_CLASS)
                val outer = listener.getDeclaredField(OUTER_FIELD).apply { isAccessible = true }
                val scene = mediator.getDeclaredMethod(SCENE_ACCESSOR, mediator).apply { isAccessible = true }
                val position = mediator.declaredMethods.single {
                    it.name.startsWith("getPosition") &&
                        it.parameterTypes.contentEquals(arrayOf(MouseEvent::class.java)) &&
                        it.returnType == java.lang.Long.TYPE
                }.apply { isAccessible = true }
                check(ComposeScene::class.java.isAssignableFrom(scene.returnType))
                Members(outer, scene, position)
            }.getOrNull()
        }

        /** True when every reflected member exists with the expected shape. */
        fun reflectionAvailable(): Boolean = members != null

        /** Finds the scene receiving [component]'s mouse events; null whenever anything does not match. */
        fun resolve(component: Component?): ComposeSceneTouchInjector? {
            val reflected = members ?: return null
            var current = component
            while (current != null) {
                val listener = (current.mouseWheelListeners.asSequence() + current.mouseListeners.asSequence())
                    .firstOrNull { it.javaClass.name == LISTENER_CLASS }
                if (listener != null) {
                    return runCatching {
                        val mediator = reflected.outer.get(listener)
                        val scene = reflected.scene.invoke(null, mediator) as ComposeScene
                        ComposeSceneTouchInjector(scene, mediator, reflected.position)
                    }.getOrNull()
                }
                current = current.parent
            }
            return null
        }
    }
}
