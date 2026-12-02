package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.BestScoreRepository
import com.example.game.GameAction
import com.example.game.HudSnapshot
import com.example.game.TempleGameEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class TempleViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = BestScoreRepository(application.applicationContext)

    private val _hudState = MutableStateFlow(HudSnapshot())
    val hudState: StateFlow<HudSnapshot> = _hudState.asStateFlow()

    val gameEngine = TempleGameEngine(
        initialBestScore = 0,
        onHudUpdate = { snapshot ->
            _hudState.value = snapshot
        },
        onNewBestScore = { newBest ->
            viewModelScope.launch {
                repository.saveBestScore(newBest)
            }
        }
    )

    init {
        viewModelScope.launch {
            val savedBest = repository.bestScoreFlow.first()
            gameEngine.setInitialBestScore(savedBest)
        }
    }

    fun startGame() {
        gameEngine.enqueueAction(GameAction.START)
    }

    fun moveLeft() {
        gameEngine.enqueueAction(GameAction.LEFT)
    }

    fun moveRight() {
        gameEngine.enqueueAction(GameAction.RIGHT)
    }

    fun jump() {
        gameEngine.enqueueAction(GameAction.JUMP)
    }

    fun slide() {
        gameEngine.enqueueAction(GameAction.SLIDE)
    }
}
