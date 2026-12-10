import { defineConfig } from "vitest/config";
import react from "@vitejs/plugin-react";

// The production app is served by Spring Boot under /ui. Vite only runs in
// development, tests and the build; there is no Node server at runtime.
export default defineConfig({
  base: "/ui/",
  plugins: [react()],
  server: {
    port: 5173,
    strictPort: true,
    proxy: {
      "/api": "http://127.0.0.1:8080",
      "/document": "http://127.0.0.1:8080",
      "/admin": "http://127.0.0.1:8080",
      "/actuator": "http://127.0.0.1:8080",
    },
  },
  build: {
    outDir: "dist",
    emptyOutDir: true,
    sourcemap: false,
    target: "es2022",
  },
  test: {
    environment: "jsdom",
    globals: true,
    setupFiles: ["./tests/setup.ts"],
    include: ["tests/unit/**/*.test.{ts,tsx}"],
    css: true,
    restoreMocks: true,
  },
});
