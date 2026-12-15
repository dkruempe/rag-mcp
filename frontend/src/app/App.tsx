import { lazy, Suspense } from "react";
import type { ReactNode } from "react";
import { BrowserRouter, Navigate, Route, Routes, useSearchParams } from "react-router-dom";
import { AppShell } from "../components/layout/AppShell";
import { AdminShell } from "../components/layout/AdminShell";
import { LoadingState, ToastProvider } from "../components/ui";
import { AuthProvider } from "./AuthProvider";
import { ErrorBoundary } from "./ErrorBoundary";
import { LiveRegionProvider } from "./LiveRegion";
import { NotFoundPage } from "./NotFoundPage";
import { RouteEffects } from "./RouteEffects";
import { RequireAdmin } from "./RequireAdmin";
import { TitleManager } from "./TitleManager";
import { DashboardPage } from "../features/dashboard/DashboardPage";

const SearchPage = lazy(() =>
  import("../features/search/SearchPage").then((m) => ({ default: m.SearchPage })),
);
const DocumentsPage = lazy(() =>
  import("../features/documents/DocumentsPage").then((m) => ({ default: m.DocumentsPage })),
);
const DocumentPage = lazy(() =>
  import("../features/document-viewer/DocumentPage").then((m) => ({ default: m.DocumentPage })),
);
const SourcePage = lazy(() =>
  import("../features/document-viewer/SourcePage").then((m) => ({ default: m.SourcePage })),
);
const PdfViewerPage = lazy(() =>
  import("../features/document-viewer/PdfViewerPage").then((m) => ({ default: m.PdfViewerPage })),
);
const StatusPage = lazy(() =>
  import("../features/status/StatusPage").then((m) => ({ default: m.StatusPage })),
);
const HelpPage = lazy(() =>
  import("../features/help/HelpPage").then((m) => ({ default: m.HelpPage })),
);
const AdminLoginPage = lazy(() =>
  import("../features/auth/AdminLoginPage").then((m) => ({ default: m.AdminLoginPage })),
);
const AdminOverviewPage = lazy(() =>
  import("../features/admin/AdminOverviewPage").then((m) => ({ default: m.AdminOverviewPage })),
);
const AdminJobsPage = lazy(() =>
  import("../features/admin/AdminJobsPage").then((m) => ({ default: m.AdminJobsPage })),
);
const AdminJobPage = lazy(() =>
  import("../features/admin/AdminJobsPage").then((m) => ({ default: m.AdminJobPage })),
);
const AdminSourcesPage = lazy(() =>
  import("../features/admin/AdminSourcesPage").then((m) => ({ default: m.AdminSourcesPage })),
);
const AdminSourceFormPage = lazy(() =>
  import("../features/admin/AdminSourceFormPage").then((m) => ({ default: m.AdminSourceFormPage })),
);
const AdminDocumentsPage = lazy(() =>
  import("../features/admin/AdminDocumentsPage").then((m) => ({ default: m.AdminDocumentsPage })),
);
const AdminBackupsPage = lazy(() =>
  import("../features/admin/AdminBackupsPage").then((m) => ({ default: m.AdminBackupsPage })),
);
const AdminImportPage = lazy(() =>
  import("../features/admin/AdminImportPage").then((m) => ({ default: m.AdminImportPage })),
);
const AdminEvalsPage = lazy(() =>
  import("../features/admin/AdminEvalsPage").then((m) => ({ default: m.AdminEvalsPage })),
);
const AdminRankingPage = lazy(() =>
  import("../features/admin/AdminRankingPage").then((m) => ({ default: m.AdminRankingPage })),
);
const AdminOptimizerPage = lazy(() =>
  import("../features/admin/AdminOptimizerPage").then((m) => ({ default: m.AdminOptimizerPage })),
);
const OptimizerRunPage = lazy(() =>
  import("../features/admin/OptimizerRunPage").then((m) => ({ default: m.OptimizerRunPage })),
);
const AdminSettingsPage = lazy(() =>
  import("../features/admin/AdminSettingsPage").then((m) => ({ default: m.AdminSettingsPage })),
);

function PdfViewerRoute() {
  const [params] = useSearchParams();
  if (params.get("full") === "1") {
    return <PdfViewerPage full />;
  }
  return (
    <AppShell>
      <PdfViewerPage />
    </AppShell>
  );
}

function publicPage(page: ReactNode) {
  return <AppShell>{page}</AppShell>;
}

function adminPage(page: ReactNode) {
  return (
    <RequireAdmin>
      <AdminShell>{page}</AdminShell>
    </RequireAdmin>
  );
}

export function App() {
  return (
    <ErrorBoundary>
      <AuthProvider>
        <ToastProvider>
          <LiveRegionProvider>
            <BrowserRouter>
              <TitleManager />
              <RouteEffects />
              <Suspense fallback={<LoadingState label="Loading page…" />}>
                <Routes>
                  <Route path="/" element={publicPage(<DashboardPage />)} />
                  <Route path="/dashboard" element={<Navigate to="/" replace />} />
                  <Route path="/search" element={publicPage(<SearchPage />)} />
                  <Route path="/documents" element={publicPage(<DocumentsPage />)} />
                  <Route path="/document/:docId" element={publicPage(<DocumentPage />)} />
                  <Route path="/document/:docId/source" element={publicPage(<SourcePage />)} />
                  <Route path="/document/:docId/pdf/view" element={<PdfViewerRoute />} />
                  <Route path="/status" element={publicPage(<StatusPage />)} />
                  <Route path="/help" element={publicPage(<HelpPage />)} />

                  <Route path="/admin/login" element={publicPage(<AdminLoginPage />)} />
                  <Route path="/admin" element={adminPage(<AdminOverviewPage />)} />
                  <Route path="/admin/jobs" element={adminPage(<AdminJobsPage />)} />
                  <Route path="/admin/jobs/:jobId" element={adminPage(<AdminJobPage />)} />
                  <Route path="/admin/sources" element={adminPage(<AdminSourcesPage />)} />
                  <Route path="/admin/sources/new" element={adminPage(<AdminSourceFormPage />)} />
                  <Route
                    path="/admin/sources/:sourceId"
                    element={adminPage(<AdminSourceFormPage />)}
                  />
                  <Route path="/admin/documents" element={adminPage(<AdminDocumentsPage />)} />
                  <Route path="/admin/backups" element={adminPage(<AdminBackupsPage />)} />
                  <Route path="/admin/import" element={adminPage(<AdminImportPage />)} />
                  <Route path="/admin/evals" element={adminPage(<AdminEvalsPage />)} />
                  <Route path="/admin/ranking" element={adminPage(<AdminRankingPage />)} />
                  <Route path="/admin/optimizer" element={adminPage(<AdminOptimizerPage />)} />
                  <Route
                    path="/admin/optimizer/runs/:runId"
                    element={adminPage(<OptimizerRunPage />)}
                  />
                  <Route path="/admin/settings" element={adminPage(<AdminSettingsPage />)} />

                  <Route path="/ui/*" element={<Navigate to="/" replace />} />
                  <Route path="*" element={publicPage(<NotFoundPage />)} />
                </Routes>
              </Suspense>
            </BrowserRouter>
          </LiveRegionProvider>
        </ToastProvider>
      </AuthProvider>
    </ErrorBoundary>
  );
}
