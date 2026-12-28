// Controller support for the player overlay, ported from the Stremio Community
// shell's gamepad.cpp. The pad is read natively (XInput, in Kotlin) and each
// press arrives here as window.nuvioGamepad.press(name, {lb, rb, repeat}); this
// file only decides what a press means in the player. Most bindings replay the
// overlay's own keyboard shortcuts, so a controller and a keyboard behave the
// same; the held-direction seek is the one thing done differently.
//
// Loaded after controls.js, whose top-level bindings (state, send, activeModal,
// isScrubbing, ...) it shares.
(() => {
  // --- accelerated seek ----------------------------------------------------
  // A tap is the overlay's own ten-second step, but a held direction is someone
  // travelling. So a sustained run turns into one long scrub: playback pauses,
  // the frame follows the target as it moves, and the seek is committed once
  // when the direction is let go - then playback resumes, unless it was already
  // paused before the scrub. The step grows with the length of the run.
  const SEEK_RAMP = [[3, 10], [8, 30], [15, 60]];   // [steps so far, seconds]
  const SEEK_TOP_STEP = 120;
  const SEEK_TAP_MS = 350;      // grace after a release before committing
  const SEEK_IDLE_MS = 900;     // net for a release that never arrives
  const SEEK_PRIME_TAPS = 2;    // first presses use the plain 10s seek
  const SEEK_GESTURE_MS = 650;  // longer than one repeat interval
  const SEEK_BUTTONS = { LEFT: -1, RIGHT: 1, LT: -1, RT: 1 };

  const held = new Set();
  let scrub = null;
  let seekPrimeCount = 0;
  let seekPrimeAt = 0;
  let seekPrimeDir = 0;
  let navMode = false;

  const now = () => (window.performance ? window.performance.now() : Date.now());

  const sendKey = (code, key, extra = {}) => {
    const target = document.activeElement || document.body || document;
    target.dispatchEvent(new KeyboardEvent("keydown", {
      code, key, bubbles: true, cancelable: true, ...extra,
    }));
    target.dispatchEvent(new KeyboardEvent("keyup", {
      code, key, bubbles: true, cancelable: true, ...extra,
    }));
  };

  // A mouse move is what brings the controls back natively; this is the same.
  const wakeControls = () => {
    send("cursorActivity", 0);
    noteChromeActivity(true);
  };

  const seekHeld = () => Object.keys(SEEK_BUTTONS).some(name => held.has(name));

  const formatDelta = ms => {
    const sign = ms < 0 ? "-" : "+";
    return sign + formatTime(Math.abs(ms));
  };

  const scrubStart = () => {
    const durationMs = Math.max(0, Number(state.durationMs) || 0);
    if (!durationMs) return false;
    const startMs = Math.min(durationMs, Math.max(0, Number(state.positionMs) || 0));
    scrub = {
      durationMs,
      startMs,
      target: startMs,
      dir: 0,
      run: 0,
      timer: 0,
      wasPaused: !state.isPlaying,
    };
    if (!scrub.wasPaused) send("gamepadSetPaused", 1);
    isScrubbing = true;
    scrubPositionMs = startMs;
    send("scrubChange", startMs);
    return true;
  };

  const scrubStep = dir => {
    if (scrub.dir !== dir) {
      scrub.dir = dir;
      scrub.run = 0;
    }
    let stepSeconds = SEEK_TOP_STEP;
    for (const [runs, seconds] of SEEK_RAMP) {
      if (scrub.run < runs) {
        stepSeconds = seconds;
        break;
      }
    }
    scrub.run += 1;
    scrub.target = Math.max(0, Math.min(scrub.durationMs, scrub.target + dir * stepSeconds * 1000));
    scrubPositionMs = scrub.target;
    setProgress(scrub.target, scrub.durationMs, state.bufferedPositionMs);
    send("scrubChange", scrub.target);
    // The paused frame follows the target, so you see where you are going.
    send("gamepadPreviewSeek", scrub.target);
    showPlayerToast(`${formatDelta(scrub.target - scrub.startMs)}  ·  ${formatTime(scrub.target)}`);
    noteChromeActivity(true);
    window.clearTimeout(scrub.timer);
    scrub.timer = window.setTimeout(scrubCommit, SEEK_IDLE_MS);
  };

  // A release does not commit outright: another press inside the grace joins
  // the same gesture, so a flurry of taps is still one seek.
  const scrubEnd = () => {
    if (!scrub) return;
    window.clearTimeout(scrub.timer);
    scrub.timer = window.setTimeout(scrubCommit, SEEK_TAP_MS);
  };

  const scrubCommit = () => {
    if (!scrub) return;
    const s = scrub;
    scrub = null;
    window.clearTimeout(s.timer);
    isScrubbing = false;
    state.positionMs = s.target;
    send("scrubFinish", s.target);
    if (!s.wasPaused) send("gamepadSetPaused", 0);
    render();
  };

  const playerSeek = dir => {
    const t = now();
    if (!scrub) {
      if (dir !== seekPrimeDir || t - seekPrimeAt > SEEK_GESTURE_MS) seekPrimeCount = 0;
      seekPrimeDir = dir;
      seekPrimeAt = t;
      seekPrimeCount += 1;
      if (seekPrimeCount <= SEEK_PRIME_TAPS) {
        sendKey(dir < 0 ? "ArrowLeft" : "ArrowRight", dir < 0 ? "ArrowLeft" : "ArrowRight");
        return;
      }
      if (!scrubStart()) {
        sendKey(dir < 0 ? "ArrowLeft" : "ArrowRight", dir < 0 ? "ArrowLeft" : "ArrowRight");
        return;
      }
    }
    scrubStep(dir);
  };

  // --- control-bar nav mode ------------------------------------------------
  // X puts a focus ring on the control bar and the d-pad walks it, instead of
  // seeking and changing volume. X again drops the ring and hides the bar.
  // Up moves the ring to the header buttons (video settings, frame generation,
  // fullscreen, ...) and Down brings it back to the bar.
  // The bar re-applies its ring from focusedActionCommand on every render, so
  // that is cleared while the ring is off the bar and restored when it returns.
  let navLastCommand = "";
  let navZone = "bar";
  let navHeaderId = "";

  const headerButtons = () =>
    Array.from(document.querySelectorAll(".header-actions .header-button"))
      .filter(button => !button.hidden && !button.disabled &&
        (button.offsetWidth > 0 || button.offsetHeight > 0) &&
        window.getComputedStyle(button).display !== "none" &&
        window.getComputedStyle(button).visibility !== "hidden");

  const clearHeaderFocus = () => {
    document.querySelectorAll(".header-actions .header-button.focused")
      .forEach(button => button.classList.remove("focused"));
  };

  const setHeaderFocus = button => {
    if (!button) return false;
    clearHeaderFocus();
    navHeaderId = button.id || "";
    button.classList.add("focused");
    button.focus({ preventScroll: true });
    return true;
  };

  const currentHeaderButton = () => {
    const buttons = headerButtons();
    return buttons.find(button => button.classList.contains("focused")) ||
      buttons.find(button => button.id && button.id === navHeaderId) ||
      buttons[0] || null;
  };

  const focusBar = () => {
    navZone = "bar";
    clearHeaderFocus();
    if (navLastCommand && !focusedActionCommand) focusedActionCommand = navLastCommand;
    return ensureActionFocus({ focus: true });
  };

  const focusHeader = () => {
    const target = currentHeaderButton();
    if (!target) return false;
    navLastCommand = focusedActionCommand || navLastCommand;
    focusedActionCommand = "";
    document.querySelectorAll(".action-pill .action.focused")
      .forEach(button => button.classList.remove("focused"));
    navZone = "header";
    return setHeaderFocus(target);
  };

  // Put the ring back where it was, e.g. after a menu opened from it closes.
  const restoreNavFocus = () => {
    if (navZone === "header" && focusHeader()) return;
    focusBar();
  };

  const moveHeaderFocus = delta => {
    const buttons = headerButtons();
    if (!buttons.length) return focusBar();
    const current = buttons.find(button => button.classList.contains("focused"));
    const index = current ? buttons.indexOf(current) : -1;
    const next = index < 0 ? 0 : Math.max(0, Math.min(buttons.length - 1, index + delta));
    return setHeaderFocus(buttons[next]);
  };

  const setNavMode = (on, { hide = false } = {}) => {
    navMode = on;
    if (on) {
      wakeControls();
      restoreNavFocus();
    } else {
      navLastCommand = focusedActionCommand || navLastCommand;
      focusedActionCommand = "";
      document.querySelectorAll(".action-pill .action.focused")
        .forEach(button => button.classList.remove("focused"));
      clearHeaderFocus();
      if (document.activeElement && document.activeElement.blur) document.activeElement.blur();
      if (hide) setChromeVisibleFromKeyboard(false);
      else focusShortcutRoot();
    }
  };

  // --- volume ----------------------------------------------------------------
  // The keyboard stops at 100%; the pad can boost to the slider's maximum. A
  // held press still stops at 100%, so boosting takes a fresh press.
  const gamepadVolume = (delta, repeat) => {
    const current = typeof state.volumeLevel === "number" && Number.isFinite(state.volumeLevel)
      ? state.volumeLevel
      : 1;
    const atStandardMax = Math.abs(current - standardMaxVolumeLevel) < 1e-6;
    if (delta < 0 || current < standardMaxVolumeLevel - 1e-6 || (atStandardMax && repeat)) {
      sendKeyboardVolume(delta);
      return;
    }
    const next = clampVolumeLevel(Math.round((current + volumeStepLevel) * 100) / 100);
    state.volumeLevel = next;
    preMuteVolumeLevel = next;
    syncVolumeControl();
    showPlayerToast(volumeToastLabel(delta));
    send("volumeChange", next);
  };

  // --- menus -----------------------------------------------------------------
  const modalElement = () => {
    if (isPartyConfirmOpen()) return partyConfirm;
    return fontPickerOpen ? subtitleFontModal : modalByName[activeModal];
  };

  const modalFocusables = modal => Array.from(modal.querySelectorAll(
    'button:not([disabled]):not([hidden]), input:not([disabled]):not([hidden]), [tabindex]:not([tabindex="-1"])',
  )).filter(el => el.offsetWidth > 0 || el.offsetHeight > 0);

  // Nearest focusable in the pressed direction, scored the way the shell's
  // spatial navigation did: distance along the axis, then overhang across it.
  const spatialMove = (modal, direction) => {
    const current = document.activeElement;
    const items = modalFocusables(modal);
    if (!items.length) return false;
    if (!current || !modal.contains(current)) {
      (items.find(el => el.classList.contains("selected")) || items[0]).focus();
      return true;
    }
    // Up and down stay in their own column of the subtitle panel.
    const rail = direction === "up" || direction === "down" ? current.closest(".subtitle-rail") : null;
    const from = current.getBoundingClientRect();
    const fromX = from.left + from.width / 2;
    const fromY = from.top + from.height / 2;
    let best = null;
    let bestScore = Infinity;
    for (const el of items) {
      if (el === current || (rail && !rail.contains(el))) continue;
      const r = el.getBoundingClientRect();
      const x = r.left + r.width / 2;
      const y = r.top + r.height / 2;
      let gap;
      let cross;
      if (direction === "up") { gap = from.top - r.bottom; cross = Math.abs(x - fromX); }
      else if (direction === "down") { gap = r.top - from.bottom; cross = Math.abs(x - fromX); }
      else if (direction === "left") { gap = from.left - r.right; cross = Math.abs(y - fromY); }
      else { gap = r.left - from.right; cross = Math.abs(y - fromY); }
      if (gap < -2) continue;
      const score = Math.max(0, gap) + cross * 3;
      if (score < bestScore) {
        bestScore = score;
        best = el;
      }
    }
    if (!best) return false;
    best.focus();
    best.scrollIntoView({ block: "nearest", inline: "nearest" });
    return true;
  };

  const ARROW_CODES = { UP: "ArrowUp", DOWN: "ArrowDown", LEFT: "ArrowLeft", RIGHT: "ArrowRight" };

  const menuDirection = name => {
    const modal = modalElement();
    if (!modal) return;
    // Audio and speed apply as the selection moves, and episodes/sources use
    // left/right for their filter chips: those already have arrow bindings.
    const ownArrows =
      ((activeModal === "audio" || activeModal === "speed") && (name === "UP" || name === "DOWN")) ||
      ((activeModal === "episodes" || activeModal === "sources") && (name === "LEFT" || name === "RIGHT") &&
        document.querySelector(".filter-chip:not([hidden])"));
    if (ownArrows) {
      sendKey(ARROW_CODES[name], ARROW_CODES[name]);
      return;
    }
    spatialMove(modal, name.toLowerCase());
  };

  const menuActivate = () => {
    const modal = modalElement();
    const current = document.activeElement;
    if (modal && current && modal.contains(current) && typeof current.click === "function") {
      current.click();
      return;
    }
    if (modal) spatialMove(modal, "down");
  };

  // B leaves the player in one press. The keyboard's Escape steps out of
  // fullscreen first; on a pad that is a wasted press, and the app stays
  // fullscreen on the screen B returns to. PiP still exits on B, as there is
  // no back in the floating window.
  const leavePlayer = () => {
    if (state.isInPip) {
      sendKey("Escape", "Escape");
      return;
    }
    clearSpaceHoldTimerAndStopSpeedBoost();
    send("back", 0);
  };

  // --- YouTube embed -------------------------------------------------------
  // YouTube streams play in YouTube's own player (controls.js, youtube-embed.html),
  // so the overlay is hidden and presses go straight to that player:
  // d-pad left/right or LT/RT seek (a held direction speeds up like the scrub),
  // up/down change volume, A/START play or pause, Y/X speed up or down,
  // R3 resets the speed, L3 toggles fullscreen and B leaves.
  let youtubeSeekDir = 0;
  let youtubeSeekRun = 0;
  const youtubeSeekStep = (dir, repeat) => {
    if (!repeat || dir !== youtubeSeekDir) youtubeSeekRun = 0;
    youtubeSeekDir = dir;
    youtubeSeekRun += 1;
    let seconds = 10;
    for (const [steps, step] of SEEK_RAMP) {
      if (youtubeSeekRun > steps) seconds = step;
    }
    return dir * seconds;
  };

  const youtubePress = (name, repeat) => {
    switch (name) {
      case "LEFT": case "RIGHT": case "LT": case "RT":
        youtubeEmbedCommand("seekBy", youtubeSeekStep(SEEK_BUTTONS[name], repeat));
        return;
      case "UP": youtubeEmbedCommand("volumeBy", 5); return;
      case "DOWN": youtubeEmbedCommand("volumeBy", -5); return;
      case "A": case "START": if (!repeat) youtubeEmbedCommand("toggle"); return;
      case "Y": youtubeEmbedCommand("faster"); return;
      case "X": youtubeEmbedCommand("slower"); return;
      case "R3": youtubeEmbedCommand("resetSpeed"); return;
      case "L3": if (!repeat) togglePlayerFullscreen(); return;
      case "B": case "BACK": if (!repeat) leavePlayer(); return;
      default: return;
    }
  };

  // --- bindings --------------------------------------------------------------
  const press =(name, { rb = false, repeat = false } = {}) => {
    held.add(name);
    document.documentElement.classList.add("gamepad-active");
    if (youtubeEmbedActive()) {
      youtubePress(name, repeat);
      return;
    }
    if (scrub && !(name in SEEK_BUTTONS)) scrubCommit();
    if (playbackErrorText()) {
      if (name === "B") leavePlayer();
      else if (name === "A") sendKey("Escape", "Escape");
      return;
    }
    // The frame-generation dropdown: the d-pad walks its options, A picks,
    // B (or X) closes it and leaves the ring on its button.
    if (isFrameGenMenuOpen()) {
      wakeControls();
      switch (name) {
        case "UP": moveFrameGenMenuFocus(-1); return;
        case "DOWN": moveFrameGenMenuFocus(1); return;
        case "A": case "START": activateFrameGenMenuFocus(); if (navMode && !isFrameGenMenuOpen()) restoreNavFocus(); return;
        case "B": case "BACK": case "X": closeFrameGenMenu(); if (navMode) restoreNavFocus(); return;
        default: return;
      }
    }
    const menuOpen = Boolean(activeModal) || isPartyConfirmOpen();
    // Second X: hide the bar without waking it first.
    if (name === "X" && !rb && !menuOpen && navMode) {
      setNavMode(false, { hide: true });
      return;
    }
    wakeControls();

    if (menuOpen) {
      switch (name) {
        case "UP": case "DOWN": case "LEFT": case "RIGHT": menuDirection(name); return;
        case "A": case "START": menuActivate(); return;
        case "B": case "BACK": sendKey("Escape", "Escape"); if (navMode) window.setTimeout(restoreNavFocus, 120); return;
        case "Y": sendKey(rb ? "KeyA" : "KeyS", rb ? "a" : "s"); return;
        case "X": if (rb) sendKey("Backquote", "`"); return;
        default: return;
      }
    }

    switch (name) {
      case "UP":
        if (navMode) {
          if (navZone !== "header") focusHeader();
          return;
        }
        gamepadVolume(1, repeat);
        return;
      case "DOWN":
        if (navMode) {
          if (navZone === "header") focusBar();
          return;
        }
        gamepadVolume(-1, repeat);
        return;
      case "LEFT":
      case "RIGHT":
        if (navMode) {
          if (navZone === "header") moveHeaderFocus(name === "LEFT" ? -1 : 1);
          else moveActionFocus(name === "LEFT" ? -1 : 1);
          return;
        }
        playerSeek(SEEK_BUTTONS[name]);
        return;
      case "LT":
      case "RT":
        playerSeek(SEEK_BUTTONS[name]);
        return;
      case "A":
        if (rb) {
          // RB+A: skip the intro/recap, or take the next-episode card.
          if (state.skipPromptVisible) send("skipInterval", 0);
          else if (state.nextEpisodeVisible && state.nextEpisodePlayable) send("playNextEpisode", 0);
          return;
        }
        if (navMode) {
          const focused = navZone === "header"
            ? headerButtons().find(button => button.classList.contains("focused"))
            : document.querySelector(".action-pill .action.focused");
          if (focused) focused.click();
          else restoreNavFocus();
          return;
        }
        requestPlaybackState("setPlaybackStateQuiet", true);
        return;
      case "START":
        requestPlaybackState("setPlaybackStateQuiet", true);
        return;
      case "B":
        if (navMode) {
          setNavMode(false);
          return;
        }
        leavePlayer();
        return;
      case "X":
        if (rb) sendKey("Backquote", "`");
        else setNavMode(true);
        return;
      case "Y":
        sendKey(rb ? "KeyA" : "KeyS", rb ? "a" : "s");
        return;
      case "BACK":
        // The episode list for a series, the source list otherwise.
        if (episodesButton && !episodesButton.hidden) sendKey("KeyE", "e");
        else sendKey("KeyQ", "q");
        return;
      case "L3":
        togglePlayerFullscreen();
        return;
      case "R3":
        sendKey("Backquote", "`");
        return;
      default:
        return;
    }
  };

  const release = name => {
    held.delete(name);
    if (name in SEEK_BUTTONS && scrub && !seekHeld()) scrubEnd();
  };

  const setActive = on => {
    document.documentElement.classList.toggle("gamepad-active", Boolean(on));
    if (!on) {
      held.clear();
      if (scrub) scrubCommit();
      if (navMode) setNavMode(false);
    }
  };

  window.nuvioGamepad = { press, release, setActive };

  // Ctrl+Q opens the power menu (sleep timer). Keys in the player reach this
  // page rather than the app window, so the shortcut is caught here too.
  document.addEventListener("keydown", event => {
    if (event.code !== "KeyQ" || !event.ctrlKey || event.altKey || event.metaKey || event.shiftKey) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    if (!event.repeat) send("powerMenu", 0);
  }, true);
})();
