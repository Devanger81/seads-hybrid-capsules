import { defineConfig } from "vite";

export default defineConfig({
  build: {
    target: "esnext",
    outDir: "dist",
    sourcemap: true
  },
  test: {
    environment: "node"
  }
});
