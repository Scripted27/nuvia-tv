package io.nuvia.tv.provisioning

/**
 * Contrats purs de l'étude de provisionnement ADB (NUV-LUM-004).
 * Kotlin pur, aucune dépendance Android, aucun code d'exécution ADB :
 * ce fichier décrit une politique, il ne l'applique pas. L'étude
 * complète est dans docs/evidence/nuv-lum-004-provisionnement-adb.md.
 *
 * Invariants, repris de docs/adr/adaptive-devices.md :
 * - l'installation classique est le mode par défaut et reste
 *   intégralement fonctionnelle sans aucun provisionnement ;
 * - le provisionnement ADB est externe, facultatif, consenti,
 *   minimal et réversible ; jamais intégré comme shell permanent ;
 * - aucun root, aucune API cachée, aucun contournement des
 *   protections Android, HDCP, DRM ou permissions de signature ;
 * - un droit n'est tenu pour acquis qu'après vérification réelle sur
 *   l'appareil (checkSelfPermission, AppOps), jamais depuis le seul
 *   réglage ADB_ENABLED ;
 * - aucune permission de cet inventaire n'est requise par le cœur :
 *   chaque fonction concernée a un repli en mode classique ;
 * - la révocation et le retour au mode classique sont toujours
 *   possibles, sans perte de données ni de favoris.
 */

enum class ProvisioningMode {
    /** Défaut : APK classique, aucune permission privilégiée. */
    CLASSIC,
    /** Facultatif : droits accordés de l'extérieur via ADB, avec consentement. */
    EXTERNAL_ADB_OPTIONAL,
}

enum class ConsentState {
    NOT_REQUESTED,
    PAIRING_PENDING,
    CONSENTED,
    REVOKED,
    RETURNED_TO_CLASSIC,
}

/**
 * Consentement explicite, borné dans le temps et en périmètre.
 * Aucune clé d'appairage, aucun secret n'est stocké dans ce contrat.
 */
data class ProvisioningConsent(
    val state: ConsentState = ConsentState.NOT_REQUESTED,
    /** Noms exacts des droits consentis, jamais un blanc-seing. */
    val consentedPermissions: Set<String> = emptySet(),
    val grantedAtMillis: Long? = null,
    val expiresAtMillis: Long? = null,
) {
    /** Actif seulement borné : accord et expiration présents,
     *  durée dans 1..30 jours, jamais d'expiration absente valant
     *  consentement indéfini. */
    fun isActiveAt(nowMillis: Long): Boolean {
        val granted = grantedAtMillis ?: return false
        val expires = expiresAtMillis ?: return false
        return state == ConsentState.CONSENTED &&
            consentedPermissions.isNotEmpty() && consentedPermissions.none { it.isBlank() } &&
            granted >= 0 && granted <= nowMillis && nowMillis < expires &&
            expires - granted in 1L..ConsentPolicy.MAX_CONSENT_MILLIS
    }

    /** Le mode effectif retombe toujours en classique hors consentement actif. */
    fun effectiveModeAt(nowMillis: Long): ProvisioningMode =
        if (isActiveAt(nowMillis)) ProvisioningMode.EXTERNAL_ADB_OPTIONAL
        else ProvisioningMode.CLASSIC
}

enum class ConsentRejection {
    NOT_USER_INITIATED,
    EMPTY_SCOPE,
    PAIRING_NOT_CONFIRMED,
    ALREADY_REVOKED,
    DURATION_TOO_LONG,
}

sealed interface ConsentDecision {
    data class Accepted(val consent: ProvisioningConsent) : ConsentDecision
    data class Rejected(val reason: ConsentRejection) : ConsentDecision
}

object ConsentPolicy {
    /** Durée maximale d'un consentement avant nouvelle confirmation. */
    const val MAX_CONSENT_MILLIS: Long = 30L * 24 * 60 * 60 * 1000

    fun requestPairing(current: ProvisioningConsent, userInitiated: Boolean): ConsentDecision {
        if (!userInitiated) return ConsentDecision.Rejected(ConsentRejection.NOT_USER_INITIATED)
        return ConsentDecision.Accepted(current.copy(state = ConsentState.PAIRING_PENDING))
    }

