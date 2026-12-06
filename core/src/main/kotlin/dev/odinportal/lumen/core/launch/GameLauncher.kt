package dev.odinportal.lumen.core.launch

import dev.odinportal.lumen.core.library.GameEntry

sealed interface LaunchResult {
    data object Started : LaunchResult
    data class Failed(val reason: String) : LaunchResult
}

interface GameLauncher {
    fun launch(game: GameEntry): LaunchResult

    /** Brings the game's open task back to the front as it was left (Selene's ReturnToGame), without restarting it. */
    fun resume(game: GameEntry): LaunchResult = launch(game)

    /**
     * Like [resume], but brings task [taskId] (the game's open task) to the front without delivering an intent: a hosted
     * runner such as GameNative starts its launch again on a new launch intent. Falls back to [resume] when it can't.
     */
    fun resumeTask(game: GameEntry, taskId: Int): LaunchResult = resume(game)
}
