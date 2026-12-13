import { useEffect } from "react";
import { useLocation } from "react-router-dom";

const TITLES: Array<[RegExp, string]> = [
  [/^\/$/, "Dashboard"],
  [/^\/search/, "Search"],
  [/^\/documents$/, "Documents"],
  [/^\/document\/[^/]+\/source/, "Source"],
  [/^\/document\/[^/]+\/pdf\/view/, "PDF viewer"],
  [/^\/document\//, "Document"],
  [/^\/status/, "Status"],
  [/^\/help/, "Help"],
  [/^\/admin\/login/, "Admin sign in"],
  [/^\/admin\/jobs\//, "Admin job"],
  [/^\/admin\/jobs/, "Admin jobs"],
  [/^\/admin\/sources/, "Admin sources"],
  [/^\/admin\/documents/, "Admin documents"],
  [/^\/admin\/backups/, "Admin backups"],
  [/^\/admin\/import/, "Admin import"],
  [/^\/admin\/evals/, "Evaluation Lab"],
  [/^\/admin\/ranking/, "Ranking"],
  [/^\/admin\/optimizer\/runs\//, "Optimizer run"],
  [/^\/admin\/optimizer/, "Optimizer"],
  [/^\/admin\/settings/, "Admin settings"],
  [/^\/admin/, "Admin"],
];

const NOT_FOUND_TITLE = "Page not found · kb";

export function TitleManager() {
  const { pathname } = useLocation();
  useEffect(() => {
    const match = TITLES.find(([pattern]) => pattern.test(pathname));
    document.title = match ? `${match[1]} · kb` : NOT_FOUND_TITLE;
  }, [pathname]);
  return null;
}
