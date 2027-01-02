package io.nuvia.tv.feature.settings

/**
 * MUSE-DEV-007 — assistant de configuration initiale, logique pure.
 *
 * Confrontation à l'existant (base PR40 f9f56968) : aucune trace
 * d'onboarding/premier lancement dans feature/home|apps|settings|live
 * ni dans l'hôte (recherche onboard/first-run/welcome/setup : 0
 * résultat hors libellé héros). Écart démontré, mais le raccordement
 * exige un contrat hôte qui n'existe pas encore : drapeau
 * « configuration terminée » persisté, page de navigation dédiée,
 * retour HOME. Ce fichier livre donc la machine d'états testable et
 * le contrat d'entrée/sortie, sans inventer la persistance ni
 * simuler un écran non raccordé. Décision à arbitrer (architecte) :
 * où vit le drapeau de premier lancement et qui compose l'écran.
 *
 * Règles : aucune étape ne démarre de source Live ni ne lance
 * d'application ; l'étape Live n'existe que si la capacité réelle
 * `showLive` est vraie (même règle d'absence totale que AMA-003) ;
 * terminer ou passer sont deux sorties explicites distinctes, pour
 * que l'hôte ne confonde jamais abandon et configuration faite.
 */
enum class OnboardingStep {
    BIENVENUE,
    FAVORIS,
    APPARENCE,
    LIVE,
    TERMINE,
}

/** Étapes réellement présentées, dans l'ordre, selon les capacités. */
fun onboardingSteps(showLive: Boolean): List<OnboardingStep> =
    listOfNotNull(
        OnboardingStep.BIENVENUE,
        OnboardingStep.FAVORIS,
        OnboardingStep.APPARENCE,
        OnboardingStep.LIVE.takeIf { showLive },
        OnboardingStep.TERMINE,
    )

/** Sortie de l'assistant, émise une seule fois par l'écran hôte. */
sealed interface OnboardingOutcome {
    /** Toutes les étapes parcourues jusqu'à TERMINE. */
    data object Completed : OnboardingOutcome

    /** Sortie anticipée explicite (« Passer »), à l'étape [atStep]. */
    data class Skipped(val atStep: OnboardingStep) : OnboardingOutcome
}

/**
 * État de navigation de l'assistant. Immuable : chaque geste
 * télécommande produit un nouvel état, testable sans Compose.
 */
data class OnboardingState(
    val showLive: Boolean,
    val stepIndex: Int = 0,
) {
    val steps: List<OnboardingStep> get() = onboardingSteps(showLive)

    val currentStep: OnboardingStep
        get() = steps[stepIndex.coerceIn(0, steps.lastIndex)]

    val isFirstStep: Boolean get() = stepIndex <= 0

    val isLastStep: Boolean get() = stepIndex >= steps.lastIndex

    /** Avance d'une étape ; sur TERMINE, l'état ne bouge plus. */
    fun next(): OnboardingState =
        if (isLastStep) this else copy(stepIndex = stepIndex + 1)

    /** Recule d'une étape ; sur la première, l'état ne bouge plus. */
    fun back(): OnboardingState =
        if (isFirstStep) this else copy(stepIndex = stepIndex - 1)

    /**
     * Issue si l'utilisateur confirme sur TERMINE, sinon `null` :
     * confirmer une étape intermédiaire ne termine jamais
     * l'assistant par accident.
     */
    fun confirmOutcome(): OnboardingOutcome? =
        if (currentStep == OnboardingStep.TERMINE) {
            OnboardingOutcome.Completed
        } else {
            null
        }

    /** Issue « Passer », disponible à toute étape sauf TERMINE. */
    fun skipOutcome(): OnboardingOutcome? =
        if (currentStep == OnboardingStep.TERMINE) {
            null
        } else {
            OnboardingOutcome.Skipped(currentStep)
        }
}

/**
 * Reprise après interruption (ADR-003 proposé, non arbitré) :
 * reconstruit l'état depuis l'index d'étape sauvegardé par
 * l'écran (`rememberSaveable`) ou, plus tard, par le contrat
 * plateforme `initialSetupCompleted` proposé par Noisette —
 * aucune écriture plateforme ici. Index hors bornes borné,
 * jamais d'étape inventée ; si `showLive` a disparu entre
 * temps, l'index est reborné sur les étapes restantes.
 */
fun onboardingStateFromSaved(showLive: Boolean, savedStepIndex: Int): OnboardingState =
    OnboardingState(
        showLive = showLive,
        stepIndex = savedStepIndex.coerceIn(0, onboardingSteps(showLive).lastIndex),
    )

/** Stable step identity across changes in available TV capabilities. */
fun onboardingStateFromName(showLive: Boolean, saved: String?): OnboardingState {
    val steps = onboardingSteps(showLive)
    val step = OnboardingStep.entries.firstOrNull { it.name == saved }
    val target = if (step == OnboardingStep.LIVE && !showLive) OnboardingStep.TERMINE else step
    return OnboardingState(showLive, steps.indexOf(target).coerceAtLeast(0))
}
