import type { ReactNode } from "react";
import { cx } from "./cx";
import styles from "./Callout.module.css";

export type CalloutTone = "info" | "success" | "warning" | "danger";

export interface CalloutProps {
  tone?: CalloutTone;
  title?: ReactNode;
  children: ReactNode;
  live?: boolean;
}

const ICONS: Record<CalloutTone, string> = {
  info: "i",
  success: "✓",
  warning: "!",
  danger: "×",
};

export function Callout({ tone = "info", title, children, live = false }: CalloutProps) {
  return (
    <section
      className={cx(styles.callout, styles[tone])}
      role={live ? "status" : "note"}
      aria-live={live ? "polite" : undefined}
    >
      <span className={styles.icon} aria-hidden="true">
        {ICONS[tone]}
      </span>
      <div className={styles.body}>
        {title && <h2 className={styles.title}>{title}</h2>}
        <div className={styles.message}>{children}</div>
      </div>
    </section>
  );
}
