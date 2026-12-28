package com.nuvio.app.features.player

internal val PlayerScreenRuntime.subtitleStyle: SubtitleStyleState
    get() = playerSettingsUiState.subtitleStyle

private val PlayerScreenRuntime.subtitlePreferenceItemId: String
    get() = "${playbackSession.videoId}|${activeSeasonNumber ?: -1}|${activeEpisodeNumber ?: -1}"

internal val PlayerScreenRuntime.isAssSubtitleStyleActive: Boolean
    get() {
        if (playerController?.rendersAssNatively != true) return false
        if (useCustomSubtitles) return selectedAddonSubtitle?.formatBadge == SubtitleFormatBadge.ASS
        return subtitleTracks.firstOrNull { it.index == selectedSubtitleIndex }?.formatBadge == SubtitleFormatBadge.ASS
    }

internal val PlayerScreenRuntime.activeSubtitleStyle: SubtitleStyleState
    get() = if (isAssSubtitleStyleActive) playerSettingsUiState.assSubtitleStyle else subtitleStyle

internal val PlayerScreenRuntime.activeAddonSubtitleType: String
    get() = contentType ?: parentMetaType

internal val PlayerScreenRuntime.addonSubtitleFetchKey: String?
    get() = buildAddonSubtitleFetchKey(
        addons = addonsUiState.addons,
        type = activeAddonSubtitleType,
        videoId = activeVideoId,
    )

internal val PlayerScreenRuntime.visibleAddonSubtitles: List<AddonSubtitle>
    get() {
        val filtered = filterAddonSubtitlesForSettings(
            subtitles = addonSubtitles,
            settings = playerSettingsUiState,
        )
        val selectedId = selectedAddonSubtitleId ?: return filtered
        if (filtered.any { it.matchesSelection(selectedId) }) return filtered
        val selectedSub = addonSubtitles.findSelectedAddon(selectedId) ?: return filtered
        return listOf(selectedSub) + filtered
    }

internal val PlayerScreenRuntime.selectedAddonSubtitle: AddonSubtitle?
    get() {
        val selectedId = selectedAddonSubtitleId ?: return null
        return addonSubtitles.findSelectedAddon(selectedId)
            ?: visibleAddonSubtitles.findSelectedAddon(selectedId)
    }

internal fun PlayerScreenRuntime.updateTrackPreference(
    update: (PersistedPlayerTrackPreference) -> PersistedPlayerTrackPreference,
) {
    if (parentMetaId.isBlank()) return
    val current = PlayerTrackPreferenceStorage.load(parentMetaId) ?: PersistedPlayerTrackPreference()
    PlayerTrackPreferenceStorage.save(parentMetaId, update(current))
}

internal fun PlayerScreenRuntime.persistAudioPreference(track: AudioTrack?) {
    isUserExplicitAudioSelection = true
    preferredAudioSelectionApplied = true
    updateTrackPreference { current ->
        current.copy(
            audioLanguage = track?.language,
            audioName = track?.label,
            audioTrackId = track?.id,
        )
    }
}

internal fun PlayerScreenRuntime.persistInternalSubtitlePreference(track: SubtitleTrack?) {
    updateTrackPreference { current ->
        current.copy(
            subtitleType = if (track == null) {
                PersistedSubtitleSelectionType.DISABLED
            } else {
                PersistedSubtitleSelectionType.INTERNAL
            },
            subtitleLanguage = track?.language,
            subtitleName = track?.label,
            subtitleTrackId = track?.id,
            subtitleIsForced = track?.isForced,
            addonSubtitleId = null,
            addonSubtitleUrl = null,
            addonSubtitleItemId = null,
            addonSubtitleAddonName = null,
        )
    }
}

internal fun PlayerScreenRuntime.persistAddonSubtitlePreference(subtitle: AddonSubtitle) {
    updateTrackPreference { current ->
        current.copy(
            subtitleType = PersistedSubtitleSelectionType.ADDON,
            subtitleLanguage = subtitle.language,
            subtitleName = subtitle.display,
            subtitleTrackId = null,
            addonSubtitleId = subtitle.id,
            addonSubtitleUrl = subtitle.url,
            addonSubtitleItemId = subtitlePreferenceItemId,
            addonSubtitleAddonName = subtitle.addonName,
            subtitleIsForced = null,
        )
    }
}

