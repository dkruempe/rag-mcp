import type { ReactNode } from "react";

export function MetricCard({
  label,
  value,
  hint,
}: {
  label: ReactNode;
  value: ReactNode;
  hint?: ReactNode;
}) {
  return (
    <article className="metric-card">
      <p className="metric-label">{label}</p>
      <p className="metric-value">{value}</p>
      {hint && <p className="metric-hint">{hint}</p>}
    </article>
  );
}

export function KeyValueList({
  items,
  title,
}: {
  items: Array<{ label: ReactNode; value: ReactNode; hint?: ReactNode }>;
  title?: string;
}) {
  return (
    <section className="key-value-card" aria-label={title}>
      {title && <h2>{title}</h2>}
      <dl className="key-value-list">
        {items.map((item, index) => (
          <div key={index} className="key-value-row">
            <dt>{item.label}</dt>
            <dd>
              {item.value}
              {item.hint && <span className="cell-sub">{item.hint}</span>}
            </dd>
          </div>
        ))}
      </dl>
    </section>
  );
}
