/* ==========================================================================
   kb - local knowledge base
   Small progressive-enhancement script. Everything on the pages works
   without it; these helpers only add convenience:

   1. Theme toggle, persisted in localStorage under "kb-theme".
   2. Copy-citation buttons: [data-copy="text"] or
      [data-copy-target="#selector"].
   3. Mobile navigation toggle: [data-nav-toggle] inside .site-header.
   4. Optional table row links: <tr data-row-href="/some/url">.
   5. Page-wise PDF viewer: [data-pdf-viewer] swaps one page at a time.

   No inline event handlers, frameworks, external requests or telemetry.
   ========================================================================== */

(() => {
  "use strict";

  const root = document.documentElement;
  root.classList.add("js");

  /* ----------------------------------------------------------------------
     Progress bars
     ---------------------------------------------------------------------- */

  // Widths are carried in data-width so the server never emits an inline
  // style attribute (Content-Security-Policy blocks those). The polling code
  // below keeps them up to date afterwards.
  document.querySelectorAll("[data-width]").forEach((element) => {
    const width = Number(element.dataset.width);
    if (Number.isFinite(width)) {
      element.style.width = Math.max(0, Math.min(100, width)) + "%";
    }
  });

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
     Shared JSON fetch + visibility-aware poller

     Polling stops while the tab is hidden and backs off on errors instead of
     hammering a busy or restarting server every two seconds.
     ---------------------------------------------------------------------- */

  const fetchJson = (url) =>
    fetch(url, { cache: "no-store", headers: { Accept: "application/json" } })
      .then((response) => {
        if (!response.ok) {
          throw new Error("HTTP " + response.status);
        }
        return response.json();
      });

  const startPoller = (options) => {
    const interval = options.interval || 2000;
    const maxDelay = options.maxDelay || 30000;
    let delay = interval;
    let timer = null;
    let stopped = false;

    const schedule = (wait) => {
      if (stopped) {
        return;
      }
      window.clearTimeout(timer);
      timer = window.setTimeout(tick, wait);
    };

    const tick = () => {
      if (stopped) {
        return;
      }
      if (document.hidden) {
        // Do not poll an invisible page; resume immediately when it returns.
        schedule(interval);
        return;
      }
      fetchJson(options.url)
        .then((data) => {
          delay = interval;
          options.onData(data);
          if (!options.done || !options.done(data)) {
            schedule(interval);
          }
        })
        .catch(() => {
          delay = Math.min(maxDelay, Math.max(interval, delay * 2));
          if (options.onError) {
            options.onError();
          }
          schedule(delay);
        });
    };

    const onVisibility = () => {
      if (!document.hidden && !stopped) {
        delay = interval;
        tick();
      }
    };

    document.addEventListener("visibilitychange", onVisibility);
    tick();
    return {
      stop() {
        stopped = true;
        window.clearTimeout(timer);
        document.removeEventListener("visibilitychange", onVisibility);
      },
    };
  };

  /* ----------------------------------------------------------------------
     Ingest progress polling
     ---------------------------------------------------------------------- */

  const progressCard = document.querySelector("[data-progress-url]");
  if (progressCard) {
    const progressUrl = progressCard.dataset.progressUrl;
    const progressNumber = new Intl.NumberFormat();
    let lastStatus = null;

    const duration = (seconds) => {
      if (seconds === null || seconds === undefined) {
        return "-";
      }
      const total = Math.max(0, Math.round(seconds));
      const hours = Math.floor(total / 3600);
      const minutes = Math.floor((total % 3600) / 60);
      if (hours > 0) {
        return hours + "h " + String(minutes).padStart(2, "0") + "m";
      }
      if (minutes > 0) {
        return minutes + " min";
      }
      return "< 1 min";
    };

    const phaseLabel = (phase) => {
      switch (phase) {
        case "DISCOVER":
          return "Discovering sources";
        case "INGEST":
          return "Parsing and chunking";
        case "INDEX":
          return "Embedding and indexing";
        case "REBUILD":
          return "Rebuilding the index";
        default:
          return phase || "Ingest";
      }
    };

    const setText = (selector, value) => {
      const element = progressCard.querySelector(selector);
      if (element) {
        element.textContent = value;
      }
    };

    const renderProgress = (progress) => {
      if (!progress || !progress.status) {
        return;
      }
      if (lastStatus && progress.status !== lastStatus) {
        window.location.reload();
        return;
      }
      lastStatus = progress.status;
      const percent = progress.total > 0
        ? Math.min(100, Math.max(0, Math.round((progress.processed * 100) / progress.total)))
        : 0;

      setText("[data-progress-status]", progress.status);
      setText("[data-progress-percent]",
        progress.total > 0 ? percent + " %" : "Preparing…");
      setText("[data-progress-counts]",
        progressNumber.format(progress.processed || 0) + " / "
          + progressNumber.format(progress.total || 0) + " " + (progress.unit || "items"));
      setText("[data-progress-eta]",
        progress.status === "RUNNING" ? "ETA " + duration(progress.etaSeconds) : "Finished");
      setText("[data-progress-message]", progress.message || "");
      setText("[data-progress-note]",
        progress.status === "RUNNING" && progress.phase === "INDEX"
          ? "Search keeps serving the previous index until the final commit." : "");

      const rate = progressCard.querySelector("[data-progress-rate]");
      if (rate) {
        rate.textContent = progress.ratePerSecond > 0
          ? progress.ratePerSecond.toFixed(1) + " / s"
          : progress.status === "RUNNING" ? "calculating…" : "-";
      }
      const elapsed = progressCard.querySelector("[data-progress-elapsed]");
      if (elapsed) {
        elapsed.textContent = duration(progress.elapsedSeconds);
      }
      const source = progressCard.querySelector("[data-progress-source]");
      if (source) {
        source.textContent = progress.source || "all sources";
      }
      const job = progressCard.querySelector("[data-progress-job]");
      if (job) {
        job.textContent = progress.jobId ? "#" + progress.jobId : "-";
      }
      const mode = progressCard.querySelector("[data-progress-mode]");
      if (mode) {
        mode.textContent = progress.fullRescan ? "full rescan" : "incremental";
      }

      const fill = progressCard.querySelector("[data-progress-fill]");
      if (fill) {
        fill.style.width = percent + "%";
      }
      const bar = progressCard.querySelector("[role='progressbar']");
      if (bar) {
        bar.setAttribute("aria-valuenow", String(percent));
      }
      const subtitle = progressCard.querySelector(".card-subtitle");
      if (subtitle) {
        subtitle.textContent = phaseLabel(progress.phase) + " · "
          + (progress.status === "RUNNING" ? "updates every two seconds"
            : "last recorded run");
      }
    };

    startPoller({
      url: progressUrl,
      interval: 2000,
      onData: renderProgress,
      done: (progress) => !progress || progress.status !== "RUNNING",
      onError: () => {
        setText("[data-progress-message]", "Progress unavailable; retrying with backoff…");
      },
    });
  }

  /* ----------------------------------------------------------------------
     Admin job polling
     ---------------------------------------------------------------------- */

  const jobIsActive = (status) => status === "QUEUED" || status === "RUNNING";

  const jobNumber = new Intl.NumberFormat();

  const jobDuration = (seconds) => {
    if (seconds === null || seconds === undefined) {
      return "-";
    }
    const total = Math.max(0, Math.round(seconds));
    const hours = Math.floor(total / 3600);
    const minutes = Math.floor((total % 3600) / 60);
    if (hours > 0) {
      return hours + "h " + String(minutes).padStart(2, "0") + "m";
    }
    if (minutes > 0) {
      return minutes + " min";
    }
    return "< 1 min";
  };

  const jobPercent = (job) => {
    if (!job || !(job.total > 0)) {
      return 0;
    }
    return Math.min(100, Math.max(0, Math.round((job.processed * 100) / job.total)));
  };

  const jobProgressValue = (job) =>
    job && job.total > 0 ? jobPercent(job) + " %" : "n/a";

  const jobProgressHint = (job) =>
    job && job.total > 0
      ? jobNumber.format(job.processed || 0) + " / "
        + jobNumber.format(job.total || 0) + " " + (job.unit || "items")
      : "";

  const jobCard = document.querySelector("[data-job-detail]");
  if (jobCard) {
    const jobUrl = jobCard.dataset.jobUrl;
    const initialStatus = jobCard.dataset.jobStatus;
    let lastStatus = initialStatus;

    const renderJob = (job) => {
      if (!job || !job.status) {
        return;
      }
      if (job.status !== lastStatus) {
        if (!jobIsActive(job.status)) {
          // Reload once so the finished page gets the result detail and the
          // Cancel/Run-again action that belongs to the final state.
          window.location.reload();
          return;
        }
        lastStatus = job.status;
      }

      const badge = jobCard.querySelector("[data-job-status-badge] .badge");
      if (badge) {
        badge.textContent = job.status;
      }

      const setMetric = (field, value, hint) => {
        const card = jobCard.querySelector('[data-job-field="' + field + '"]');
        if (!card) {
          return;
        }
        const valueElement = card.querySelector("[data-job-value]");
        if (valueElement) {
          valueElement.textContent = value;
        }
        const hintElement = card.querySelector("[data-job-hint]");
        if (hintElement) {
          hintElement.textContent = hint || "";
          hintElement.hidden = !hint;
        }
      };

      setMetric("finished", job.finishedAt || "-");
      setMetric("progress", jobProgressValue(job), jobProgressHint(job));
      setMetric("rate", job.ratePerSecond > 0
        ? Number(job.ratePerSecond).toFixed(1) + " / s" : "-");
      setMetric("eta", job.etaSeconds === null || job.etaSeconds === undefined
        ? "-" : jobDuration(job.etaSeconds));

      const percent = jobPercent(job);
      const fill = jobCard.querySelector("[data-job-progress-fill]");
      if (fill) {
        fill.style.width = percent + "%";
      }
      const bar = jobCard.querySelector("[data-job-progress-bar]");
      if (bar) {
        bar.setAttribute("aria-valuenow", String(percent));
      }
      const message = jobCard.querySelector("[data-job-message]");
      if (message) {
        message.textContent = job.message || "";
      }
      const detail = jobCard.querySelector("[data-job-detail-text]");
      if (detail) {
        detail.textContent = job.detail || "";
        detail.hidden = !job.detail;
      }
    };

    if (jobIsActive(initialStatus)) {
      startPoller({
        url: jobUrl,
        interval: 2000,
        onData: renderJob,
        done: (job) => !job || !jobIsActive(job.status),
        onError: () => {
          /* Session timeout or transient error: keep the last rendered state. */
        },
      });
    }
  }

  const jobsTable = document.querySelector("[data-jobs-table]");
  if (jobsTable && jobsTable.dataset.jobsActive === "true") {
    const jobsUrl = jobsTable.dataset.jobsUrl;
    const rows = new Map();
    jobsTable.querySelectorAll("tr[data-job-id]").forEach((row) => {
      rows.set(row.dataset.jobId, row);
    });
    let hadActiveJob = true;

    const renderRows = (jobs) => {
      if (!Array.isArray(jobs)) {
        return;
      }
      const hasActiveJob = jobs.some((job) => jobIsActive(job.status));
      if (hadActiveJob && !hasActiveJob) {
        // A job just finished: reload to refresh the action column, the final
        // progress and the ordering of the history table.
        window.location.reload();
        return;
      }
      hadActiveJob = hasActiveJob;
      jobs.forEach((job) => {
        const row = rows.get(job.id);
        if (!row) {
          return;
        }
        const status = row.querySelector("[data-job-status] .badge");
        if (status) {
          status.textContent = job.status;
        }
        const progress = row.querySelector("[data-job-progress]");
        if (progress) {
          progress.textContent = job.total > 0
            ? (job.processed || 0) + "/" + job.total
              + " (" + jobPercent(job) + "%)"
            : "-";
        }
        const message = row.querySelector("[data-job-message]");
        if (message) {
          message.textContent = job.message || "";
        }
      });
    };

    startPoller({
      url: jobsUrl,
      interval: 2000,
      onData: renderRows,
      done: (jobs) => !Array.isArray(jobs)
        || !jobs.some((job) => jobIsActive(job.status)),
      onError: () => {
        /* Keep the table as rendered; the next poll retries with backoff. */
      },
    });
  }

  /* ----------------------------------------------------------------------
     Page-wise PDF viewer
     ---------------------------------------------------------------------- */

  document.querySelectorAll("[data-pdf-viewer]").forEach((viewer) => {
    const mode = viewer.dataset.renderMode === "pdf" ? "pdf" : "image";
    const frame = viewer.querySelector(".pdf-page-frame");
    const image = viewer.querySelector("[data-pdf-image]");
    const pageTemplate = viewer.dataset.pageTemplate || "";
    const imageTemplate = viewer.dataset.imageTemplate || "";
    const viewTemplate = viewer.dataset.viewTemplate || "";
    const label = viewer.querySelector("[data-pdf-page-label]");
    const input = viewer.querySelector("[data-pdf-page-input]");
    const prev = viewer.querySelector("[data-pdf-prev]");
    const next = viewer.querySelector("[data-pdf-next]");
    const form = viewer.querySelector("[data-pdf-page-form]");
    const zoomLabel = viewer.querySelector("[data-pdf-zoom-label]");
    const target = mode === "pdf" ? frame : image;
    const pattern = mode === "pdf" ? pageTemplate : imageTemplate;

    if (!target || !pattern) {
      return;
    }

    const parsedCount = Number.parseInt(viewer.dataset.pageCount || "", 10);
    const pageCount =
      Number.isFinite(parsedCount) && parsedCount > 0 ? parsedCount : null;
    let page = Number.parseInt(viewer.dataset.page || "1", 10);
    if (!Number.isFinite(page) || page < 1) {
      page = 1;
    }

    const buildUrl = (target, pattern) =>
      pattern ? pattern.replace("{page}", String(target)) : "";

    const clamp = (target) => {
      const upper = pageCount === null ? target : pageCount;
      return Math.max(1, Math.min(upper, target));
    };

    const syncLink = (link, target) => {
      if (!link) {
        return;
      }
      const enabled = target >= 1 && (pageCount === null || target <= pageCount);
      if (enabled) {
        link.removeAttribute("aria-disabled");
        link.classList.remove("is-disabled");
        const url = buildUrl(target, viewTemplate);
        if (url) {
          link.setAttribute("href", url);
        }
      } else {
        link.setAttribute("aria-disabled", "true");
        link.classList.add("is-disabled");
        link.removeAttribute("href");
      }
    };

    /* 1 = fit width. The CSS width comes from --pdf-zoom on the viewer. */
    const MIN_ZOOM = 0.5;
    const MAX_ZOOM = 4;
    let zoom = 1;

    const applyZoom = (requested) => {
      zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, requested));
      const fit = Math.abs(zoom - 1) < 0.001;
      viewer.style.setProperty("--pdf-zoom", (zoom * 100).toFixed(0) + "%");
      viewer.classList.toggle("is-fit", fit);
      if (zoomLabel) {
        zoomLabel.textContent = fit ? "Fit" : Math.round(zoom * 100) + "%";
      }
    };

    viewer.querySelectorAll("[data-pdf-zoom]").forEach((button) => {
      button.addEventListener("click", () => {
        const action = button.dataset.pdfZoom;
        if (action === "in") {
          applyZoom(zoom * 1.25);
        } else if (action === "out") {
          applyZoom(zoom / 1.25);
        } else if (action === "fit") {
          applyZoom(1);
        }
      });
    });

    const renderPage = (targetPage, updateHistory) => {
      const current = clamp(targetPage);
      if (current !== page) {
        page = current;
        const src = buildUrl(page, pattern);
        if (src) {
          target.setAttribute("src", src);
        }
        if (mode === "image" && image) {
          image.setAttribute("alt", "PDF page " + page);
        }
      }
      viewer.dataset.page = String(page);
      if (input) {
        input.value = String(page);
        if (pageCount !== null) {
          input.setAttribute("max", String(pageCount));
        }
      }
      if (label) {
        label.textContent =
          pageCount === null ? "Page " + page : "Page " + page + " of " + pageCount;
      }
      syncLink(prev, page - 1);
      syncLink(next, page + 1);

      // Preload the next page image so the following step is instant.
      if (mode === "image" && imageTemplate) {
        const following = page + 1;
        if (pageCount === null || following <= pageCount) {
          const preload = new Image();
          preload.src = buildUrl(following, imageTemplate);
        }
      }

      if (updateHistory && viewTemplate) {
        try {
          window.history.replaceState(
            { pdfPage: page },
            "",
            buildUrl(page, viewTemplate)
          );
        } catch (error) {
          /* file:// or blocked history: in-place navigation still works. */
        }
      }
    };

    const navigate = (target) => {
      if (!Number.isFinite(target)) {
        return;
      }
      renderPage(target, true);
    };

    const plainClick = (event) =>
      event.button === 0 &&
      !event.metaKey &&
      !event.ctrlKey &&
      !event.shiftKey &&
      !event.altKey;

    if (prev) {
      prev.addEventListener("click", (event) => {
        if (!plainClick(event)) {
          return;
        }
        event.preventDefault();
        navigate(page - 1);
      });
    }

    if (next) {
      next.addEventListener("click", (event) => {
        if (!plainClick(event)) {
          return;
        }
        event.preventDefault();
        navigate(page + 1);
      });
    }

    if (form) {
      form.addEventListener("submit", (event) => {
        event.preventDefault();
        const requested = Number.parseInt(input ? input.value : "", 10);
        if (!Number.isFinite(requested)) {
          if (input) {
            input.value = String(page);
          }
          return;
        }
        navigate(requested);
      });
    }

    window.addEventListener("popstate", () => {
      let target = 1;
      try {
        const params = new URL(window.location.href).searchParams;
        target = Number.parseInt(params.get("page") || "1", 10);
      } catch (error) {
        target = 1;
      }
      renderPage(Number.isFinite(target) ? target : 1, false);
    });

    // Keep the server-rendered state and the controls in sync on first load.
    renderPage(page, false);
  });

  /* ----------------------------------------------------------------------
     Source form: contextual hints for the selected connector
     ---------------------------------------------------------------------- */

  const sourceForm = document.querySelector("[data-source-form]");
  if (sourceForm) {
    const kind = sourceForm.querySelector("[data-source-kind]");
    const baseLabel = document.querySelector("#source-base-label");
    const base = document.querySelector("#source-base");
    const hint = document.querySelector("#source-kind-hint");
    const syncKind = () => {
      if (!kind) {
        return;
      }
      const option = kind.options[kind.selectedIndex];
      if (!option) {
        return;
      }
      if (baseLabel && option.dataset.baseLabel) {
        baseLabel.textContent = option.dataset.baseLabel;
      }
      if (base && option.dataset.basePlaceholder) {
        base.setAttribute("placeholder", option.dataset.basePlaceholder);
      }
      if (hint && option.dataset.hint) {
        hint.textContent = option.dataset.hint;
      }
    };
    if (kind) {
      kind.addEventListener("change", syncKind);
      syncKind();
    }

    const configText = sourceForm.querySelector("[data-config-json]");
    const configError = sourceForm.querySelector("[data-config-json-error]");
    const validateConfig = () => {
      if (!configText || !configError) {
        return true;
      }
      const value = configText.value.trim();
      if (!value) {
        configError.hidden = true;
        configError.textContent = "";
        return true;
      }
      try {
        const parsed = JSON.parse(value);
        if (parsed === null || typeof parsed !== "object" || Array.isArray(parsed)) {
          throw new Error("expected a JSON object");
        }
        configError.hidden = true;
        configError.textContent = "";
        return true;
      } catch (error) {
        configError.textContent = "Advanced config must be a JSON object: "
          + (error && error.message ? error.message : "invalid JSON");
        configError.hidden = false;
        const details = configText.closest("details");
        if (details) {
          details.open = true;
        }
        configText.focus();
        configText.scrollIntoView({ block: "center" });
        return false;
      }
    };
    if (configText) {
      configText.addEventListener("input", () => {
        if (configError && !configError.hidden) {
          validateConfig();
        }
      });
      sourceForm.addEventListener("submit", (event) => {
        if (!validateConfig()) {
          event.preventDefault();
        }
      });
    }
  }

  /* ----------------------------------------------------------------------
     Advanced job launcher: show only the fields the chosen type understands
     ---------------------------------------------------------------------- */

  const jobLauncher = document.querySelector("[data-job-launcher]");
  if (jobLauncher) {
    const type = jobLauncher.querySelector("[data-job-type]");
    const fields = jobLauncher.querySelectorAll("[data-job-for]");
    const syncFields = () => {
      const value = type ? type.value : "";
      fields.forEach((field) => {
        const allowed = (field.dataset.jobFor || "").split(",");
        field.hidden = value !== "" && !allowed.includes(value);
      });
    };
    if (type) {
      type.addEventListener("change", syncFields);
      syncFields();
    }
  }

  /* ----------------------------------------------------------------------
     Confirm forms flagged with data-confirm-form. A form with a
     data-confirm-toggle only asks when that toggle is checked.
     ---------------------------------------------------------------------- */

  document.querySelectorAll("form[data-confirm-form]").forEach((form) => {
    form.addEventListener("submit", (event) => {
      const toggle = form.querySelector("[data-confirm-toggle]");
      if (toggle && !toggle.checked) {
        return;
      }
      const message = form.dataset.confirm;
      if (message && !window.confirm(message)) {
        event.preventDefault();
      }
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

  /* ----------------------------------------------------------------------
     Source viewer: scroll to ?line=N when the URL has no fragment.
     ---------------------------------------------------------------------- */

  const sourceViewer = document.querySelector("[data-source-viewer]");
  if (sourceViewer && !window.location.hash) {
    const line = Number(sourceViewer.dataset.line || "0");
    if (line > 0) {
      const target = document.getElementById("L" + line);
      if (target) {
        target.scrollIntoView({ block: "center" });
      }
    }
  }
})();
