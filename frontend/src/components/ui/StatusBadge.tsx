import { cx } from "./cx";
import styles from "./StatusBadge.module.css";

export type StatusTone = "success" | "warning" | "danger" | "info" | "neutral";

const STATUS_TONES: Record<string, StatusTone> = {
  READY: "success",
  COMPLETED: "success",
  SUCCESS: "success",
  OK: "success",
  UP: "success",
  ENABLED: "success",
  DEGRADED: "warning",
  WARNING: "warning",
  WARN: "warning",
  STARTED: "warning",
  STARTING: "warning",
  RUNNING: "warning",
  STOPPED: "warning",
  STOPPING: "warning",
  PENDING: "warning",
  DOWN: "danger",
  FAILED: "danger",
  FAILURE: "danger",
  ABANDONED: "danger",
  ERROR: "danger",
};

export function toneForStatus(status: string): StatusTone {
  return STATUS_TONES[status.trim().toUpperCase()] ?? "neutral";
}

export interface StatusBadgeProps {
  status: string;
  tone?: StatusTone;
}

export function StatusBadge({ status, tone }: StatusBadgeProps) {
  const resolved = tone ?? toneForStatus(status);
  return <span className={cx(styles.badge, styles[resolved])}>{status}</span>;
}