internal fun PlayerScreenRuntime.restorePersistedTrackPreferenceIfNeeded(): Boolean {
    if (trackPreferenceRestoreApplied) return true
    // A pending carry-over describes the selection playing right now; it wins over the stored
    // preference (same ordering as NuvioTV).
    if (pendingEngineSwitchTrackPreference?.sourceIdentity == activePlaybackIdentity) return true
    val preference = PlayerTrackPreferenceStorage.load(parentMetaId)
    if (preference == null) {
        trackPreferenceRestoreApplied = true
        return true
    }

    restorePersistedAudioPreference(preference)

    when (preference.subtitleType) {
        PersistedSubtitleSelectionType.DISABLED -> {
            playerController?.selectSubtitleTrack(-1)
            selectedSubtitleIndex = -1
            selectedAddonSubtitleId = null
            useCustomSubtitles = false
            preferredSubtitleSelectionApplied = true
            isUserExplicitSubtitleSelection = true
        }
        PersistedSubtitleSelectionType.INTERNAL -> {
            if (subtitleTracks.isEmpty()) {
                // Not listed yet: hold the automatic pick back for a moment, and keep the restore open so
                // the remembered track still wins if it is listed later.
                return !isWaitingForEmbeddedSubtitles()
            }
            if (!isUserExplicitSubtitleSelection) {
                val restoredSubtitleIndex = findPersistedSubtitleTrackIndex(subtitleTracks, preference)
                if (restoredSubtitleIndex >= 0) {
                    if (useCustomSubtitles) {
                        playerController?.clearExternalSubtitleAndSelect(restoredSubtitleIndex)
                    } else {
                        playerController?.selectSubtitleTrack(restoredSubtitleIndex)
                    }
                    selectedSubtitleIndex = restoredSubtitleIndex
                    selectedAddonSubtitleId = null
                    useCustomSubtitles = false
                    preferredSubtitleSelectionApplied = true
                    isUserExplicitSubtitleSelection = true
                }
            }
        }
        PersistedSubtitleSelectionType.ADDON -> {
            if (!isUserExplicitSubtitleSelection) {
                val storedItemId = preference.addonSubtitleItemId?.trim()
                val belongsToCurrentItem = storedItemId.isNullOrBlank() || storedItemId == subtitlePreferenceItemId
                val persistedUrl = persistedAddonSubtitleUrlForItem(
                    preference = preference,
                    itemId = subtitlePreferenceItemId,
                )
                if (belongsToCurrentItem && persistedUrl != null) {
                    selectedAddonSubtitleId = preference.addonSubtitleId ?: persistedUrl
                    selectedSubtitleIndex = -1
                    useCustomSubtitles = true
                    if (!maybeAutoSyncRestoredSubtitleAtStart(persistedUrl)) {
                        playerController?.setSubtitleUri(persistedUrl)
                    }
                    preferredSubtitleSelectionApplied = true
                    isUserExplicitSubtitleSelection = true
                } else {
                    // Another episode: its URL differs, so look for the same add-on and language in this
                    // episode's list, and wait for that list before anything else is picked.
                    val fetchKey = addonSubtitleFetchKey.takeUnless {
                        activeSourceUrl.startsWith("file:") && externalSubtitles.isNotEmpty()
                    }
                    val fetchedKey = autoFetchedAddonSubtitlesForKey?.removeSuffix("|p2p")
                    if (fetchKey != null && fetchedKey != fetchKey && !isNetworkOffline()) return false

                    val subtitle = findPersistedAddonSubtitle(addonSubtitles, preference)
                    val canRestoreWhileLoading = subtitle != null && (
                        subtitle.url == preference.addonSubtitleUrl ||
                            preference.addonSubtitleAddonName.isNullOrBlank() ||
                            subtitle.addonName.equals(preference.addonSubtitleAddonName, ignoreCase = true)
                        )
                    if (isLoadingAddonSubtitles && !canRestoreWhileLoading) return false
                    if (subtitle != null) {
                        selectedAddonSubtitleId = subtitle.selectionKey
                        selectedSubtitleIndex = -1
                        useCustomSubtitles = true
                        if (!maybeAutoSyncRestoredSubtitleAtStart(subtitle.url)) {
                            playerController?.setSubtitleUri(subtitle.url)
                        }
                        preferredSubtitleSelectionApplied = true
                        isUserExplicitSubtitleSelection = true
                    } else {
                        selectedAddonSubtitleId = null
                        selectedSubtitleIndex = -1
                        useCustomSubtitles = false
                    }
                }
            }
        }
    }

    trackPreferenceRestoreApplied = audioTracks.isNotEmpty() ||
        (preference.audioTrackId.isNullOrBlank() && preference.audioLanguage.isNullOrBlank() &&
            preference.audioName.isNullOrBlank())
    return true
}

