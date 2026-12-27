import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import { VitePWA } from 'vite-plugin-pwa';

export default defineConfig({
  // BASE_PATH is set by the release workflow for GitHub Pages project sites (e.g. "/Cadence/").
  base: process.env.BASE_PATH ?? '/',
  plugins: [
    react(),
    // Makes the web app installable (desktop and mobile) and usable offline.
    VitePWA({
      registerType: 'autoUpdate',
      includeAssets: ['icon.svg', 'apple-touch-icon.png'],
      manifest: {
        name: 'Cadence',
        short_name: 'Cadence',
        description:
          'Flexible routine time tracker with interval rules, activity chains, tags, reminders, and daily summaries.',
        theme_color: '#2B5B4E',
        background_color: '#2B5B4E',
        display: 'standalone',
        start_url: '.',
        scope: '.',
        icons: [
          { src: 'icon-192.png', sizes: '192x192', type: 'image/png' },
          { src: 'icon-512.png', sizes: '512x512', type: 'image/png' },
          { src: 'icon-maskable-512.png', sizes: '512x512', type: 'image/png', purpose: 'maskable' },
          { src: 'icon.svg', sizes: 'any', type: 'image/svg+xml' },
        ],
      },
      workbox: {
        globPatterns: ['**/*.{js,css,html,svg,png,jpg,woff2}'],
        // Notification taps (Log Now, Snooze, open) — see public/notification-sw.js.
        importScripts: ['notification-sw.js'],
        runtimeCaching: [
          {
            // Google Fonts, so the app keeps its typography offline.
            urlPattern: /^https:\/\/fonts\.(googleapis|gstatic)\.com\/.*/i,
            handler: 'StaleWhileRevalidate',
            options: {
              cacheName: 'google-fonts',
              expiration: { maxEntries: 20, maxAgeSeconds: 60 * 60 * 24 * 365 },
            },
          },
        ],
      },
    }),
  ],
});
