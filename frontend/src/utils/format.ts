export function formatNumber(value: number | null | undefined): string {
  return new Intl.NumberFormat().format(value ?? 0);
}

export function formatPercent(value: number | null | undefined, digits = 0): string {
  if (value === null || value === undefined || !Number.isFinite(value)) {
    return "–";
  }
  return `${(value * 100).toFixed(digits)} %`;
}

/** Age of a cached snapshot, e.g. "42 s old" or "3 min old". */
export function formatAge(value: string | null | undefined): string {
  if (!value) {
    return "unknown";
  }
  const time = new Date(value).getTime();
  if (Number.isNaN(time)) {
    return "unknown";
  }
  const seconds = Math.max(0, Math.round((Date.now() - time) / 1000));
  if (seconds < 5) {
    return "just now";
  }
  if (seconds < 90) {
    return `${seconds} s old`;
  }
  const minutes = Math.round(seconds / 60);
  if (minutes < 90) {
    return `${minutes} min old`;
  }
  return `${Math.round(minutes / 60)} h old`;
}

export function formatDate(value: string | null | undefined): string {
  if (!value) {
    return "–";
  }
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString();
}

export function formatDuration(seconds: number | null | undefined): string {
  if (seconds === null || seconds === undefined || !Number.isFinite(seconds)) {
    return "–";
  }
  const total = Math.max(0, Math.round(seconds));
  const hours = Math.floor(total / 3600);
  const minutes = Math.floor((total % 3600) / 60);
  if (hours > 0) {
    return `${hours} h ${String(minutes).padStart(2, "0")} min`;
  }
  if (minutes > 0) {
    return `${minutes} min`;
  }
  return `${total} s`;
}

export function formatBytes(bytes: number | null | undefined): string {
  const value = bytes ?? 0;
  if (value < 1024) {
    return `${value} B`;
  }
  if (value < 1024 * 1024) {
    return `${(value / 1024).toFixed(1)} KiB`;
  }
  if (value < 1024 * 1024 * 1024) {
    return `${(value / (1024 * 1024)).toFixed(1)} MiB`;
  }
  return `${(value / (1024 * 1024 * 1024)).toFixed(1)} GiB`;
}

export function citation(hit: { docId: number; lineStart: number; lineEnd: number }): string {
  return `[${hit.docId}:L${hit.lineStart}-L${hit.lineEnd}]`;
}

export function documentReaderUrl(
  docId: number | string,
  options: { chunk?: number; section?: number; lines?: string } = {},
): string {
  const params = new URLSearchParams();
  if (options.chunk !== undefined) {
    params.set("chunk", String(options.chunk));
  }
  if (options.section !== undefined) {
    params.set("section", String(options.section));
  }
  if (options.lines) {
    params.set("lines", options.lines);
  }
  const suffix = params.toString();
  return `/document/${docId}${suffix ? `?${suffix}` : ""}`;
}

export function jobTone(status: string): "success" | "warning" | "danger" | "neutral" {
  switch (status) {
    case "COMPLETED":
      return "success";
    case "RUNNING":
    case "QUEUED":
      return "warning";
    case "FAILED":
      return "danger";
    default:
      return "neutral";
  }
}
