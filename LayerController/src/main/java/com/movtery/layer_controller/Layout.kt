package com.movtery.layer_controller

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.movtery.layer_controller.data.HideLayerWhen
import com.movtery.layer_controller.data.VisibilityType
import com.movtery.layer_controller.event.EventHandler
import com.movtery.layer_controller.layout.JoystickWidgetRenderer
import com.movtery.layer_controller.layout.TextButton
import com.movtery.layer_controller.observable.ObservableButtonStyle
import com.movtery.layer_controller.observable.ObservableControlLayer
import com.movtery.layer_controller.observable.ObservableControlLayout
import com.movtery.layer_controller.observable.ObservableJoystickData
import com.movtery.layer_controller.observable.ObservableJoystickStyle
import com.movtery.layer_controller.observable.ObservableWidget
import com.movtery.layer_controller.observable.PointerEventBus
import com.movtery.layer_controller.observable.TouchProcessor
import com.movtery.layer_controller.utils.getWidgetPosition

@Composable
fun ControlBoxLayout(
    modifier: Modifier = Modifier,
    observedLayout: ObservableControlLayout? = null,
    eventHandler: EventHandler = EventHandler(),
    isCursorGrabbing: Boolean,
    checkOccupiedPointers: (PointerId) -> Boolean,
    opacity: () -> Float = { 1f },
    markPointerAsMoveOnly: (PointerId) -> Unit = {},
    onOccupiedPointer: (PointerId) -> Unit = {},
    onReleasePointer: (PointerId) -> Unit = {},
    hideLayerWhen: HideLayerWhen = HideLayerWhen.None,
    isDark: Boolean = isSystemInDarkTheme(),
    content: @Composable BoxScope.() -> Unit
) {
    when {
        observedLayout == null -> {
            Box(
                modifier = modifier,
                contentAlignment = Alignment.BottomCenter
            ) {
                Text(text = "…",
                    modifier = Modifier.padding(all = 16.dp)
                )
            }
        }
        else -> {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                key(observedLayout.hashCode()) {
                    BoxWithConstraints(
                        modifier = modifier
                    ) {
                        BaseControlBoxLayout(
                            modifier = Modifier.fillMaxSize(),
                            observedLayout = observedLayout,
                            eventHandler = eventHandler,
                            checkOccupiedPointers = checkOccupiedPointers,
                            opacity = opacity,
                            markPointerAsMoveOnly = markPointerAsMoveOnly,
                            onOccupiedPointer = onOccupiedPointer,
                            onReleasePointer = onReleasePointer,
                            isCursorGrabbing = isCursorGrabbing,
                            hideLayerWhen = hideLayerWhen,
                            isDark = isDark,
                            content = content
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxWithConstraintsScope.BaseControlBoxLayout(
    modifier: Modifier = Modifier,
    observedLayout: ObservableControlLayout,
    eventHandler: EventHandler,
    checkOccupiedPointers: (PointerId) -> Boolean,
    opacity: () -> Float,
    markPointerAsMoveOnly: (PointerId) -> Unit,
    onOccupiedPointer: (PointerId) -> Unit,
    onReleasePointer: (PointerId) -> Unit,
    isCursorGrabbing: Boolean,
    hideLayerWhen: HideLayerWhen,
    isDark: Boolean,
    content: @Composable BoxScope.() -> Unit
) {
    val layers by observedLayout.layers.collectAsStateWithLifecycle()
    val reversedLayers = remember(layers) { layers.reversed() }
    val styles by observedLayout.styles.collectAsStateWithLifecycle()
    val joystickStyles by observedLayout.joystickStyles.collectAsStateWithLifecycle()

    val currentCheckOccupiedPointers by rememberUpdatedState(checkOccupiedPointers)
    val currentIsCursorGrabbing by rememberUpdatedState(isCursorGrabbing)
    val currentHideLayerWhen by rememberUpdatedState(hideLayerWhen)

    val density = LocalDensity.current
    val screenSize = remember(maxWidth, maxHeight) {
        with(density) {
            IntSize(
                width = maxWidth.roundToPx(),
                height = maxHeight.roundToPx()
            )
        }
    }

    val pointerEventBus = remember { PointerEventBus() }
    pointerEventBus.checkOccupiedPointers = currentCheckOccupiedPointers
    pointerEventBus.markPointerAsMoveOnly = markPointerAsMoveOnly

    val touchProcessor = remember(screenSize) {
        TouchProcessor(eventHandler) { widget ->
            getWidgetPosition(widget, widget.internalRenderSize, screenSize)
        }
    }

    val currentTouchProcessor by rememberUpdatedState(touchProcessor)
    val currentMarkPointerAsMoveOnly by rememberUpdatedState(markPointerAsMoveOnly)

    Box(
        modifier = modifier
            .pointerInput(reversedLayers, hideLayerWhen) {
                val targets = ArrayList<ObservableWidget>(4)
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(pass = PointerEventPass.Initial)

                        event.changes.forEach { change ->
                            val pointerId = change.id

                            if (!change.pressed) {
                                pointerEventBus.endPointer(pointerId).forEach { widget ->

                                    widget.onReleaseEvent(eventHandler, reversedLayers)
                                }
                                return@forEach
                            }

                            if (change.isConsumed || currentCheckOccupiedPointers(pointerId)) {
                                return@forEach
                            }

                            val processor = currentTouchProcessor
                            processor.collectTargets(
                                layers = layers,
                                hideLayerWhen = currentHideLayerWhen,
                                isCursorGrabbing = currentIsCursorGrabbing,
                                position = change.position,
                                targets = targets,
                            )
                            processor.processTargets(
                                session = pointerEventBus,
                                change = change,
                                targets = targets,
                                allLayers = reversedLayers,
                                consumeEvent = { it.consume() },
                                markPointerAsMoveOnly = currentMarkPointerAsMoveOnly,
                            )
                        }
                    }
                }
            }
    ) {
        content()

        ControlsRendererLayer(
            isDark = isDark,
            opacity = opacity,
            layers = reversedLayers,
            styles = styles,
            joystickStyles = joystickStyles,
            screenSize = screenSize,
            pointerEventBus = pointerEventBus,
            eventHandler = eventHandler,
            isCursorGrabbing = currentIsCursorGrabbing,
            hideLayerWhen = currentHideLayerWhen,
            onOccupiedPointer = onOccupiedPointer,
            onReleasePointer = onReleasePointer
        )
    }
}

private val emptyWidgetsProvider: () -> List<ObservableWidget> = { emptyList() }

@Composable
private fun ControlsRendererLayer(
    isDark: Boolean,
    opacity: () -> Float,
    layers: List<ObservableControlLayer>,
    styles: List<ObservableButtonStyle>,
    joystickStyles: List<ObservableJoystickStyle>,
    screenSize: IntSize,
    pointerEventBus: PointerEventBus,
    eventHandler: EventHandler,
    isCursorGrabbing: Boolean,
    hideLayerWhen: HideLayerWhen,
    onOccupiedPointer: (PointerId) -> Unit,
    onReleasePointer: (PointerId) -> Unit
) {
    val styleLookup = remember(styles) { styles.associateBy { it.uuid } }
    val visibleWidgets = ArrayList<ObservableWidget>()
    layers.forEach { layer ->
        val layerVisibility = checkLayerVisibility(
            layer = layer,
            hideLayerWhen = hideLayerWhen,
            isCursorGrabbing = isCursorGrabbing,
            visibilityType = layer.visibilityType
        )
        val normalButtons by layer.normalButtons.collectAsStateWithLifecycle()
        val textBoxes by layer.textBoxes.collectAsStateWithLifecycle()
        val joystickButtons by layer.joystickButtons.collectAsStateWithLifecycle()
        if (!layerVisibility) return@forEach

        textBoxes.forEach { data ->
            if (checkVisibility(isCursorGrabbing, data.onCheckVisibilityType())) {
                visibleWidgets.add(data)
            }
        }
        normalButtons.forEach { data ->
            if (checkVisibility(isCursorGrabbing, data.onCheckVisibilityType())) {
                visibleWidgets.add(data)
            }
        }
        joystickButtons.forEach { data ->
            if (checkVisibility(isCursorGrabbing, data.onCheckVisibilityType())) {
                visibleWidgets.add(data)
            }
        }
    }

    val controlsAlpha = opacity()
    Layout(
        modifier = if (controlsAlpha < 1f) Modifier.alpha(controlsAlpha) else Modifier,
        content = {
            visibleWidgets.forEach { data ->
                key(data) {
                    if (data is ObservableJoystickData) {
                        JoystickWidgetRenderer(
                            data = data,
                            joystickStyles = joystickStyles,
                            screenSize = screenSize,
                            isDark = isDark,
                            visible = true,
                            pointerEventBus = pointerEventBus,
                            eventHandler = eventHandler,
                            reversedLayers = layers,
                            onOccupiedPointer = onOccupiedPointer,
                            onReleasePointer = onReleasePointer
                        )
                    } else {
                        TextButton(
                            isEditMode = false,
                            data = data,
                            allStyles = styles,
                            styleLookup = styleLookup,
                            screenSize = screenSize,
                            isDark = isDark,
                            visible = true,
                            getOtherWidgets = emptyWidgetsProvider,
                            snapThresholdValue = 4.dp,
                            eventHandler = eventHandler
                        )
                    }
                }
            }
        }
    ) { measurables, constraints ->
        val placeables = measurables.map { measurable ->
            measurable.measure(constraints)
        }
        visibleWidgets.forEachIndexed { index, data ->
            if (index < placeables.size) {
                val placeable = placeables[index]
                data.internalRenderSize = IntSize(placeable.width, placeable.height)
            }
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { index, placeable ->
                val data = visibleWidgets.getOrNull(index) ?: return@forEachIndexed
                val position = getWidgetPosition(
                    data = data,
                    widgetSize = IntSize(placeable.width, placeable.height),
                    screenSize = screenSize
                )
                placeable.place(position.x.toInt(), position.y.toInt())
            }
        }
    }
}

private fun TouchProcessor.collectTargets(
    layers: List<ObservableControlLayer>,
    hideLayerWhen: HideLayerWhen,
    isCursorGrabbing: Boolean,
    position: Offset,
    targets: MutableList<ObservableWidget>,
) {
    targets.clear()
    for (layerIndex in layers.indices) {
        val layer = layers[layerIndex]
        if (!checkLayerVisibility(layer, hideLayerWhen, isCursorGrabbing, layer.visibilityType)) continue

        val buttons = layer.normalButtons.value
        for (index in buttons.lastIndex downTo 0) {
            val widget = buttons[index]
            if (!checkVisibility(isCursorGrabbing, widget.onCheckVisibilityType())) continue
            if (collectUntilBlocked(widget, position, targets)) return
        }
    }
}

private fun checkLayerVisibility(
    layer: ObservableControlLayer,
    hideLayerWhen: HideLayerWhen,
    isCursorGrabbing: Boolean,
    visibilityType: VisibilityType
): Boolean {
    if (layer.hide || !checkVisibility(isCursorGrabbing, visibilityType)) {
        return false
    }

    return !when (hideLayerWhen) {
        HideLayerWhen.WhenMouse -> layer.hideWhenMouse
        HideLayerWhen.WhenGamepad -> layer.hideWhenGamepad
        HideLayerWhen.None -> false
    }
}

private fun checkVisibility(
    isCursorGrabbing: Boolean,
    visibilityType: VisibilityType
): Boolean {
    return when (visibilityType) {
        VisibilityType.ALWAYS -> true
        VisibilityType.IN_GAME -> isCursorGrabbing
        VisibilityType.IN_MENU -> !isCursorGrabbing
    }
}
