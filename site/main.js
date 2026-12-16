// Language, the install menu and download links to the latest release.
(function () {
  "use strict";

  const REPO = "castleque/OptiCore";
  const RELEASES = "https://github.com/" + REPO + "/releases/latest";
  const LANGS = ["ru", "en", "ky"];
  let lang = pickLanguage();
  let release = null;

  function pickLanguage() {
    const saved = localStorage.getItem("lang");
    if (LANGS.includes(saved)) return saved;
    for (const l of navigator.languages || [navigator.language || ""]) {
      const code = l.slice(0, 2).toLowerCase();
      if (LANGS.includes(code)) return code;
    }
    return "en";
  }

  function t(key) { return TEXTS[lang][key]; }

  function applyLanguage() {
    document.documentElement.lang = lang;
    document.getElementById("lang").value = lang;
    document.querySelectorAll("[data-i18n]").forEach(el => { el.textContent = t(el.dataset.i18n); });
    const list = document.getElementById("tools");
    list.replaceChildren(...t("tools").map(([name, about]) => {
      const li = document.createElement("li");
      const b = document.createElement("b");
      const span = document.createElement("span");
      b.textContent = "[ " + name + " ]";
      span.textContent = about;
      li.append(b, span);
      return li;
    }));
    renderLinks();
    showVersion();
  }

  document.getElementById("lang").addEventListener("change", e => {
    lang = e.target.value;
    localStorage.setItem("lang", lang);
    applyLanguage();
  });

  // install menu
  const button = document.getElementById("install-btn");
  const menu = document.getElementById("install-list");
  function setOpen(open) {
    menu.hidden = !open;
    button.setAttribute("aria-expanded", String(open));
  }
  button.addEventListener("click", () => setOpen(menu.hidden));
  document.addEventListener("click", e => { if (!e.target.closest(".menu")) setOpen(false); });
  document.addEventListener("keydown", e => {
    if (e.key === "Escape" && !menu.hidden) { setOpen(false); button.focus(); }
  });
  menu.addEventListener("click", e => {
    const a = e.target.closest("a");
    if (a && a.getAttribute("aria-disabled") === "true") e.preventDefault();
    else if (a) setOpen(false);
  });
  // [ DOWNLOAD ] in the footer opens the menu as well
  document.querySelectorAll('a[href="#download"]').forEach(a => a.addEventListener("click", () => setTimeout(() => setOpen(true), 0)));

  // The file names carry the version, so ask GitHub what the latest release holds.
  // A file that is there downloads straight away; one that is not yet released
  // shows "in the next version". If GitHub does not answer, links open the release page.
  function size(bytes) {
    const mb = bytes / 1048576;
    return mb >= 10 ? Math.round(mb) + " " + t("dl.mb") : mb >= 1 ? mb.toFixed(1) + " " + t("dl.mb") : Math.max(1, Math.round(bytes / 1024)) + " " + t("dl.kb");
  }

  function renderLinks() {
    const assets = release ? release.assets || [] : null;
    document.querySelectorAll("#install-list a[data-file]").forEach(a => {
      const note = a.querySelector("small");
      const asset = assets && assets.find(f => f.name.startsWith("OptiCore-") && f.name.endsWith(a.dataset.file));
      a.removeAttribute("aria-disabled");
      if (asset) {
        a.href = asset.browser_download_url;
        a.setAttribute("download", asset.name);
        note.textContent = asset.name + " · " + size(asset.size);
      } else if (assets) {
        a.removeAttribute("href");
        a.removeAttribute("download");
        a.setAttribute("aria-disabled", "true");
        note.textContent = t("dl.soon");
      } else {
        a.href = RELEASES;
        a.removeAttribute("download");
        note.textContent = "github.com";
      }
    });
  }

  function useRelease(data) {
    release = data;
    renderLinks();
    showVersion();
  }

  function showVersion() {
    const el = document.getElementById("version");
    el.textContent = release && release.tag_name ? t("hero.version").replace("{0}", release.tag_name.replace(/^v/, "")) : "";
  }

  const cached = sessionStorage.getItem("release2");
  if (cached) {
    try { useRelease(JSON.parse(cached)); } catch (e) { sessionStorage.removeItem("release2"); }
  }
  if (!release) {
    fetch("https://api.github.com/repos/" + REPO + "/releases/latest", { headers: { Accept: "application/vnd.github+json" } })
      .then(r => (r.ok ? r.json() : Promise.reject(r.status)))
      .then(data => {
        const slim = { tag_name: data.tag_name, assets: (data.assets || []).map(a => ({ name: a.name, size: a.size, browser_download_url: a.browser_download_url })) };
        sessionStorage.setItem("release2", JSON.stringify(slim));
        useRelease(slim);
      })
      .catch(() => { /* links stay on the release page */ });
  }

  applyLanguage();
})();