    /**
     * L'appairage (code affiché par le système, confirmé par
     * l'utilisateur sur l'appareil) précède tout accord de droit.
     * Sans confirmation d'appairage, aucun consentement n'est créé.
     */
    fun grant(
        current: ProvisioningConsent,
        permissions: Set<String>,
        pairingConfirmedByUser: Boolean,
        nowMillis: Long,
        requestedDurationMillis: Long = MAX_CONSENT_MILLIS,
    ): ConsentDecision {
        if (current.state == ConsentState.REVOKED) {
            return ConsentDecision.Rejected(ConsentRejection.ALREADY_REVOKED)
        }
        if (!pairingConfirmedByUser) {
            return ConsentDecision.Rejected(ConsentRejection.PAIRING_NOT_CONFIRMED)
        }
        if (permissions.isEmpty() || permissions.any { it.isBlank() }) return ConsentDecision.Rejected(ConsentRejection.EMPTY_SCOPE)
        if (requestedDurationMillis !in 1L..MAX_CONSENT_MILLIS ||
            nowMillis < 0 || nowMillis > Long.MAX_VALUE - requestedDurationMillis) {
            return ConsentDecision.Rejected(ConsentRejection.DURATION_TOO_LONG)
        }
        val duration = requestedDurationMillis
        return ConsentDecision.Accepted(
            ProvisioningConsent(
                state = ConsentState.CONSENTED,
                consentedPermissions = java.util.Collections.unmodifiableSet(LinkedHashSet(permissions)),
                grantedAtMillis = nowMillis,
                expiresAtMillis = nowMillis + duration,
            ),
        )
    }

    private val operationAliases = mapOf(
        "DETECT" to setOf("detect"),
        "VERIFY_PERMISSIONS" to setOf("verify", "verify_permissions"),
        "INSTALL_ASSISTED" to setOf("install", "install_assisted"),
        "UPDATE_ASSISTED" to setOf("update", "update_assisted"),
        "REVOKE" to setOf("revoke"),
    )

    /** Le périmètre doit couvrir explicitement l'opération demandée. */
    fun scopeCoversOperation(scope: Collection<String>, operationName: String): Boolean {
        if (operationName.isBlank() || scope.any { it.isBlank() }) return false
        val accepted = operationAliases[operationName.uppercase()] ?: emptySet()
        return scope.any { it == operationName || it.lowercase() in accepted }
    }

    /** Validation complète du consentement lié : appareil, opération,
     *  périmètre couvrant explicitement l'opération, expiration bornée
     *  à 30 jours, révocation immédiate. Absent, expiré, révoqué ou
     *  périmètre insuffisant : refusé. */
    fun boundConsentValid(
        consentDeviceId: String, expectedDeviceId: String,
        consentOperationName: String, requestedOperationName: String,
        scope: Collection<String>, grantedAtMillis: Long,
        expiresAtMillis: Long, revoked: Boolean,
        userAccepted: Boolean, nowMillis: Long,
    ): Boolean =
        userAccepted && !revoked &&
            consentDeviceId.isNotBlank() && consentDeviceId == expectedDeviceId &&
            consentOperationName == requestedOperationName &&
            scopeCoversOperation(scope, requestedOperationName) &&
            grantedAtMillis >= 0 && grantedAtMillis <= nowMillis && nowMillis < expiresAtMillis &&
            expiresAtMillis - grantedAtMillis in 1L..MAX_CONSENT_MILLIS

    /** Révocation immédiate, toujours disponible, sans condition. */
    fun revoke(current: ProvisioningConsent): ProvisioningConsent =
        current.copy(state = ConsentState.REVOKED, consentedPermissions = emptySet())

    /** Retour au mode classique : l'état normal, pas une dégradation. */
    fun returnToClassic(current: ProvisioningConsent): ProvisioningConsent =
        ProvisioningConsent(state = ConsentState.RETURNED_TO_CLASSIC)
}

/** Comment un droit peut réellement être accordé, quand il peut l'être. */
enum class GrantMechanism {
    /** Permission de développement accordable par adb pm grant, à vérifier par appareil. */
    ADB_PM_GRANT,
    /** AppOp réglable par adb appops set, à vérifier par appareil. */
    ADB_APP_OP,
    /** Rôle ou écran système : geste utilisateur, pas un accord ADB. */
    SYSTEM_ROLE_OR_SETTINGS,
    /** Non accordable à un lanceur tiers : ne pas promettre la fonction. */
    NOT_GRANTABLE,
}

/** Accessibilité réelle : inconnue tant qu'elle n'est pas mesurée sur l'appareil. */
enum class GrantAccessibility { UNVERIFIED, VERIFIED_ON_DEVICE, NOT_ACCESSIBLE }

