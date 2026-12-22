package com.cmc.launcher.ui.screens.game.elements

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.cmc.launcher.R
import com.cmc.launcher.ui.AndroidStringText
import com.cmc.launcher.ui.androidText
import com.cmc.launcher.ui.control.Keyboard
import com.cmc.launcher.utils.getRealScreenSize
import com.movtery.inputmap.keycodes.ControlEventKeyName
import com.movtery.layer_controller.data.CenterPosition
import com.movtery.layer_controller.data.NormalData
import com.movtery.layer_controller.data.VisibilityType
import com.movtery.layer_controller.data.createAdaptiveButtonSize
import com.movtery.layer_controller.data.createWidgetWithUUID
import com.movtery.layer_controller.data.lang.createTranslatable
import com.movtery.layer_controller.event.ClickEvent
import com.movtery.layer_controller.layout.createNewLayer
import com.movtery.layer_controller.observable.ObservableControlLayout
import com.movtery.layer_controller.utils.saveToFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File

sealed interface AddQuickKeyState {
    data object None : AddQuickKeyState
    data object ShowDialog : AddQuickKeyState
}

@Composable
fun AddQuickKeyOperation(
    operation: AddQuickKeyState,
    onChange: (AddQuickKeyState) -> Unit,
    layout: ObservableControlLayout?,
    targetFile: File?,
    lifecycleScope: CoroutineScope,
    onShowToast: (AndroidStringText, Int) -> Unit
) {
    when (operation) {
        is AddQuickKeyState.None -> {}
        is AddQuickKeyState.ShowDialog -> {
            val context = LocalContext.current
            val screenSize = remember(context) { getRealScreenSize(context) }
            val density = LocalDensity.current.density

            Keyboard(
                onDismissRequest = {
                    onChange(AddQuickKeyState.None)
                },
                isTapMode = true,
                onTap = { keyCode ->
                    onChange(AddQuickKeyState.None)
                    val keyName = ControlEventKeyName.getNameByKey(keyCode) ?: keyCode
                    if (layout != null && targetFile != null) {
                        lifecycleScope.launch {
                            val layer = layout.layers.value.firstOrNull()
                                ?: layout.addLayer(createNewLayer())

                            layer.addNormalButton(
                                createWidgetWithUUID { uuid ->
                                    NormalData(
                                        text = createTranslatable(default = keyName),
                                        uuid = uuid,
                                        position = CenterPosition,
                                        buttonSize = createAdaptiveButtonSize(
                                            referenceLength = screenSize.height,
                                            density = density
                                        ),
                                        visibilityType = VisibilityType.ALWAYS,
                                        _clickEvents = listOf(ClickEvent(ClickEvent.Type.Key, keyCode)),
                                        isSwipple = false,
                                        isPenetrable = false,
                                        isToggleable = false
                                    )
                                }
                            )

                            layout.pack().saveToFile(targetFile)
                        }
                    }
                    onShowToast(
                        androidText(R.string.game_menu_option_add_quick_key_toast, keyName),
                        Toast.LENGTH_SHORT
                    )
                }
            )
        }
    }
}