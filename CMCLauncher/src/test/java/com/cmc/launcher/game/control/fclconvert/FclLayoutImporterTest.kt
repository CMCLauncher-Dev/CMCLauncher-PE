package com.cmc.launcher.game.control.fclconvert

import com.google.gson.JsonParser
import com.movtery.layer_controller.layout.loadLayoutFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FclLayoutImporterTest {
    private fun convert(viewGroups: String, extra: String = ""): com.google.gson.JsonObject {
        val input = """
            {
              "id":"test",
              "name":"Test",
              "version":"1.0",
              "versionCode":1,
              "controllerVersion":21,
              $extra
              "viewGroups":[$viewGroups]
            }
        """.trimIndent()
        val output = requireNotNull(FclLayoutImporter.convertText(input, 2.0))
        return JsonParser.parseString(output).asJsonObject
    }

    private fun button(
        id: String,
        text: String,
        style: String,
        pointerFollow: Boolean = false,
        keycode: Int? = null,
    ): String {
        val keys = if (keycode == null) "[]" else "[$keycode]"
        return """
            {
              "id":"$id",
              "text":"$text",
              "style":$style,
              "baseInfo":{
                "visibilityType":"ALWAYS",
                "xPosition":100,
                "yPosition":200,
                "sizeType":"PERCENTAGE",
                "absoluteWidth":50,
                "absoluteHeight":50,
                "percentageWidth":{"reference":"SCREEN_WIDTH","size":120},
                "percentageHeight":{"reference":"SCREEN_WIDTH","size":120}
              },
              "event":{
                "pointerFollow":$pointerFollow,
                "Movable":false,
                "pressEvent":{
                  "autoKeep":false,
                  "autoClick":false,
                  "openMenu":false,
                  "switchTouchMode":false,
                  "input":false,
                  "quickInput":false,
                  "outputText":"",
                  "outputKeycodes":$keys,
                  "bindViewGroup":[]
                }
              }
            }
        """.trimIndent()
    }

    private fun group(buttons: String, directions: String = ""): String = """
        {
          "id":"layer-a",
          "name":"Main",
          "visibility":"VISIBLE",
          "viewData":{
            "buttonList":[$buttons],
            "directionList":[$directions]
          }
        }
    """.trimIndent()

    @Test
    fun pointerFollowAndDecorativeButtonsKeepFclTouchBehavior() {
        val output = convert(
            group(
                listOf(
                    button("look", "Look", "\"Default\"", pointerFollow = true, keycode = 57),
                    button("label", "Label", "\"Default\""),
                    button("touch", "TouchLook", "\"Default\"", pointerFollow = true),
                ).joinToString(","),
                extra = """
                    "buttonStyles":[{
                      "name":"Default","textColor":-1,"textSize":12,"strokeColor":-12303292,
                      "strokeWidth":10,"cornerRadius":100,"fillColor":0,
                      "textColorPressed":-1,"textSizePressed":12,"strokeColorPressed":-12303292,
                      "strokeWidthPressed":10,"cornerRadiusPressed":100,"fillColorPressed":-3355444
                    }],
                """,
            )
        )
        val layer = output.getAsJsonArray("layers")[0].asJsonObject
        val buttons = layer.getAsJsonArray("normalButtons").map { it.asJsonObject }
        val texts = layer.getAsJsonArray("textBoxes").map { it.asJsonObject }
        val look = buttons.single { it.getAsJsonObject("text").get("default").asString == "Look" }
        assertTrue(look.get("isPenetrable").asBoolean)
        assertFalse(look.get("isSwipple").asBoolean)
        val event = look.getAsJsonArray("clickEvents")[0].asJsonObject
        assertEquals("key", event.get("type").asString)
        assertEquals("GLFW_KEY_SPACE", event.get("key").asString)
        val touch = buttons.single { it.getAsJsonObject("text").get("default").asString == "TouchLook" }
        assertTrue(touch.get("isPenetrable").asBoolean)
        assertFalse(touch.get("isSwipple").asBoolean)
        assertEquals(listOf("Label"), texts.map { it.getAsJsonObject("text").get("default").asString })
        assertFalse(buttons.any { it.getAsJsonObject("text").get("default").asString == "Label" })
        assertTrue(loadLayoutFromString(output.toString()).layers.isNotEmpty())
    }

    @Test
    fun inlineButtonStyleIsConvertedAndReferenced() {
        val style = """
            {
              "name":"Inline",
              "textColor":-1,
              "textSize":12,
              "strokeColor":-12303292,
              "strokeWidth":10,
              "cornerRadius":100,
              "fillColor":-7829368
            }
        """.trimIndent()
        val output = convert(group(button("inline", "Inline", style, keycode = 57)))
        val styles = output.getAsJsonArray("styles").map { it.asJsonObject }
        val inline = styles.single { it.get("name").asString == "Inline" }
        val button = output.getAsJsonArray("layers")[0].asJsonObject
            .getAsJsonArray("normalButtons")[0].asJsonObject
        assertEquals(inline.get("uuid").asString, button.get("buttonStyle").asString)
        assertTrue(loadLayoutFromString(output.toString()).layers[0].normalButtons.isNotEmpty())
    }

    @Test
    fun screenWidthDirectionUsesActualDeviceAspect() {
        val direction = """
            {
              "id":"dir",
              "style":"Default",
              "baseInfo":{
                "visibilityType":"IN_GAME",
                "xPosition":95,
                "yPosition":853,
                "sizeType":"PERCENTAGE",
                "absoluteWidth":50,
                "absoluteHeight":50,
                "percentageWidth":{"reference":"SCREEN_WIDTH","size":176},
                "percentageHeight":{"reference":"SCREEN_WIDTH","size":176}
              },
              "event":{
                "upKeycode":[17],
                "downKeycode":[31],
                "leftKeycode":[30],
                "rightKeycode":[32],
                "deadZone":10,
                "lockThreshold":30,
                "canLock":false
              }
            }
        """.trimIndent()
        val output = convert(group(directions = direction))
        val joystick = output.getAsJsonArray("layers")[0].asJsonObject
            .getAsJsonArray("joystickButtons")[0].asJsonObject
        assertEquals(3520, joystick.get("sizePercentage").asInt)
        assertFalse(joystick.get("joystickStyleId").asString.isBlank())
        val parsed = loadLayoutFromString(output.toString()).layers[0]
        assertEquals(1, parsed.joystickButtons.size)
    }
}