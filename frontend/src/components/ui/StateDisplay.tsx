import type { ReactNode } from "react";
import styles from "./StateDisplay.module.css";

export function LoadingState({
  label = "Loading…",
  children,
}: {
  label?: string;
  children?: ReactNode;
}) {
  return (
    <div className={styles.state} role="status" aria-live="polite">
      <span className={styles.spinner} aria-hidden="true" />
      <p>{children ?? label}</p>
    </div>
  );
}

export function EmptyState({
  title,
  children,
  action,
}: {
  title: string;
  children?: ReactNode;
  action?: ReactNode;
}) {
  return (
    <div className={styles.state}>
      <h2 className={styles.title}>{title}</h2>
      {children && <p className={styles.text}>{children}</p>}
      {action && <div className={styles.action}>{action}</div>}
    </div>
  );
}

export function ErrorState({
  title = "Something went wrong",
  children,
  action,
}: {
  title?: string;
  children?: ReactNode;
  action?: ReactNode;
}) {
  return (
    <div className={styles.state} role="alert">
      <h2 className={styles.title}>{title}</h2>
      {children && <p className={styles.text}>{children}</p>}
      {action && <div className={styles.action}>{action}</div>}
    </div>
  );
}

export function ProgressBar({
  value,
  max = 100,
  label,
}: {
  value: number;
  max?: number;
  label: string;
}) {
  return (
    <div className={styles.progressWrap}>
      <div className={styles.progressLabel}>
        <span>{label}</span>
        <span>{Math.round((value / max) * 100)} %</span>
      </div>
      <progress className={styles.progress} value={value} max={max}>
        {Math.round((value / max) * 100)} %
      </progress>
    </div>
  );
}
