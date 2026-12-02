package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.BestScoreRepository
import com.example.data.CustomAssetsRepository
import com.example.data.CustomAssetsState
import com.example.game.GameAction
import com.example.game.HudSnapshot
import com.example.game.TempleGameEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class TempleViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = BestScoreRepository(appContext)
    val customAssets = CustomAssetsRepository(appContext)

    private val _hudState = MutableStateFlow(HudSnapshot())
    val hudState: StateFlow<HudSnapshot> = _hudState.asStateFlow()

    val customAssetsState: StateFlow<CustomAssetsState> = customAssets.state

    private val _pickerError = MutableStateFlow<String?>(null)
    val pickerError: StateFlow<String?> = _pickerError.asStateFlow()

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

    fun onCustomBackgroundPicked(uri: Uri) {
        viewModelScope.launch {
            val ok = customAssets.saveCustomBackground(uri)
            _pickerError.value = if (ok) null else appContext.getString(R.string.error_invalid_bg)
        }
    }

    fun onCustomCharacterPicked(uri: Uri) {
        viewModelScope.launch {
            val ok = customAssets.saveCustomCharacterGlb(uri)
            _pickerError.value = if (ok) null else appContext.getString(R.string.error_invalid_glb)
        }
    }

    fun resetCustomAssets() {
        viewModelScope.launch {
            customAssets.clearCustomBackground()
            customAssets.clearCustomCharacter()
            _pickerError.value = null
        }
    }

    fun clearPickerError() {
        _pickerError.value = null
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
