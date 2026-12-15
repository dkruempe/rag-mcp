import type { ReactNode } from "react";
import { cx } from "./cx";
import styles from "./Card.module.css";

export interface CardProps {
  title?: ReactNode;
  description?: ReactNode;
  actions?: ReactNode;
  children: ReactNode;
  className?: string;
  as?: "section" | "article" | "div";
}

export function Card({
  title,
  description,
  actions,
  children,
  className,
  as: Tag = "section",
}: CardProps) {
  return (
    <Tag className={cx(styles.card, className)}>
      {(title || description || actions) && (
        <div className={styles.header}>
          <div>
            {title && <h2 className={styles.title}>{title}</h2>}
            {description && <p className={styles.description}>{description}</p>}
          </div>
          {actions && <div className={styles.actions}>{actions}</div>}
        </div>
      )}
      {children}
    </Tag>
  );
}
