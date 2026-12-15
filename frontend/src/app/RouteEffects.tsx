import { useEffect, useRef } from "react";
import { NavigationType, useLocation, useNavigationType } from "react-router-dom";

/**
 * Browser-like scroll restoration for the SPA plus a focus target after
 * client-side navigation. Without the focus move, keyboard and screen-reader
 * users stay on the clicked link while the page content has already changed.
 */
export function RouteEffects() {
  const location = useLocation();
  const navigationType = useNavigationType();
  const positions = useRef(new Map<string, number>());
  const firstRender = useRef(true);

  useEffect(() => {
    const key = location.key;
    const store = positions.current;
    let frame = 0;
    const save = () => {
      if (frame) {
        return;
      }
      frame = window.requestAnimationFrame(() => {
        frame = 0;
        store.set(key, window.scrollY);
      });
    };
    window.addEventListener("scroll", save, { passive: true });
    return () => {
      window.removeEventListener("scroll", save);
      if (frame) {
        window.cancelAnimationFrame(frame);
      }
      store.set(key, window.scrollY);
    };
  }, [location.key]);

  useEffect(() => {
    const main = document.getElementById("main");
    if (firstRender.current) {
      firstRender.current = false;
      return;
    }
    if (navigationType === NavigationType.Pop) {
      const saved = positions.current.get(location.key);
      window.scrollTo({ top: saved ?? 0, behavior: "auto" });
      return;
    }
    window.scrollTo({ top: 0, behavior: "auto" });
    if (main && !main.contains(document.activeElement)) {
      main.focus({ preventScroll: true });
    }
  }, [location.key, navigationType]);

  return null;
}
