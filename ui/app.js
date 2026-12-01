// TPlayer — front-end logic. Talks to the mpv backend through Tauri commands/events.
(() => {
  "use strict";

  const tauri = window.__TAURI__;
  const invoke = tauri ? tauri.core.invoke : async () => null;
  const listen = tauri ? tauri.event.listen : async () => () => {};
  const appWindow = tauri ? tauri.window.getCurrentWindow() : null;

  const $ = (id) => document.getElementById(id);
  const body = document.body;

  // ---------------------------------------------------------------- settings

  const DEFAULTS = { lang: "en", theme: "auto", quality: "best", hwdec: true, clickPause: true, cookies: "", volume: 100 };
  const settings = { ...DEFAULTS };
  try {
    Object.assign(settings, JSON.parse(localStorage.getItem("tplayer.settings") || "{}"));
  } catch { /* storage unavailable: defaults are fine */ }
  if (!window.I18N[settings.lang]) settings.lang = "en";

  function saveSettings() {
    try {
      localStorage.setItem("tplayer.settings", JSON.stringify(settings));
    } catch { /* ignore */ }
  }

  // ---------------------------------------------------------------- i18n

  function t(key) {
    return window.I18N[settings.lang][key] ?? window.I18N.en[key] ?? key;
  }

  function applyLanguage() {
    document.documentElement.lang = settings.lang;
    document.querySelectorAll("[data-i18n]").forEach((el) => (el.textContent = t(el.dataset.i18n)));
    document.querySelectorAll("[data-i18n-title]").forEach((el) => (el.title = t(el.dataset.i18nTitle)));
    document.querySelectorAll("[data-i18n-placeholder]").forEach((el) => (el.placeholder = t(el.dataset.i18nPlaceholder)));
    render();
    renderPlaylist();
    renderBackendError();
  }

  function applyTheme() {
    if (settings.theme === "auto") delete document.documentElement.dataset.theme;
    else document.documentElement.dataset.theme = settings.theme;
    document.querySelectorAll("#set-theme button").forEach((b) => b.classList.toggle("active", b.dataset.value === settings.theme));
  }

  // ---------------------------------------------------------------- player state

  const state = {
    backend: "starting",
    idle: true,
    loading: false,
    buffering: false,
    pause: true,
    eof: false,
    time: 0,
    duration: 0,
    cache: 0,
    volume: settings.volume,
    mute: false,
    speed: 1,
    title: "",
    metadata: {},
    tracks: [],
    playlist: [],
    fullscreen: false,
  };

  const mpv = (...args) => invoke("mpv", { args });
  const setProp = (name, value) => mpv("set_property", name, value);

  const OBSERVED = [
    "idle-active", "pause", "eof-reached", "time-pos", "duration", "demuxer-cache-time",
    "volume", "mute", "speed", "media-title", "metadata", "track-list", "playlist", "paused-for-cache",
    "dwidth", "dheight",
  ];

  // The window takes the shape of the video, so the picture reaches its edges.
  const video = { width: 0, height: 0 };
  let fitTimer;
  let lastFit = "";
  function fitWindowToVideo() {
    clearTimeout(fitTimer);
    fitTimer = setTimeout(() => {
      const { width, height } = video;
      if (!width || !height || state.idle || state.fullscreen || body.classList.contains("maximized")) return;
      // For an audio file the "video" is its cover art: the window takes the cover's shape,
      // at a more modest size than a film would get.
      const track = state.tracks.find((tr) => tr.type === "video" && tr.selected);
      if (!track) return;
      const key = `${width}x${height}`;
      if (key === lastFit) return;
      lastFit = key;
      invoke("fit_window", { width, height, cover: !!track.albumart });
    }, 150);
  }

  // HLS (m3u8) formats are preferred: YouTube answers "403 Forbidden" for most of its
  // plain https formats when they are fetched by a player instead of a browser.
  const QUALITY = (q) => {
    const h = q === "best" ? "" : `[height<=?${q}]`;
    const hls = "[protocol*=m3u8]";
    return [
      `bestvideo${h}${hls}+bestaudio${hls}`,
      `best${h}${hls}`,
      `bestvideo${h}+bestaudio`,
      `best${h}`,
      "best",
    ].join("/");
  };

  // yt-dlp can sign in with the cookies of a browser (age-restricted or members-only videos).
  function applyCookies() {
    setProp("ytdl-raw-options", settings.cookies ? `cookies-from-browser=${settings.cookies}` : "");
  }

  let started = false;
  async function onBackendReady() {
    if (started) return;
    started = true;
    state.backend = "ready";
    OBSERVED.forEach((name, i) => mpv("observe_property", i + 1, name));
    setProp("volume", settings.volume);
    setProp("hwdec", settings.hwdec ? "auto-safe" : "no");
    setProp("ytdl-format", QUALITY(settings.quality));
    applyCookies();
    audioExtensions = new Set((await invoke("audio_extensions")) || []);
    renderPlaylist();
    const files = await invoke("startup_files");
    if (files && files.length) openItems(files);
  }

  function onMpvEvent(msg) {
    switch (msg.event) {
      case "property-change":
        onProperty(msg.name, msg.data);
        break;
      case "start-file":
        state.loading = true;
        state.eof = false;
        render();
        break;
      case "file-loaded":
      case "playback-restart":
        state.loading = false;
        render();
        break;
      case "end-file":
        state.loading = false;
        if (msg.reason === "error") toast(t("err.open"));
        render();
        break;
    }
  }

  function onProperty(name, data) {
    switch (name) {
      case "idle-active": state.idle = data !== false; if (state.idle) resetMedia(); break;
      case "pause": state.pause = !!data; break;
      case "eof-reached": state.eof = !!data; break;
      case "time-pos": state.time = data || 0; renderTime(); return;
      case "duration": state.duration = data || 0; break;
      case "demuxer-cache-time": state.cache = data || 0; renderTime(); return;
      case "volume": state.volume = Math.round(data ?? 100); settings.volume = state.volume; saveSettings(); break;
      case "mute": state.mute = !!data; break;
      case "speed": state.speed = data || 1; break;
      case "media-title": state.title = data || ""; break;
      case "metadata": state.metadata = data || {}; break;
      case "track-list": state.tracks = data || []; fitWindowToVideo(); break;
      case "dwidth": video.width = data || 0; if (!data) lastFit = ""; fitWindowToVideo(); return;
      case "dheight": video.height = data || 0; if (!data) lastFit = ""; fitWindowToVideo(); return;
      case "playlist": state.playlist = data || []; renderPlaylist(); break;
      case "paused-for-cache": state.buffering = !!data; break;
    }
    render();
  }

  function resetMedia() {
    Object.assign(state, { time: 0, duration: 0, cache: 0, title: "", metadata: {}, tracks: [], loading: false, eof: false });
  }

  // ---------------------------------------------------------------- actions

  const isUrl = (item) => /^[a-z][a-z0-9+.-]*:\/\//i.test(item);

  async function openItems(items, append = false) {
    if (!items.length) return;

    // A single local file brings its whole folder into the playlist,
    // in folder order, with playback starting from the chosen file.
    if (!append && items.length === 1 && !isUrl(items[0])) {
      const folder = await invoke("folder_media", { path: items[0] }).catch(() => null);
      if (folder && folder.files.length > 1) {
        const { files, index } = folder;
        mpv("loadfile", files[index], "replace");
        files.forEach((file, i) => {
          if (i < index) mpv("loadfile", file, "insert-at", i);
          else if (i > index) mpv("loadfile", file, "append");
        });
        setProp("pause", false);
        state.loading = true;
        render();
        return;
      }
    }

    items.forEach((item, i) => mpv("loadfile", item, append || i > 0 ? "append-play" : "replace"));
    if (!append) {
      setProp("pause", false);
      state.loading = true;
      render();
    }
  }

  async function pickFiles(append = false) {
    const labels = [t("filter.media"), t("filter.video"), t("filter.audio"), t("filter.all")];
    const files = await invoke("pick_media", { labels });
    if (files && files.length) openItems(files, append);
  }

  async function pickSubtitle() {
    const file = await invoke("pick_subtitle", { label: t("filter.subs") });
    if (file) mpv("sub-add", file, "select");
  }

  function togglePlay() {
    if (state.idle) return;
    if (state.eof) {
      mpv("seek", 0, "absolute");
      setProp("pause", false);
    } else {
      setProp("pause", !state.pause);
    }
  }

  function seekBy(seconds) {
    if (!state.idle && state.duration) mpv("seek", seconds, "relative");
  }

  function changeVolume(delta) {
    setProp("volume", Math.max(0, Math.min(100, state.volume + delta)));
    if (delta > 0 && state.mute) setProp("mute", false);
  }

  async function setFullscreen(on) {
    state.fullscreen = on;
    body.classList.toggle("fullscreen", on);
    $("btn-fullscreen").title = t(on ? "exitFullscreen" : "fullscreen");
    if (appWindow) await appWindow.setFullscreen(on);
  }

  // ---------------------------------------------------------------- rendering

  function fmt(seconds) {
    seconds = Math.max(0, Math.floor(seconds || 0));
    const h = Math.floor(seconds / 3600);
    const m = Math.floor((seconds % 3600) / 60);
    const s = String(seconds % 60).padStart(2, "0");
    return h ? `${h}:${String(m).padStart(2, "0")}:${s}` : `${m}:${s}`;
  }

  function baseName(path) {
    if (/^[a-z][a-z0-9+.-]*:\/\//i.test(path)) return path.replace(/^[a-z][a-z0-9+.-]*:\/\/(www\.)?/i, "");
    return path.split(/[\\/]/).pop() || path;
  }

  function meta(key) {
    const found = Object.keys(state.metadata).find((k) => k.toLowerCase() === key);
    return found ? state.metadata[found] : "";
  }

  let dragSeek = null; // ratio while the user drags the seek bar

  function renderTime() {
    const live = isLive();
    const ratio = dragSeek ?? (state.duration ? Math.min(1, state.time / state.duration) : 0);
    $("seek-fill").style.width = `${ratio * 100}%`;
    $("seek-thumb").style.left = `${ratio * 100}%`;
    $("seek-buffer").style.width = state.duration ? `${Math.min(1, state.cache / state.duration) * 100}%` : "0";
    $("time-current").textContent = fmt(dragSeek != null ? dragSeek * state.duration : state.time);
    $("time-total").textContent = live ? "" : fmt(state.duration);
  }

  function isLive() {
    return !state.idle && !state.loading && !state.duration && state.tracks.length > 0;
  }

  let lastTitle = null;
  function render() {
    const playing = !state.idle && !state.pause && !state.eof;
    const audioOnly = !state.idle && state.tracks.length > 0 && !state.tracks.some((tr) => tr.type === "video");

    body.classList.toggle("idle", state.idle);
    body.classList.toggle("playing", playing);
    body.classList.toggle("loading", state.loading || state.buffering);
    body.classList.toggle("audio-only", audioOnly);
    body.classList.toggle("muted", state.mute || state.volume === 0);
    body.classList.toggle("live", isLive());

    const title = state.idle ? "" : state.title || "";
    $("title").textContent = title || "TPlayer";
    if (title !== lastTitle) {
      lastTitle = title;
      if (appWindow) appWindow.setTitle(title ? `${title} — TPlayer` : "TPlayer").catch(() => {});
    }

    $("audio-title").textContent = meta("title") || title;
    $("audio-artist").textContent = [meta("artist"), meta("album")].filter(Boolean).join(" — ");

    $("btn-play").title = t(playing ? "pause" : "play");
    $("btn-mute").title = t(state.mute ? "unmute" : "mute");

    const volume = $("volume");
    if (document.activeElement !== volume || !volumeDragging) volume.value = state.volume;
    volume.style.setProperty("--p", `${state.mute ? 0 : state.volume}%`);

    const speed = Number(state.speed.toFixed(2));
    $("btn-speed").textContent = `${speed}×`;
    $("btn-speed").classList.toggle("active", speed !== 1);

    const pos = state.playlist.findIndex((e) => e.current);
    $("btn-prev").disabled = pos <= 0;
    $("btn-next").disabled = pos < 0 || pos >= state.playlist.length - 1;

    $("btn-subs").classList.toggle("active", state.tracks.some((tr) => tr.type === "sub" && tr.selected));

    renderTime();
    scheduleHide();
  }

  function renderPlaylist() {
    const list = $("playlist");
    list.textContent = "";

    // Two sections, "Video" and "Audio"; every row keeps its real playlist index.
    const groups = { video: [], audio: [] };
    state.playlist.forEach((entry, index) => groups[kindOf(entry.filename || "")].push({ entry, index }));
    for (const kind of ["video", "audio"]) {
      if (!groups[kind].length) continue;
      const header = document.createElement("li");
      header.className = "section";
      header.textContent = `${t(kind === "video" ? "filter.video" : "filter.audio")} · ${groups[kind].length}`;
      list.append(header);
      groups[kind].forEach(({ entry, index }, position) => addPlaylistRow(list, entry, index, position + 1));
    }
    $("sidebar").classList.toggle("empty", state.playlist.length === 0);
  }

  function addPlaylistRow(list, entry, index, number) {
    {
      const li = document.createElement("li");
      li.classList.toggle("current", !!entry.current);

      const idx = document.createElement("span");
      idx.className = "idx";
      idx.textContent = number;

      const name = document.createElement("span");
      name.className = "name";
      name.textContent = entry.title || baseName(entry.filename || "");
      name.title = entry.filename || "";

      const remove = document.createElement("button");
      remove.className = "remove";
      remove.title = t("playlist.remove");
      remove.innerHTML = '<svg viewBox="0 0 24 24"><path d="M6.5 6.5l11 11M17.5 6.5l-11 11"/></svg>';
      remove.addEventListener("click", (e) => {
        e.stopPropagation();
        mpv("playlist-remove", index);
      });

      li.append(idx, name, remove);
      li.addEventListener("click", () => {
        mpv("playlist-play-index", index);
        setProp("pause", false);
      });
      list.append(li);
    }
  }

  // Audio or video, judged by the file extension (links count as video).
  let audioExtensions = new Set();
  function kindOf(filename) {
    if (isUrl(filename)) return "video";
    const ext = (filename.split(/[\\/]/).pop().split(".").pop() || "").toLowerCase();
    return audioExtensions.has(ext) ? "audio" : "video";
  }

  function renderBackendError() {
    const el = $("backend-error");
    const failed = state.backend === "missing" || state.backend === "exited";
    el.hidden = !failed;
    if (failed) el.textContent = t(state.backend === "missing" ? "err.missing" : "err.exited");
  }

  let toastTimer;
  function toast(text) {
    const el = $("toast");
    el.textContent = text;
    el.hidden = false;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => (el.hidden = true), 4500);
  }

  // ---------------------------------------------------------------- auto-hide

  let hideTimer;
  let overHud = false;

  function overlayOpen() {
    return !$("menu").hidden || !$("backdrop").hidden || body.classList.contains("sidebar-open");
  }

  // Hides/shows the overlays; subtitles are lifted above the control panel while it is visible.
  let uiHidden = null;
  function setUiHidden(hidden) {
    body.classList.toggle("ui-hidden", hidden);
    if (hidden === uiHidden) return;
    uiHidden = hidden;
    setProp("sub-pos", hidden ? 100 : 82);
  }

  function showUi() {
    setUiHidden(false);
    scheduleHide();
  }

  function scheduleHide() {
    clearTimeout(hideTimer);
    const canHide =
      body.classList.contains("playing") && !body.classList.contains("audio-only") && !overHud && !overlayOpen() && dragSeek == null;
    if (!canHide) {
      setUiHidden(false);
      return;
    }
    hideTimer = setTimeout(() => setUiHidden(true), 2600);
  }

  // ---------------------------------------------------------------- popover menu

  function closeMenu() {
    $("menu").hidden = true;
    scheduleHide();
  }

  function showMenu(anchor, items) {
    const menu = $("menu");
    if (!menu.hidden && menu.anchor === anchor) return closeMenu();
    menu.anchor = anchor;
    menu.textContent = "";

    for (const item of items) {
      if (item.separator) {
        const sep = document.createElement("div");
        sep.className = "sep";
        menu.append(sep);
        continue;
      }
      const row = document.createElement("button");
      row.className = "item" + (item.disabled ? " muted-item" : "");
      const check = document.createElement("span");
      check.className = "check";
      check.textContent = item.checked ? "✓" : "";
      const label = document.createElement("span");
      label.className = "label";
      label.textContent = item.label;
      row.append(check, label);
      row.addEventListener("click", () => {
        closeMenu();
        item.action && item.action();
      });
      menu.append(row);
    }

    menu.hidden = false;
    const a = anchor.getBoundingClientRect();
    const m = menu.getBoundingClientRect();
    const left = Math.max(8, Math.min(window.innerWidth - m.width - 8, a.left + a.width / 2 - m.width / 2));
    menu.style.left = `${left}px`;
    menu.style.top = `${Math.max(8, a.top - m.height - 10)}px`;
    showUi();
  }

  function trackLabel(track) {
    const parts = [];
    if (track.title) parts.push(track.title);
    if (track.lang) parts.push(track.lang.toUpperCase());
    if (!parts.length) parts.push(`${t("track")} ${track.id}`);
    if (track.type === "audio" && track.codec) parts.push(track.codec.toUpperCase());
    return parts.join(" · ");
  }

  function subtitleMenu() {
    const subs = state.tracks.filter((tr) => tr.type === "sub");
    const items = [{ label: t("off"), checked: !subs.some((s) => s.selected), action: () => setProp("sid", "no") }];
    subs.forEach((s) => items.push({ label: trackLabel(s), checked: !!s.selected, action: () => setProp("sid", s.id) }));
    items.push({ separator: true }, { label: t("subs.load"), action: pickSubtitle });
    showMenu($("btn-subs"), items);
  }

  function audioMenu() {
    const audio = state.tracks.filter((tr) => tr.type === "audio");
    const items = audio.length
      ? audio.map((a) => ({ label: trackLabel(a), checked: !!a.selected, action: () => setProp("aid", a.id) }))
      : [{ label: t("audio.none"), disabled: true }];
    showMenu($("btn-audio"), items);
  }

  function speedMenu() {
    const speeds = [0.5, 0.75, 1, 1.25, 1.5, 1.75, 2];
    showMenu(
      $("btn-speed"),
      speeds.map((s) => ({
        label: s === 1 ? `1× — ${t("speed.normal")}` : `${s}×`,
        checked: Math.abs(state.speed - s) < 0.01,
        action: () => setProp("speed", s),
      })),
    );
  }

  // ---------------------------------------------------------------- sheets & dialogs

  function openModal(id) {
    closeMenu();
    $("backdrop").hidden = false;
    $(id).hidden = false;
    showUi();
  }

  function closeModals() {
    $("backdrop").hidden = true;
    $("url-sheet").hidden = true;
    $("settings").hidden = true;
    scheduleHide();
  }

  function openUrlSheet() {
    openModal("url-sheet");
    const input = $("url-input");
    input.value = "";
    input.focus();
  }

  function submitUrl() {
    let url = $("url-input").value.trim();
    if (!url) return;
    if (!/^[a-z][a-z0-9+.-]*:\/\//i.test(url) && !/^[a-z]:[\\/]/i.test(url)) url = `https://${url}`;
    closeModals();
    openItems([url]);
  }

  function openSettings() {
    $("set-lang").value = settings.lang;
    $("set-quality").value = settings.quality;
    $("set-hwdec").checked = settings.hwdec;
    $("set-click").checked = settings.clickPause;
    $("set-cookies").value = settings.cookies;
    applyTheme();
    openModal("settings");
  }

  // ---------------------------------------------------------------- seek bar

  function seekRatio(e) {
    const rect = $("seek").getBoundingClientRect();
    return Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width));
  }

  let lastSeekSent = 0;
  function initSeekBar() {
    const seek = $("seek");
    const tip = $("seek-tip");

    seek.addEventListener("pointermove", (e) => {
      const ratio = seekRatio(e);
      tip.style.left = `${ratio * 100}%`;
      tip.textContent = fmt(ratio * state.duration);
      if (dragSeek == null) return;
      dragSeek = ratio;
      renderTime();
      const now = performance.now();
      if (now - lastSeekSent > 90) {
        lastSeekSent = now;
        mpv("seek", ratio * state.duration, "absolute+keyframes");
      }
    });

    seek.addEventListener("pointerdown", (e) => {
      if (!state.duration || e.button !== 0) return;
      seek.setPointerCapture(e.pointerId);
      seek.classList.add("dragging");
      dragSeek = seekRatio(e);
      renderTime();
    });

    const finish = (e) => {
      if (dragSeek == null) return;
      const target = dragSeek * state.duration;
      dragSeek = null;
      seek.classList.remove("dragging");
      if (e.type === "pointerup") {
        mpv("seek", target, "absolute");
        state.time = target;
      }
      renderTime();
      scheduleHide();
    };
    seek.addEventListener("pointerup", finish);
    seek.addEventListener("pointercancel", finish);
  }

  // ---------------------------------------------------------------- wiring

  let volumeDragging = false;

  function initEvents() {
    // Window buttons
    $("win-close").addEventListener("click", () => appWindow && appWindow.close());
    $("win-min").addEventListener("click", () => appWindow && appWindow.minimize());
    $("win-max").addEventListener("click", () => {
      if (state.fullscreen) setFullscreen(false);
      else if (appWindow) appWindow.toggleMaximize();
    });
    const syncMaximized = async () => {
      const maximized = appWindow ? await appWindow.isMaximized().catch(() => false) : false;
      body.classList.toggle("maximized", maximized);
      $("win-max").title = t(maximized || state.fullscreen ? "win.restore" : "win.maximize");
    };
    window.addEventListener("resize", syncMaximized);
    syncMaximized();

    // Opening media
    $("btn-open-file").addEventListener("click", () => pickFiles());
    $("tb-open").addEventListener("click", () => pickFiles());
    $("btn-open-url").addEventListener("click", openUrlSheet);
    $("tb-url").addEventListener("click", openUrlSheet);
    $("url-cancel").addEventListener("click", closeModals);
    $("url-open").addEventListener("click", submitUrl);
    $("url-input").addEventListener("keydown", (e) => {
      if (e.key === "Enter") submitUrl();
    });

    // Transport
    $("btn-play").addEventListener("click", togglePlay);
    $("btn-prev").addEventListener("click", () => mpv("playlist-prev"));
    $("btn-next").addEventListener("click", () => mpv("playlist-next"));
    $("btn-mute").addEventListener("click", () => setProp("mute", !state.mute));
    $("btn-fullscreen").addEventListener("click", () => setFullscreen(!state.fullscreen));
    $("btn-subs").addEventListener("click", subtitleMenu);
    $("btn-audio").addEventListener("click", audioMenu);
    $("btn-speed").addEventListener("click", speedMenu);

    const volume = $("volume");
    volume.addEventListener("input", () => {
      volumeDragging = true;
      setProp("volume", Number(volume.value));
      if (state.mute) setProp("mute", false);
    });
    volume.addEventListener("change", () => {
      volumeDragging = false;
      volume.blur();
    });

    // Playlist
    const toggleSidebar = (on) => {
      body.classList.toggle("sidebar-open", on ?? !body.classList.contains("sidebar-open"));
      $("btn-playlist").classList.toggle("active", body.classList.contains("sidebar-open"));
      closeMenu();
    };
    $("btn-playlist").addEventListener("click", () => toggleSidebar());
    $("pl-close").addEventListener("click", () => toggleSidebar(false));
    $("pl-add").addEventListener("click", () => pickFiles(!state.idle));
    $("pl-clear").addEventListener("click", () => mpv("stop"));

    // Settings
    $("tb-settings").addEventListener("click", openSettings);
    $("settings-done").addEventListener("click", closeModals);
    $("backdrop").addEventListener("click", closeModals);
    $("set-lang").addEventListener("change", (e) => {
      settings.lang = e.target.value;
      saveSettings();
      applyLanguage();
    });
    $("set-theme").addEventListener("click", (e) => {
      const value = e.target.dataset.value;
      if (!value) return;
      settings.theme = value;
      saveSettings();
      applyTheme();
    });
    $("set-quality").addEventListener("change", (e) => {
      settings.quality = e.target.value;
      saveSettings();
      setProp("ytdl-format", QUALITY(settings.quality));
    });
    $("set-hwdec").addEventListener("change", (e) => {
      settings.hwdec = e.target.checked;
      saveSettings();
      setProp("hwdec", settings.hwdec ? "auto-safe" : "no");
    });

    $("set-cookies").addEventListener("change", (e) => {
      settings.cookies = e.target.value;
      saveSettings();
      applyCookies();
    });
    $("set-click").addEventListener("change", (e) => {
      settings.clickPause = e.target.checked;
      saveSettings();
    });

    // Stage: click = play/pause (optional), double-click = full screen, wheel = volume
    let clickTimer;
    $("stage").addEventListener("click", () => {
      if (!$("menu").hidden) return closeMenu();
      if (body.classList.contains("sidebar-open")) return toggleSidebar(false);
      clearTimeout(clickTimer);
      if (settings.clickPause) clickTimer = setTimeout(togglePlay, 230);
    });
    $("stage").addEventListener("dblclick", () => {
      clearTimeout(clickTimer);
      setFullscreen(!state.fullscreen);
    });
    window.addEventListener("wheel", (e) => {
      if (state.idle || e.target.closest("#sidebar, #menu, .dialog, .sheet")) return;
      changeVolume(e.deltaY < 0 ? 5 : -5);
      showUi();
    }, { passive: true });

    // Auto-hide
    window.addEventListener("mousemove", showUi);
    for (const id of ["controls", "titlebar"]) {
      $(id).addEventListener("mouseenter", () => { overHud = true; scheduleHide(); });
      $(id).addEventListener("mouseleave", () => { overHud = false; scheduleHide(); });
    }
    document.addEventListener("mousedown", (e) => {
      if (!$("menu").hidden && !e.target.closest("#menu") && !e.target.closest(".icon-btn")) closeMenu();
    });
    window.addEventListener("blur", () => { body.classList.add("blurred"); closeMenu(); });
    window.addEventListener("focus", () => body.classList.remove("blurred"));
    window.addEventListener("contextmenu", (e) => e.preventDefault());

    // Keyboard shortcuts (physical keys, so they work on any keyboard layout)
    window.addEventListener("keydown", (e) => {
      const typing = e.target.matches("input[type=text], select");
      if (e.key === "Escape") {
        if (!$("menu").hidden) closeMenu();
        else if (!$("backdrop").hidden) closeModals();
        else if (body.classList.contains("sidebar-open")) toggleSidebar(false);
        else if (state.fullscreen) setFullscreen(false);
        return;
      }
      if (e.ctrlKey && e.code === "KeyO") { e.preventDefault(); return void pickFiles(); }
      if (e.ctrlKey && (e.code === "KeyU" || e.code === "KeyL")) { e.preventDefault(); return void openUrlSheet(); }
      if (e.ctrlKey && e.code === "Comma") { e.preventDefault(); return void openSettings(); }
      if (typing || !$("backdrop").hidden || e.ctrlKey || e.altKey || e.metaKey) return;

      const actions = {
        Space: togglePlay,
        KeyK: togglePlay,
        ArrowLeft: () => seekBy(e.shiftKey ? -30 : -5),
        ArrowRight: () => seekBy(e.shiftKey ? 30 : 5),
        ArrowUp: () => changeVolume(5),
        ArrowDown: () => changeVolume(-5),
        KeyM: () => setProp("mute", !state.mute),
        KeyF: () => setFullscreen(!state.fullscreen),
        Enter: () => setFullscreen(!state.fullscreen),
        KeyP: () => toggleSidebar(),
        KeyN: () => mpv("playlist-next"),
        KeyB: () => mpv("playlist-prev"),
        BracketLeft: () => setProp("speed", Math.max(0.25, state.speed - 0.25)),
        BracketRight: () => setProp("speed", Math.min(4, state.speed + 0.25)),
        Backspace: () => setProp("speed", 1),
      };
      const action = actions[e.code];
      if (action) {
        e.preventDefault();
        if (document.activeElement instanceof HTMLElement) document.activeElement.blur();
        action();
        showUi();
      }
    });
  }

  async function init() {
    applyTheme();
    initEvents();
    initSeekBar();
    applyLanguage();

    await listen("mpv-event", (e) => onMpvEvent(e.payload));
    await listen("player-status", (e) => {
      state.backend = e.payload;
      if (e.payload === "ready") onBackendReady();
      else {
        state.idle = true;
        resetMedia();
        render();
      }
      renderBackendError();
    });
    // A file opened while the player is already running (second launch, "Open with").
    await listen("open-files", (e) => {
      if (e.payload && e.payload.length) openItems(e.payload);
    });
    await listen("tauri://drag-enter", () => body.classList.add("dragging"));
    await listen("tauri://drag-leave", () => body.classList.remove("dragging"));
    await listen("tauri://drag-drop", (e) => {
      body.classList.remove("dragging");
      const paths = (e.payload && e.payload.paths) || [];
      openItems(paths, e.payload && state.playlist.length > 0 && body.classList.contains("sidebar-open"));
    });

    state.backend = (await invoke("player_status")) || "starting";
    if (state.backend === "ready") onBackendReady();
    renderBackendError();
  }

  init();
})();
