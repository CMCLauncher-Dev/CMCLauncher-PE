package com.cmc.launcher.game.keycodes

import com.movtery.inputmap.keycodes.Lwjgl2Keycode
import com.movtery.inputmap.keycodes.MinecraftKeyBindingMapper
import com.cmc.launcher.game.launch.MCOptions

/**
 * 将 Minecraft 按键绑定映射为 GLFW 键码。
 *
 * 绑定值有两种形式：
 * - 以 "key." 开头的键名（如 "key.keyboard.space"），通过 [MinecraftKeyBindingMapper] 解析；
 * - 数字形式的 LWJGL2 键码，通过 [Lwjgl2Keycode.lwjgl2ToGlfw] 转换。
 *
 * 若 [bindingKey] 为空或无法解析，则回退到 [defaultValue]。
 *
 * Maps a Minecraft key binding to a GLFW key code.
 *
 * The binding value can take two forms:
 * - a key name starting with "key." (e.g. "key.keyboard.space"), resolved via
 *   [MinecraftKeyBindingMapper];
 * - a numeric LWJGL2 key code, converted via [Lwjgl2Keycode.lwjgl2ToGlfw].
 *
 * Falls back to [defaultValue] when [bindingKey] is null or unresolvable.
 *
 * @param bindingKey 绑定键名（可为 null）
 * @param defaultValue 默认绑定值
 * @return 对应的 GLFW 键码；无法解析时返回 null
 */
fun mapToKeycode(bindingKey: String?, defaultValue: String): Int? {
    val binding = bindingKey?.let { MCOptions.get(it) } ?: defaultValue

    return if (binding.startsWith("key.")) {

        MinecraftKeyBindingMapper.getGlfwKeycode(binding)?.toInt()
    } else {
        binding.toIntOrNull()?.let { lwjgl2Code ->

            Lwjgl2Keycode.lwjgl2ToGlfw(lwjgl2Code)
        }
    }
}

/**
 * 将 Minecraft 按键绑定映射为触控控制事件名称。
 *
 * 与 [mapToKeycode] 类似，绑定值可以是 "key." 开头的键名或数字形式的
 * LWJGL2 键码，分别通过 [MinecraftKeyBindingMapper.getControlEvent] 与
 * [Lwjgl2Keycode.lwjgl2ToControlEvent] 解析。
 *
 * Maps a Minecraft key binding to a touch control event name.
 *
 * Similar to [mapToKeycode], the binding value can be a "key."-prefixed key
 * name or a numeric LWJGL2 key code, resolved via
 * [MinecraftKeyBindingMapper.getControlEvent] and
 * [Lwjgl2Keycode.lwjgl2ToControlEvent] respectively.
 *
 * @param bindingKey 绑定键名（可为 null）
 * @param defaultValue 默认绑定值
 * @return 对应的控制事件名称；无法解析时返回 null
 */
fun mapToControlEvent(bindingKey: String?, defaultValue: String): String? {
    val binding = bindingKey?.let { MCOptions.get(it) } ?: defaultValue

    return if (binding.startsWith("key.")) {
        MinecraftKeyBindingMapper.getControlEvent(binding)
    } else {
        binding.toIntOrNull()?.let { lwjgl2Code ->

            Lwjgl2Keycode.lwjgl2ToControlEvent(lwjgl2Code)
        }
    }
}
