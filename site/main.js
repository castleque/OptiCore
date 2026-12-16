// Language, menus, download links to the latest release, and the About page.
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
    document.getElementById("lang-now").textContent = lang.toUpperCase();
    document.querySelectorAll("#lang-list [data-lang]").forEach(b => b.setAttribute("aria-current", String(b.dataset.lang === lang)));
    document.querySelectorAll("[data-i18n]").forEach(el => { el.textContent = t(el.dataset.i18n); });
    renderTools();
    if (install) renderLinks();
    showVersion();
  }

  // "What it does" on the About page: a card per tool, with its screenshot
  function renderTools() {
    const list = document.getElementById("tools");
    if (!list) return;
    list.replaceChildren(...t("tools").map(([name, about, shot]) => {
      const li = document.createElement("li");
      let picture;
      if (shot) {
        picture = document.createElement("button");
        picture.className = "shot";
        picture.title = t("shot.open");
        const img = document.createElement("img");
        img.src = "shots/" + shot + ".png";
        img.alt = t("shot.alt").replace("{0}", name);
        img.width = 1440;
        img.height = 960;
        img.loading = "lazy";
        picture.append(img);
        picture.addEventListener("click", () => openViewer(img));
      } else {
        picture = document.createElement("div");
        picture.className = "shot shot-none";
        picture.textContent = t("shot.soon");
      }
      const b = document.createElement("b");
      const span = document.createElement("span");
      b.textContent = "[ " + name + " ]";
      span.textContent = about;
      li.append(picture, b, span);
      return li;
    }));
  }

  // the big screenshot
  const viewer = document.getElementById("viewer");
  function openViewer(img) {
    const big = document.getElementById("viewer-img");
    big.src = img.src;
    big.alt = img.alt;
    viewer.showModal();
  }
  if (viewer) {
    document.getElementById("viewer-close").addEventListener("click", () => viewer.close());
    viewer.addEventListener("click", e => { if (e.target === viewer || e.target.tagName === "IMG") viewer.close(); });
  }

  // Menus in the style of the site: a [ BUTTON ] and a list under it.
  const menus = [];
  function menu(buttonId, listId) {
    const button = document.getElementById(buttonId);
    const list = document.getElementById(listId);
    if (!button || !list) return null;
    const m = {
      button, list,
      setOpen(open) {
        if (open) menus.forEach(o => o !== m && o.setOpen(false));
        list.hidden = !open;
        button.setAttribute("aria-expanded", String(open));
      },
    };
    button.addEventListener("click", () => m.setOpen(list.hidden));
    menus.push(m);
    return m;
  }
  document.addEventListener("click", e => {
    menus.forEach(m => { if (!m.button.parentElement.contains(e.target)) m.setOpen(false); });
  });
  document.addEventListener("keydown", e => {
    if (e.key !== "Escape") return;
    menus.forEach(m => { if (!m.list.hidden) { m.setOpen(false); m.button.focus(); } });
  });

  const langMenu = menu("lang-btn", "lang-list");
  langMenu.list.addEventListener("click", e => {
    const b = e.target.closest("[data-lang]");
    if (!b) return;
    lang = b.dataset.lang;
    localStorage.setItem("lang", lang);
    langMenu.setOpen(false);
    applyLanguage();
  });

  // install menu, on the main page only
  const install = menu("install-btn", "install-list");
  if (install) {
    install.list.addEventListener("click", e => {
      const a = e.target.closest("a");
      if (a && a.getAttribute("aria-disabled") === "true") e.preventDefault();
      else if (a) install.setOpen(false);
    });
    // [ DOWNLOAD ] in the footer, or a link from the About page, opens it
    document.querySelectorAll('a[href="#download"]').forEach(a => a.addEventListener("click", () => setTimeout(() => install.setOpen(true), 0)));
    if (location.hash === "#download") install.setOpen(true);
  }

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
    if (!el) return;
    el.textContent = release && release.tag_name ? t("hero.version").replace("{0}", release.tag_name.replace(/^v/, "")) : "";
  }

  const cached = install && sessionStorage.getItem("release2");
  if (cached) {
    try { useRelease(JSON.parse(cached)); } catch (e) { sessionStorage.removeItem("release2"); }
  }
  if (install && !release) {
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