/**
 * Une ligne de l'inventaire. Chaque permission porte sa justification,
 * son risque, sa révocation et son repli classique. requiredForCore
 * est toujours faux : le cœur Nuvia TV fonctionne sans provisionnement.
 */
data class PermissionCandidate(
    val name: String,
    val mechanism: GrantMechanism,
    val accessibility: GrantAccessibility,
    val justification: String,
    val risk: String,
    val revocation: String,
    val classicFallback: String,
    val requiredForCore: Boolean = false,
) {
    init {
        require(!requiredForCore) { "aucune permission provisionnée ne peut être requise par le cœur" }
        require(justification.isNotBlank() && revocation.isNotBlank()) {
            "justification et révocation obligatoires pour chaque permission"
        }
    }

    /** Une fonction ne s'active que si le droit est vérifié sur l'appareil. */
    val mayEnableFeature: Boolean
        get() = accessibility == GrantAccessibility.VERIFIED_ON_DEVICE &&
            mechanism != GrantMechanism.NOT_GRANTABLE
}

/**
 * Inventaire d'étude. Statuts UNVERIFIED partout : rien n'est affirmé
 * accessible avant mesure sur MiBox, TDSystems et autres classes
 * d'appareils, conformément à l'ADR. Voir le document d'étude pour
 * le détail, les commandes de vérification et de révocation.
 */
object PermissionInventory {
    val candidates: List<PermissionCandidate> = listOf(
        PermissionCandidate(
            name = "android.permission.READ_LOGS",
            mechanism = GrantMechanism.ADB_PM_GRANT,
            accessibility = GrantAccessibility.UNVERIFIED,
            justification = "Diagnostics élargis NUV-LUM-003 au-delà des journaux propres à Nuvia, sur demande explicite.",
            risk = "Lecture de journaux d'autres applications : données sensibles possibles, export seulement après aperçu et anonymisation.",
            revocation = "adb shell pm revoke io.nuvia.tv android.permission.READ_LOGS, puis vérification réelle du droit.",
            classicFallback = "Journaux propres à Nuvia uniquement, bundle diagnostique réduit mais fonctionnel.",
        ),
        PermissionCandidate(
            name = "android.permission.DUMP",
            mechanism = GrantMechanism.ADB_PM_GRANT,
            accessibility = GrantAccessibility.UNVERIFIED,
            justification = "État de services système pour diagnostiquer HOME, entrées TV et audio, sans API cachée.",
            risk = "Sorties volumineuses et parfois sensibles : bornage, anonymisation et aperçu obligatoires.",
            revocation = "adb shell pm revoke io.nuvia.tv android.permission.DUMP, puis vérification réelle du droit.",
            classicFallback = "Capacités publiques DeviceCapabilities et erreurs structurées locales.",
        ),
        PermissionCandidate(
            name = "android.permission.WRITE_SECURE_SETTINGS",
            mechanism = GrantMechanism.ADB_PM_GRANT,
            accessibility = GrantAccessibility.UNVERIFIED,
            justification = "Aucun besoin produit établi à ce stade ; ligne d'étude pour écarter explicitement les usages tentants.",
            risk = "Écriture de réglages sécurisés : surface d'abus élevée, recommandation de ne pas l'accorder sans besoin prouvé et arbitrage architecte.",
            revocation = "adb shell pm revoke io.nuvia.tv android.permission.WRITE_SECURE_SETTINGS, puis vérification réelle du droit.",
            classicFallback = "Écrans de réglages publics résolus par intent, geste utilisateur.",
        ),
        PermissionCandidate(
            name = "android.permission.PACKAGE_USAGE_STATS",
            mechanism = GrantMechanism.ADB_APP_OP,
            accessibility = GrantAccessibility.UNVERIFIED,
            justification = "Statistiques d'usage pour trier les applications récentes, si le produit le retient un jour.",
            risk = "Historique d'usage de l'utilisateur : consentement renforcé, traitement local uniquement.",
            revocation = "adb shell appops set io.nuvia.tv GET_USAGE_STATS ignore, puis vérification AppOps.",
            classicFallback = "Ordre manuel, favoris et récents propres à Nuvia.",
        ),
        PermissionCandidate(
            name = "android.permission.SYSTEM_ALERT_WINDOW",
            mechanism = GrantMechanism.ADB_APP_OP,
            accessibility = GrantAccessibility.UNVERIFIED,
            justification = "Aucun besoin établi pour un lanceur HOME ; ligne d'étude, par défaut écartée.",
            risk = "Superposition d'interface : confusion et abus possibles sur TV.",
            revocation = "adb shell appops set io.nuvia.tv SYSTEM_ALERT_WINDOW ignore, puis vérification AppOps.",
            classicFallback = "Interface HOME normale, notifications système.",
        ),
        PermissionCandidate(
            name = "android.permission.REQUEST_INSTALL_PACKAGES",
            mechanism = GrantMechanism.SYSTEM_ROLE_OR_SETTINGS,
            accessibility = GrantAccessibility.UNVERIFIED,
            justification = "Installation des mises à jour Nuvia avec consentement système, chantier mises à jour, pas un accord ADB silencieux.",
            risk = "Installation d'APK : vérifications taille, SHA-256, package et signature avant proposition, jamais d'installation silencieuse.",
            revocation = "Réglages système, autorisation d'installer des applications inconnues retirée par l'utilisateur.",
            classicFallback = "Téléchargement vérifié puis installation guidée par l'utilisateur.",
        ),
        PermissionCandidate(
            name = "android.permission.BIND_ACCESSIBILITY_SERVICE",
            mechanism = GrantMechanism.NOT_GRANTABLE,
            accessibility = GrantAccessibility.NOT_ACCESSIBLE,
            justification = "Aucune : un service d'accessibilité n'est pas un outil de lanceur et ne se provisionne pas par ADB.",
            risk = "Contrôle d'interface d'autres applications : hors périmètre, refusé par conception.",
            revocation = "Sans objet, jamais accordé.",
            classicFallback = "API publiques, focus D-pad et intents système.",
        ),
        PermissionCandidate(
            name = "android.permission.QUERY_ALL_PACKAGES",
            mechanism = GrantMechanism.SYSTEM_ROLE_OR_SETTINGS,
            accessibility = GrantAccessibility.UNVERIFIED,
            justification = "Catalogue complet seulement si la visibilité ciblée s'avère insuffisante sur un appareil donné, à prouver.",
            risk = "Inventaire complet des applications : justification Play et vie privée, par défaut écartée au profit de la visibilité ciblée.",
            revocation = "Retrait du manifeste, pas un accord runtime.",
            classicFallback = "Visibilité ciblée MAIN et LEANBACK_LAUNCHER, catalogue Android.",
        ),
    )

