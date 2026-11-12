/// <reference types="node" />

import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// https://vite.dev/config/
export default defineConfig(({ command }) => ({
  // Relative at build time so that the `<base href>` the server writes into index.html decides
  // where the bundle is fetched from, and one build serves from the root and from a prefix. The
  // dev server has no such tag and always runs at the root.
  base: command === 'build' ? './' : '/',
  plugins: [react()],
  server: {
    proxy: {
      '/api/resolver': {
        target: process.env.BACKEND_URL ?? 'ws://localhost:8002',
        ws: true,
      },
      '/api': {
        target: process.env.BACKEND_URL ?? 'http://localhost:8002',
        changeOrigin: true,
      },
      '/media': {
        target: process.env.BACKEND_URL ?? 'http://localhost:8002',
        changeOrigin: true,
      },
    },
  },
}));
