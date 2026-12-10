import type { ReactNode } from "react";
import { Button, Dialog } from "../ui";

export function ConfirmDialog({
  open,
  title,
  description,
  confirmLabel = "Confirm",
  danger = false,
  busy = false,
  onConfirm,
  onDismiss,
}: {
  open: boolean;
  title: string;
  description: ReactNode;
  confirmLabel?: string;
  danger?: boolean;
  busy?: boolean;
  onConfirm: () => void;
  onDismiss: () => void;
}) {
  return (
    <Dialog
      open={open}
      title={title}
      description={typeof description === "string" ? description : undefined}
      onDismiss={onDismiss}
      size="sm"
      footer={
        <>
          <Button onClick={onDismiss} disabled={busy}>
            Cancel
          </Button>
          <Button variant={danger ? "danger" : "primary"} loading={busy} onClick={onConfirm}>
            {confirmLabel}
          </Button>
        </>
      }
    >
      {typeof description !== "string" && <div>{description}</div>}
    </Dialog>
  );
}
