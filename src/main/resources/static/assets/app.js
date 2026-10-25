/* ==========================================================================
   kb - local knowledge base
   Small progressive-enhancement script. Everything on the pages works
   without it; these helpers only add convenience:

   1. Theme toggle, persisted in localStorage under "kb-theme".
   2. Copy-citation buttons: [data-copy="text"] or
      [data-copy-target="#selector"].
   3. Mobile navigation toggle: [data-nav-toggle] inside .site-header.
   4. Optional table row links: <tr data-row-href="/some/url">.

   No inline event handlers, frameworks, external requests or telemetry.
   ========================================================================== */

(() => {
  "use strict";

  const root = document.documentElement;
  root.classList.add("js");

  /* ----------------------------------------------------------------------
     Theme
     ---------------------------------------------------------------------- */

  const THEME_KEY = "kb-theme";
  const darkQuery =
    typeof window.matchMedia === "function"
      ? window.matchMedia("(prefers-color-scheme: dark)")
      : null;

  const readStoredTheme = () => {
    try {
      const value = window.localStorage.getItem(THEME_KEY);
      return value === "light" || value === "dark" ? value : null;
    } catch (error) {
      return null;
    }
  };

  const storeTheme = (value) => {
    try {
      window.localStorage.setItem(THEME_KEY, value);
    } catch (error) {
      /* Private mode or storage disabled: the theme still applies for this page. */
    }
  };

  const storedTheme = readStoredTheme();
  if (storedTheme) {
    root.dataset.theme = storedTheme;
  }

  const effectiveTheme = () => {
    if (root.dataset.theme === "light" || root.dataset.theme === "dark") {
      return root.dataset.theme;
    }
    return darkQuery && darkQuery.matches ? "dark" : "light";
  };

  const themeToggle = document.querySelector("[data-theme-toggle]");

  const syncThemeToggle = () => {
    if (!themeToggle) {
      return;
    }
    const dark = effectiveTheme() === "dark";
    themeToggle.setAttribute("aria-pressed", String(dark));
    const next = dark ? "light" : "dark";
    themeToggle.setAttribute("title", "Switch to " + next + " theme");
    const label = themeToggle.querySelector("[data-theme-label]");
    if (label) {
      label.textContent = "Switch to " + next + " theme";
    }
  };

  if (themeToggle) {
    syncThemeToggle();
    themeToggle.addEventListener("click", () => {
      const next = effectiveTheme() === "dark" ? "light" : "dark";
      root.dataset.theme = next;
      storeTheme(next);
      syncThemeToggle();
    });
  }

  if (darkQuery) {
    const onSystemThemeChange = () => {
      if (!root.dataset.theme) {
        syncThemeToggle();
      }
    };
    if (typeof darkQuery.addEventListener === "function") {
      darkQuery.addEventListener("change", onSystemThemeChange);
    } else if (typeof darkQuery.addListener === "function") {
      darkQuery.addListener(onSystemThemeChange);
    }
  }

  /* ----------------------------------------------------------------------
     Mobile navigation
     ---------------------------------------------------------------------- */

  const header = document.querySelector(".site-header");
  const navToggle = document.querySelector("[data-nav-toggle]");

  const setNavOpen = (open) => {
    if (!header || !navToggle) {
      return;
    }
    header.classList.toggle("is-open", open);
    navToggle.setAttribute("aria-expanded", String(open));
  };

  if (header && navToggle) {
    navToggle.addEventListener("click", () => {
      setNavOpen(!header.classList.contains("is-open"));
    });

    document.addEventListener("keydown", (event) => {
      if (event.key === "Escape" && header.classList.contains("is-open")) {
        setNavOpen(false);
        navToggle.focus();
      }
    });

    header.addEventListener("click", (event) => {
      const link = event.target.closest(".site-nav a");
      if (link) {
        setNavOpen(false);
      }
    });

    document.addEventListener("click", (event) => {
      if (
        header.classList.contains("is-open") &&
        !header.contains(event.target)
      ) {
        setNavOpen(false);
      }
    });

    if (typeof window.matchMedia === "function") {
      const wide = window.matchMedia("(min-width: 821px)");
      const onChange = (event) => {
        if (event.matches) {
          setNavOpen(false);
        }
      };
      if (typeof wide.addEventListener === "function") {
        wide.addEventListener("change", onChange);
      } else if (typeof wide.addListener === "function") {
        wide.addListener(onChange);
      }
    }
  }

  /* ----------------------------------------------------------------------
     Copy citation buttons
     ---------------------------------------------------------------------- */

  const copyStatus = document.createElement("div");
  copyStatus.className = "visually-hidden";
  copyStatus.setAttribute("aria-live", "polite");
  copyStatus.setAttribute("data-copy-status", "");
  document.body.appendChild(copyStatus);

  const announce = (message) => {
    copyStatus.textContent = "";
    window.setTimeout(() => {
      copyStatus.textContent = message;
    }, 30);
  };

  const fallbackCopy = (text) =>
    new Promise((resolve, reject) => {
      const area = document.createElement("textarea");
      area.value = text;
      area.setAttribute("readonly", "");
      area.style.position = "fixed";
      area.style.top = "-1000px";
      area.style.opacity = "0";
      document.body.appendChild(area);
      area.select();
      try {
        const ok = document.execCommand("copy");
        document.body.removeChild(area);
        if (ok) {
          resolve();
        } else {
          reject(new Error("copy command was rejected"));
        }
      } catch (error) {
        document.body.removeChild(area);
        reject(error);
      }
    });

  const copyText = (text) => {
    if (
      navigator.clipboard &&
      typeof navigator.clipboard.writeText === "function"
    ) {
      return navigator.clipboard.writeText(text).catch(() => fallbackCopy(text));
    }
    return fallbackCopy(text);
  };

  const citationText = (button) => {
    if (button.dataset.copy) {
      return button.dataset.copy.trim();
    }
    const selector = button.dataset.copyTarget;
    if (selector) {
      const target = document.querySelector(selector);
      if (target) {
        return (target.textContent || "").trim();
      }
    }
    const citation = button.closest(".citation, .hit, .chunk");
    if (citation) {
      const code = citation.querySelector("code");
      if (code) {
        return (code.textContent || "").trim();
      }
      return (citation.textContent || "").trim();
    }
    return "";
  };

  document.addEventListener("click", (event) => {
    const button = event.target.closest("[data-copy]");
    if (!button) {
      return;
    }

    const text = citationText(button);
    if (!text) {
      return;
    }

    const originalTitle = button.getAttribute("title");
    copyText(text)
      .then(() => {
        button.dataset.copyState = "copied";
        button.setAttribute("title", "Copied to clipboard");
        announce("Citation copied to clipboard.");
        window.setTimeout(() => {
          delete button.dataset.copyState;
          if (originalTitle) {
            button.setAttribute("title", originalTitle);
          } else {
            button.removeAttribute("title");
          }
        }, 1800);
      })
      .catch(() => {
        button.dataset.copyState = "failed";
        button.setAttribute("title", "Could not copy to clipboard");
        announce("Could not copy the citation.");
        window.setTimeout(() => {
          delete button.dataset.copyState;
          if (originalTitle) {
            button.setAttribute("title", originalTitle);
          } else {
            button.removeAttribute("title");
          }
        }, 2200);
      });
  });

  /* ----------------------------------------------------------------------
     Optional table row links
     ---------------------------------------------------------------------- */

  document.querySelectorAll("tr[data-row-href]").forEach((row) => {
    const href = (row.dataset.rowHref || "").trim();
    if (!href) {
      return;
    }

    row.classList.add("is-row-link");
    if (!row.hasAttribute("tabindex")) {
      row.setAttribute("tabindex", "0");
    }
    if (!row.hasAttribute("role")) {
      row.setAttribute("role", "link");
    }
    if (!row.hasAttribute("aria-label")) {
      row.setAttribute("aria-label", "Open " + href);
    }

    const open = (event) => {
      if (event.target.closest("a, button, input, select, textarea, label")) {
        return;
      }
      window.location.assign(href);
    };

    row.addEventListener("click", open);
    row.addEventListener("keydown", (event) => {
      if (event.key === "Enter" || event.key === " ") {
        event.preventDefault();
        open(event);
      }
    });
  });
})();
