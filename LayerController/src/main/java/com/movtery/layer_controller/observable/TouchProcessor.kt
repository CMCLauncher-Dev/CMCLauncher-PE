package com.movtery.layer_controller.observable

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import com.movtery.layer_controller.event.EventHandler

class TouchProcessor(
    private val eventHandler: EventHandler,
    private val widgetPosition: (ObservableWidget) -> Offset,
) {

    private fun hitTest(widget: ObservableWidget, position: Offset): Boolean {
        val size = widget.internalRenderSize
        val offset = widgetPosition(widget)
        return position.x >= offset.x && position.x <= offset.x + size.width &&
            position.y >= offset.y && position.y <= offset.y + size.height
    }

    fun processFrame(
        session: PointerEventBus,
        change: PointerInputChange,
        visibleWidgets: List<ObservableWidget>,
        allLayers: List<ObservableControlLayer>,
        consumeEvent: (PointerInputChange) -> Unit,
        markPointerAsMoveOnly: (PointerId) -> Unit,
    ) {
        val targets = ArrayList<ObservableWidget>()
        for (widget in visibleWidgets) {
            if (collectUntilBlocked(widget, change.position, targets)) break
        }
        processTargets(session, change, targets, allLayers, consumeEvent, markPointerAsMoveOnly)
    }

    internal fun processTargets(
        session: PointerEventBus,
        change: PointerInputChange,
        targets: List<ObservableWidget>,
        allLayers: List<ObservableControlLayer>,
        consumeEvent: (PointerInputChange) -> Unit,
        markPointerAsMoveOnly: (PointerId) -> Unit,
    ) {
        val pointerId = change.id
        val activeWidgets = handleOutOfBounds(session, pointerId, change.position, allLayers)

        routeToTargets(
            session = session,
            change = change,
            pointerId = pointerId,
            targets = targets,
            activeWidgets = activeWidgets,
            allLayers = allLayers,
            consumeEvent = consumeEvent,
            markPointerAsMoveOnly = markPointerAsMoveOnly,
        )
    }

    internal fun collectUntilBlocked(
        widget: ObservableWidget,
        position: Offset,
        targets: MutableList<ObservableWidget>,
    ): Boolean {
        if (!widget.canTouch() || !hitTest(widget, position)) return false
        val blocked = widget.supportsDeepTouchDetection()
        if (!blocked || !widget.canProcess()) targets.add(widget)
        return blocked
    }

    private fun handleOutOfBounds(
        session: PointerEventBus,
        pointerId: PointerId,
        position: Offset,
        allLayers: List<ObservableControlLayer>,
    ): List<ObservableWidget> {
        val widgets = session.activeWidgets(pointerId)
        if (widgets.isEmpty()) return widgets

        if (widgets.none { it.behavior.releaseOnOutOfBounds }) {
            if (session.isInSwipeChain(pointerId)) session.exitSwipeChain(pointerId)
            return widgets
        }

        val backInBounds = mutableListOf<ObservableWidget>()
        val removed = mutableListOf<ObservableWidget>()

        for (widget in widgets) {
            if (!widget.behavior.releaseOnOutOfBounds) continue

            if (!hitTest(widget, position)) {
                widget.onReleaseEvent(eventHandler, allLayers)
                removed.add(widget)
            } else {

                backInBounds.add(widget)
            }
        }

        val activeWidgets = if (removed.isNotEmpty()) {
            session.setActiveWidgets(pointerId, widgets - removed)
            session.activeWidgets(pointerId)
        } else {
            widgets
        }

        for (widget in backInBounds) {
            widget.onPointerBackInBounds(eventHandler, allLayers)
        }

        if (activeWidgets.isNotEmpty()) {
            if (session.isInSwipeChain(pointerId)) session.exitSwipeChain(pointerId)
        } else if (widgets.any { it.behavior is InteractionBehavior.Swipable }) {
            session.enterSwipeChain(pointerId)
        }
        return activeWidgets
    }

    private fun routeToTargets(
        session: PointerEventBus,
        change: PointerInputChange,
        pointerId: PointerId,
        targets: List<ObservableWidget>,
        activeWidgets: List<ObservableWidget>,
        allLayers: List<ObservableControlLayer>,
        consumeEvent: (PointerInputChange) -> Unit,
        markPointerAsMoveOnly: (PointerId) -> Unit,
    ) {
        if (targets.isEmpty()) return

        for (target in targets) {
            if (target.canProcess()) return

            if (
                session.isInSwipeChain(pointerId) &&
                !target.behavior.canBeSwipedTo
            ) {
                continue
            }

            target.onTouchEvent(
                eventHandler = eventHandler,
                allLayers = allLayers,
                activeWidgets = activeWidgets,
                addThis = {
                    session.addActiveWidget(pointerId, target)
                },
                consumeEvent = { shouldConsume ->
                    if (shouldConsume) {
                        consumeEvent(change)
                    } else {
                        markPointerAsMoveOnly(pointerId)
                    }
                },
            )
        }
    }
}
