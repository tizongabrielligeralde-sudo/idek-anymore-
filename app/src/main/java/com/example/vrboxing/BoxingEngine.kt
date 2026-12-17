package com.example.vrboxing

class BoxingEngine(
    var settings: GameSettings = GameSettings()
) {
    var playerHealth: Float = 100f
        private set
    var botHealth: Float = 100f
        private set
    var isPaused: Boolean = false
    var isMenuOpen: Boolean = true

    fun update(deltaTime: Float) {
        if (isPaused || isMenuOpen) return
        // Bot / AI opponent loop and combat state updates go here
    }

    fun onPunch(side: PunchSide, velocity: Float) {
        if (isPaused || isMenuOpen) return
        val damage = (velocity * 10f).coerceIn(2f, 25f)
        botHealth = (botHealth - damage).coerceAtLeast(0f)
    }

    fun onMenuGesture(gesture: MenuClickGesture) {
        if (gesture == settings.menuClickGesture) {
            isMenuOpen = !isMenuOpen
        }
    }

    fun applyBotDamage(amount: Float) {
        if (isPaused || isMenuOpen) return
        playerHealth = (playerHealth - amount).coerceAtLeast(0f)
    }

    fun resetMatch() {
        playerHealth = 100f
        botHealth = 100f
        isPaused = false
    }
}