    fun byName(name: String): PermissionCandidate? = candidates.firstOrNull { it.name == name }
}

/**
 * Garde-fous de session de provisionnement : externe, courte, fermée
 * après usage. Aucun shell distant permanent, aucun service en écoute
 * laissé derrière, aucune reconnexion automatique.
 */
data class ProvisioningSessionPolicy(
    val maxSessionMillis: Long = 15L * 60 * 1000,
    val persistentShellAllowed: Boolean = false,
    val rootAllowed: Boolean = false,
    val autoReconnectAllowed: Boolean = false,
) {
    init {
        require(!persistentShellAllowed) { "shell distant permanent interdit" }
        require(!rootAllowed) { "root interdit" }
        require(!autoReconnectAllowed) { "reconnexion automatique interdite" }
        require(maxSessionMillis > 0) { "durée de session invalide" }
    }
}


/** Refus typés de l'appel produit unique de provisionnement. */
enum class BoundOperationRejection {
    CONSENT_ABSENT,
    CONSENT_CORRUPT,
    CONSENT_UNREADABLE,
    CONSENT_ABSENT_OR_NOT_ACCEPTED,
    CONSENT_REVOKED,
    WRONG_DEVICE,
    WRONG_OPERATION,
    SCOPE_INSUFFICIENT,
    CONSENT_EXPIRED_OR_DURATION_TOO_LONG,
}

sealed interface BoundOperationDecision {
    data object Allowed : BoundOperationDecision
    data class Rejected(val reason: BoundOperationRejection) : BoundOperationDecision
}

/**
 * Appel produit unique de validation liée : appareil, opération,
 * périmètre couvrant explicitement l'opération, expiration bornée
 * à 30 jours et révocation sont vérifiés ensemble, avec refus typé.
 * Aucune validation concurrente plus permissive ne subsiste.
 */
