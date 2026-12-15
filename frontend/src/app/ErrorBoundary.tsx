import { Component } from "react";
import type { ErrorInfo, ReactNode } from "react";
import { ErrorState } from "../components/ui";

interface Props {
  children: ReactNode;
}

interface State {
  error: Error | null;
}

export class ErrorBoundary extends Component<Props, State> {
  override state: State = { error: null };

  static getDerivedStateFromError(error: Error): State {
    return { error };
  }

  override componentDidCatch(error: Error, info: ErrorInfo) {
    console.error("Unhandled UI error", error, info.componentStack);
  }

  override render() {
    if (this.state.error) {
      return (
        <ErrorState
          title="The interface hit an unexpected error"
          action={
            <button type="button" onClick={() => window.location.reload()}>
              Reload
            </button>
          }
        >
          The error was not hidden from the browser console on purpose. Check the console and the
          server log, then reload.
        </ErrorState>
      );
    }
    return this.props.children;
  }
}
