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
  // [ DOWNLOAD ] in the footer opens the menu as well
  document.querySelectorAll('a[href="#download"]').forEach(a => a.addEventListener("click", () => setTimeout(() => setOpen(true), 0)));

  // The file names carry the version, so ask GitHub what the latest release holds.
  // Until the answer comes, or if it does not, every link opens the release page.
  function link(id, asset) {
    const a = document.getElementById(id);
    const name = document.getElementById(id + "-name");
    if (asset) {
      a.href = asset.browser_download_url;
      delete name.dataset.i18n;
      name.textContent = asset.name;
    } else {
      // not in this release (the installer comes with 13.5): open the release page
      a.href = RELEASES;
      name.dataset.i18n = "dl.otherHint";
      name.textContent = t("dl.otherHint");
    }
  }

  function useRelease(data) {
    release = data;
    const assets = data.assets || [];
    const find = suffix => assets.find(a => a.name.startsWith("OptiCore-") && a.name.endsWith(suffix));
    link("dl-setup", find("-windows-x64-setup.exe"));
    link("dl-zip", find("-windows-x64.zip"));
    showVersion();
  }

  function showVersion() {
    const el = document.getElementById("version");
    el.textContent = release && release.tag_name ? t("hero.version").replace("{0}", release.tag_name.replace(/^v/, "")) : "";
  }

  const cached = sessionStorage.getItem("release");
  if (cached) {
    try { useRelease(JSON.parse(cached)); } catch (e) { sessionStorage.removeItem("release"); }
  }
  if (!release) {
    fetch("https://api.github.com/repos/" + REPO + "/releases/latest", { headers: { Accept: "application/vnd.github+json" } })
      .then(r => (r.ok ? r.json() : Promise.reject(r.status)))
      .then(data => {
        const slim = { tag_name: data.tag_name, assets: (data.assets || []).map(a => ({ name: a.name, browser_download_url: a.browser_download_url })) };
        sessionStorage.setItem("release", JSON.stringify(slim));
        useRelease(slim);
      })
      .catch(() => { /* links stay on the release page */ });
  }

  applyLanguage();
})();