fun ConsentPolicy.evaluateBound(
    consentDeviceId: String, expectedDeviceId: String,
    consentOperationName: String, requestedOperationName: String,
    scope: Collection<String>, grantedAtMillis: Long,
    expiresAtMillis: Long, revoked: Boolean,
    userAccepted: Boolean, nowMillis: Long,
): BoundOperationDecision = when {
    !userAccepted ->
        BoundOperationDecision.Rejected(BoundOperationRejection.CONSENT_ABSENT_OR_NOT_ACCEPTED)
    revoked ->
        BoundOperationDecision.Rejected(BoundOperationRejection.CONSENT_REVOKED)
    consentDeviceId.isBlank() || consentDeviceId != expectedDeviceId ->
        BoundOperationDecision.Rejected(BoundOperationRejection.WRONG_DEVICE)
    consentOperationName != requestedOperationName ->
        BoundOperationDecision.Rejected(BoundOperationRejection.WRONG_OPERATION)
    !scopeCoversOperation(scope, requestedOperationName) ->
        BoundOperationDecision.Rejected(BoundOperationRejection.SCOPE_INSUFFICIENT)
    grantedAtMillis > nowMillis || nowMillis >= expiresAtMillis ||
        expiresAtMillis - grantedAtMillis !in 1L..MAX_CONSENT_MILLIS ->
        BoundOperationDecision.Rejected(
            BoundOperationRejection.CONSENT_EXPIRED_OR_DURATION_TOO_LONG)
    boundConsentValid(
        consentDeviceId, expectedDeviceId, consentOperationName,
        requestedOperationName, scope, grantedAtMillis, expiresAtMillis,
        revoked, userAccepted, nowMillis,
    ) -> BoundOperationDecision.Allowed
    else ->
        BoundOperationDecision.Rejected(BoundOperationRejection.SCOPE_INSUFFICIENT)
}


/**
 * Contrat de stockage du consentement, propriété Diagnostics. Android
 * fournit l'implémentation Android/DataStore derrière ce contrat,
 * UI l'interface de gestion et de révocation, intégration la
 * composition. Aucun secret dans l'enregistrement stocké.
 */
data class StoredConsent(
    val deviceId: String,
    val operationName: String,
    val scope: List<String>,
    val grantedAtMillis: Long,
    val expiresAtMillis: Long,
    val revoked: Boolean = false,
    val userAccepted: Boolean = false,
)

/** Résultat de lecture typé : absent, corrompu ou illisible
 *  conduisent tous au refus, jamais à un consentement supposé.
 *  Aucun détail sensible n'est transporté par ces résultats. */
sealed interface ConsentLoadResult {
    data object Absent : ConsentLoadResult
    data object Corrupt : ConsentLoadResult
    data object Unreadable : ConsentLoadResult
    data class Loaded(val consent: StoredConsent) : ConsentLoadResult
}

/** Stockage du consentement lié. L'implémentation plateforme
 *  adapte DataStore ; ce contrat reste pur et synchrone. */
interface ConsentStore {
    fun load(): ConsentLoadResult
    fun save(consent: StoredConsent)
    fun clear()
}

/**
 * Validation d'un consentement relu depuis le stockage : absent,
 * corrompu, illisible, expiré, révoqué, autre appareil, autre
 * opération, périmètre insuffisant ou durée supérieure à 30 jours
 * sont refusés avec un motif typé.
 */
fun ConsentPolicy.evaluateStored(
    loadResult: ConsentLoadResult,
    expectedDeviceId: String,
    requestedOperationName: String,
    nowMillis: Long,
): BoundOperationDecision = when (loadResult) {
    ConsentLoadResult.Absent ->
        BoundOperationDecision.Rejected(BoundOperationRejection.CONSENT_ABSENT)
    ConsentLoadResult.Corrupt ->
        BoundOperationDecision.Rejected(BoundOperationRejection.CONSENT_CORRUPT)
    ConsentLoadResult.Unreadable ->
        BoundOperationDecision.Rejected(BoundOperationRejection.CONSENT_UNREADABLE)
    is ConsentLoadResult.Loaded -> evaluateBound(
        consentDeviceId = loadResult.consent.deviceId,
        expectedDeviceId = expectedDeviceId,
        consentOperationName = loadResult.consent.operationName,
        requestedOperationName = requestedOperationName,
        scope = loadResult.consent.scope,
        grantedAtMillis = loadResult.consent.grantedAtMillis,
        expiresAtMillis = loadResult.consent.expiresAtMillis,
        revoked = loadResult.consent.revoked,
        userAccepted = loadResult.consent.userAccepted,
        nowMillis = nowMillis,
    )
}
