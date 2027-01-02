package io.nuvia.tv.model

/** Shared remote input state; all held Back/Escape keys must be released. */
class BackKeyGuard {
    private val held = mutableSetOf<String>()

    /** Vrai seulement pour le premier appui de l'ensemble. */
    fun onKeyDown(key: String): Boolean {
        val first = held.isEmpty()
        held.add(key)
        return first
    }

    fun onKeyUp(key: String): Boolean = held.remove(key)

    /** Réarmement après perte du focus / KeyUp perdu. */
    fun reset() {
        held.clear()
    }
}

class RemoteKeyRepeatGuard {
    private val pressed = mutableSetOf<String>()

    fun onKeyDown(key: String): Boolean = pressed.add(key)

    fun onKeyUp(key: String): Boolean = pressed.remove(key)

    /**
     * Réarmement après perte du KeyUp (lancement d'application,
     * changement de fenêtre) : sans lui, la touche resterait
     * « enfoncée » pour toujours et Back/Menu deviendraient morts.
     * À appeler quand l'écran regagne le focus.
     */
    fun reset() {
        pressed.clear()
    }
}
