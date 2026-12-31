package com.cammc.app

internal object AiZoom {
    var index = 0

    fun label(): String = "AI ZOOM SOON"

    fun reset() {
        index = 0
    }

    fun cycle(core: CamCore) {
        index = 0
        core.say("AI ZOOM arrives later, once the AI model is installed", true)
    }

    fun capture(core: CamCore): Boolean = false
}
