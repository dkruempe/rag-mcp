import { useCallback, useEffect, useState } from "react";

export type ThemeChoice = "system" | "light" | "dark";

const KEY = "kb-theme";

function read(): ThemeChoice {
  const value = window.localStorage.getItem(KEY);
  return value === "light" || value === "dark" ? value : "system";
}

export function useTheme() {
  const [theme, setTheme] = useState<ThemeChoice>(read);

  useEffect(() => {
    if (theme === "system") {
      delete document.documentElement.dataset.theme;
    } else {
      document.documentElement.dataset.theme = theme;
    }
    window.localStorage.setItem(KEY, theme);
  }, [theme]);

  const toggle = useCallback(() => {
    // Three states: the automatic mode must stay reachable after the first
    // click (system -> dark -> light -> system).
    setTheme((current) => {
      if (current === "system") {
        return "dark";
      }
      return current === "dark" ? "light" : "system";
    });
  }, []);

  return { theme, setTheme, toggle };
}