internal fun PlayerScreenRuntime.refreshTracks() {
    val ctrl = playerController ?: return
    val previousAudioIndex = selectedAudioIndex
    audioTracks = ctrl.getAudioTracks()
    subtitleTracks = ctrl.getSubtitleTracks()
    val selectedAudio = audioTracks.firstOrNull { it.isSelected }
    if (selectedAudio != null) selectedAudioIndex = selectedAudio.index
    val selectedSub = subtitleTracks.firstOrNull { it.isSelected }
    if (selectedSub != null && !useCustomSubtitles) selectedSubtitleIndex = selectedSub.index
    if (!playbackSnapshot.isLoading) {
        hasScannedTextTracksOnce = true
    }

    if (selectedAudioIndex != previousAudioIndex && !isUserExplicitSubtitleSelection) {
        preferredSubtitleSelectionApplied = false
    }

    val subtitlePreferenceReady = restorePersistedTrackPreferenceIfNeeded()

    val preferredAudioTargets = preferredAudioLanguageTargets

    applyPreferredAudioTrack(preferredAudioTargets)

    if (subtitlePreferenceReady && (preferredAudioSelectionApplied || audioTracks.isEmpty())) {
        tryAutoSelectPreferredSubtitleFromAvailableTracks(preferredAudioTargets)
    }

    // The engine may have just switched: restore the selection captured before the switch.
    applyPendingEngineSwitchTrackPreference()
}

/** The engine can start playback before it lists the embedded subtitles, so an empty list is not final at first. */
private fun PlayerScreenRuntime.isWaitingForEmbeddedSubtitles(): Boolean {
    if (subtitleTracks.isNotEmpty()) return false
    if (!hasScannedTextTracksOnce) return true
    val waitingSince = embeddedSubtitleWaitMark ?: trackClock.markNow().also { embeddedSubtitleWaitMark = it }
    return waitingSince.elapsedNow() < embeddedSubtitleWait
}

private fun SubtitleAutoSelectionPlan.targetPosition(track: SubtitleTrack): Int {
    val trackVariant = SubtitleLanguageMatching.detectTrackLanguageVariant(
        language = track.language,
        name = track.label,
        trackId = track.id,
    )
    return targets.indexOfFirst { target ->
        trackVariant == SubtitleLanguageMatching.normalizeLanguageCode(target) ||
            SubtitleLanguageMatching.matchesLanguageCode(trackVariant, target)
    }
}

/** True when [candidate] should replace the automatic choice made before it was listed. */
private fun PlayerScreenRuntime.embeddedSubtitleOutranksCurrent(
    candidate: SubtitleTrack,
    plan: SubtitleAutoSelectionPlan,
): Boolean {
    fun rank(position: Int) = if (position >= 0) position else plan.targets.size
    val candidateRank = rank(plan.targetPosition(candidate))
    val currentTrack = subtitleTracks.firstOrNull { it.index == selectedSubtitleIndex }
    if (selectedAddonSubtitleId == null && currentTrack != null) {
        return candidateRank < rank(plan.targetPosition(currentTrack))
    }
    val addonLanguage = selectedAddonSubtitle?.language ?: return true
    // Embedded subtitles win over an add-on in the same language.
    return candidateRank <= rank(
        plan.targets.indexOfFirst { SubtitleLanguageMatching.matchesLanguageCode(addonLanguage, it) },
    )
}

