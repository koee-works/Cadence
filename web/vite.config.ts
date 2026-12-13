import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  // BASE_PATH is set by the release workflow for GitHub Pages project sites (e.g. "/Cadence/").
  base: process.env.BASE_PATH ?? '/',
  plugins: [react()],
});
