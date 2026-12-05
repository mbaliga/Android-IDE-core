package dev.fonebrew.ui.loops

/**
 * What a blocked button in the loop import review and the tool-step dialog says it is waiting for
 * (the button label becomes the reason; Hyle speaks it as the state). Compose-free, JVM-tested.
 * Each returns null when nothing blocks. The first unmet step wins, in the order the screen asks for them.
 */
object LoopDisabledReasons {
    fun installReason(hasLocalModels: Boolean, allBound: Boolean, allApproved: Boolean, simulationAck: Boolean): String? = when {
        !hasLocalModels -> "Download a model first"
        !allApproved -> "Approve every request first"
        !allBound -> "Choose every model first"
        !simulationAck -> "Acknowledge the simulator note first"
        else -> null
    }

    fun toolSaveReason(unknownTool: Boolean, hasProblem: Boolean): String? = when {
        unknownTool -> "Unsupported tool"
        hasProblem -> "Fix the arguments first"
        else -> null
    }
}