private fun PlayerScreenRuntime.tryAutoSelectPreferredSubtitleFromAvailableTracks(
    preferredAudioTargets: List<String>,
) {
    if (isUserExplicitSubtitleSelection) return

    val preferredSubtitleLanguage = normalizeLanguageCode(
        playerSettingsUiState.preferredSubtitleLanguage,
    )
    val preferredSubtitleTargets = if (
        preferredSubtitleLanguage == SubtitleLanguageOption.NONE ||
        preferredSubtitleLanguage == SubtitleLanguageOption.FORCED
    ) {
        emptyList()
    } else {
        resolvePreferredSubtitleLanguageTargets(
            preferredSubtitleLanguage = playerSettingsUiState.preferredSubtitleLanguage,
            secondaryPreferredSubtitleLanguage = playerSettingsUiState.secondaryPreferredSubtitleLanguage,
            deviceLanguages = DeviceLanguagePreferences.preferredLanguageCodes(),
        )
    }
    val selectedAudioTrack = audioTracks.firstOrNull { track -> track.index == selectedAudioIndex }
        ?: audioTracks.firstOrNull { it.isSelected }
    val selectionPlan = resolveSubtitleAutoSelectionPlan(
        selectedAudioTrack = selectedAudioTrack,
        preferredAudioTargets = preferredAudioTargets,
        preferredSubtitleTargets = preferredSubtitleTargets,
        useForcedSubtitles = subtitleStyle.useForcedSubtitles,
    )
    val internalIndex = selectionPlan?.let { plan ->
        findPreferredSubtitleTrackIndex(
            tracks = subtitleTracks,
            targets = plan.targets,
            mode = plan.mode,
            selectedAudioTrack = selectedAudioTrack,
        )
    } ?: -1
    val lateEmbeddedSubtitleWins = selectionPlan != null && internalIndex >= 0 &&
        embeddedSubtitleOutranksCurrent(subtitleTracks[internalIndex], selectionPlan)
    if (preferredSubtitleSelectionApplied && !lateEmbeddedSubtitleWins) {
        // Addon subtitles can arrive after the first pass settled on a lower-ranked language or on none;
        // run the selection again when one ranks higher than the current choice.
        fun targetRank(language: String?): Int {
            if (language == null) return Int.MAX_VALUE
            val rank = preferredSubtitleTargets.indexOfFirst { target ->
                SubtitleLanguageMatching.matchesLanguageCode(language, target)
            }
            return if (rank >= 0) rank else Int.MAX_VALUE
        }
        val currentSelectedLang = when {
            selectedAddonSubtitle != null -> selectedAddonSubtitle?.language
            selectedSubtitleIndex >= 0 -> subtitleTracks.firstOrNull { it.index == selectedSubtitleIndex }?.language
            else -> null
        }
        val currentRank = targetRank(currentSelectedLang)
        val bestAddonRank = addonSubtitles
            .filter { !subtitleStyle.useForcedSubtitles || !addonSubtitleIsForced(it) }
            .minOfOrNull { targetRank(it.language) } ?: Int.MAX_VALUE
        if (bestAddonRank >= currentRank) return
        // Wait for the full addon list unless it already holds a primary-language subtitle.
        if (isLoadingAddonSubtitles && bestAddonRank > 0) return
    }

    if (selectionPlan == null) {
        disableAutomaticSubtitleSelection()
        return
    }
    if (selectionPlan.targets.isEmpty()) {
        disableAutomaticSubtitleSelection()
        preferredSubtitleSelectionApplied = true
        return
    }

    if (internalIndex >= 0 && hasScannedTextTracksOnce) {
        val matchedTargetPosition = selectionPlan.targetPosition(subtitleTracks[internalIndex])
        if (matchedTargetPosition > 0 && isLoadingAddonSubtitles) {
            return
        }
        if (matchedTargetPosition > 0 && !isLoadingAddonSubtitles) {
            val primaryAddonMatch = addonSubtitles.firstOrNull { subtitle ->
                SubtitleLanguageMatching.matchesLanguageCode(subtitle.language, selectionPlan.targets.first())
            }
            if (primaryAddonMatch != null) {
                preferredSubtitleSelectionApplied = true
                selectedAddonSubtitleId = primaryAddonMatch.selectionKey
                selectedSubtitleIndex = -1
                useCustomSubtitles = true
                if (!maybeAutoSyncPreferredSubtitleAtStart(primaryAddonMatch)) { // AutoSync hook
                    playerController?.setSubtitleUri(primaryAddonMatch.url)
                }
                return
            }
        }
        preferredSubtitleSelectionApplied = true
        if (selectedSubtitleIndex != internalIndex || selectedAddonSubtitleId != null) {
            if (useCustomSubtitles) {
                playerController?.clearExternalSubtitleAndSelect(internalIndex)
            } else {
                playerController?.selectSubtitleTrack(internalIndex)
            }
            selectedSubtitleIndex = internalIndex
            selectedAddonSubtitleId = null
            useCustomSubtitles = false
        }
        return
    }

    if (!preferredSubtitleSelectionApplied && isWaitingForEmbeddedSubtitles()) return

    if (selectionPlan.mode == SubtitleAutoSelectionMode.FORCED_ONLY) {
        val requiredForcedTarget = selectionPlan.targets.firstOrNull() ?: return
        if (!hasScannedTextTracksOnce) return
        if (isLoadingAddonSubtitles) {
            val currentTrack = subtitleTracks.firstOrNull { it.index == selectedSubtitleIndex }
            // The player may auto-select another language's forced track; keep only the wanted one.
            val keepCurrentTrack = currentTrack != null && currentTrack.isForced &&
                subtitleTrackMatchesLanguage(currentTrack, requiredForcedTarget)
            if (currentTrack != null && !keepCurrentTrack) {
                disableAutomaticSubtitleSelection()
            }
            return
        }
        val forcedAddonMatch = if (selectedAudioTrack != null) {
            addonSubtitles.firstOrNull { subtitle ->
                addonSubtitleIsForced(subtitle) &&
                    addonSubtitleMatchesLanguage(subtitle, requiredForcedTarget) &&
                    addonSubtitleMatchesSelectedAudioLanguage(subtitle, selectedAudioTrack)
            }
        } else {
            null
        }
        preferredSubtitleSelectionApplied = true
        if (forcedAddonMatch != null) {
            selectedAddonSubtitleId = forcedAddonMatch.selectionKey
            selectedSubtitleIndex = -1
            useCustomSubtitles = true
            playerController?.setSubtitleUri(forcedAddonMatch.url)
        } else {
            disableAutomaticSubtitleSelection()
        }
        return
    }

    val selectedAddon = selectedAddonSubtitle
    val selectedAddonMatchesTarget = selectedAddon != null &&
        (!subtitleStyle.useForcedSubtitles || !addonSubtitleIsForced(selectedAddon)) &&
        selectionPlan.targets.any { target ->
            SubtitleLanguageMatching.matchesLanguageCode(selectedAddon.language, target)
        }
    if (selectedAddonMatchesTarget && selectedAddon != null) {
        val selectedMatchesPrimary = SubtitleLanguageMatching.matchesLanguageCode(
            selectedAddon.language,
            selectionPlan.targets.first(),
        )
        if (selectedMatchesPrimary) {
            preferredSubtitleSelectionApplied = true
            maybeAutoSyncPreferredSubtitleAtStart(selectedAddon) // AutoSync hook
            return
        }
    }

    if (!hasScannedTextTracksOnce) return
    if (playbackSnapshot.isLoading) return

    val addonMatch = if (isLoadingAddonSubtitles) null else selectionPlan.targets.firstNotNullOfOrNull { target ->
        addonSubtitles.firstOrNull { subtitle ->
            (!subtitleStyle.useForcedSubtitles || !addonSubtitleIsForced(subtitle)) &&
                SubtitleLanguageMatching.matchesLanguageCode(subtitle.language, target)
        }
    }
    if (addonMatch != null) {
        preferredSubtitleSelectionApplied = true
        if (addonMatch.selectionKey == selectedAddonSubtitleId) return
        selectedAddonSubtitleId = addonMatch.selectionKey
        selectedSubtitleIndex = -1
        useCustomSubtitles = true
        if (!maybeAutoSyncPreferredSubtitleAtStart(addonMatch)) { // AutoSync hook
            playerController?.setSubtitleUri(addonMatch.url)
        }
    } else if (!preferredSubtitleSelectionApplied) {
        disableAutomaticSubtitleSelection()
        // Slower add-ons may still return a match, so only finish once loading is done.
        preferredSubtitleSelectionApplied = !isLoadingAddonSubtitles
    }
}

private fun PlayerScreenRuntime.disableAutomaticSubtitleSelection() {
    if (selectedSubtitleIndex != -1 || subtitleTracks.any { it.isSelected }) {
        playerController?.selectSubtitleTrack(-1)
    }
    selectedSubtitleIndex = -1
    selectedAddonSubtitleId = null
    useCustomSubtitles = false
}
