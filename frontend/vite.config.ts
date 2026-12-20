import { defineConfig } from "vitest/config";
import vue from "@vitejs/plugin-vue";

// https://vite.dev/config/
export default defineConfig({
  plugins: [vue()],
  test: { environment: "happy-dom", include: ["src/**/*.test.ts"] },
  build: {
    chunkSizeWarningLimit: 1050,
    rolldownOptions: {
      onwarn(warning, defaultHandler) {
        if (warning.code === "INVALID_ANNOTATION" && warning.id?.includes("@vueuse")) {
          return;
        }
        defaultHandler(warning);
      },
      output: {
        codeSplitting: {
          groups: [
            // Highest priority first: @vue/runtime-* must land in vendor-vue
            // instead of being swallowed by the element-plus chunk.
            {
              name: "vendor-vue",
              test: /node_modules[\\/](vue|@vue|vue-router|pinia|@vueuse)/,
              priority: 40
            },
            { name: "vendor-three", test: /node_modules[\\/]three/, priority: 30 },
            { name: "vendor-echarts", test: /node_modules[\\/](echarts|zrender)/, priority: 20 },
            {
              name: "vendor-element-icons",
              test: /node_modules[\\/]@element-plus[\\/]icons-vue/,
              priority: 15
            },
            { name: "vendor-element-plus", test: /node_modules[\\/]element-plus/, priority: 10 }
          ]
        }
      }
    }
  },
  server: {
    proxy: {
      "/api": {
        target: "http://localhost:8080",
        changeOrigin: true
      },
      "/ws": {
        target: "ws://localhost:8080",
        changeOrigin: true,
        ws: true
      }
    }
  }
});
