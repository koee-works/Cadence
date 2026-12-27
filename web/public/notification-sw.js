/*
 * Imported into the generated service worker (vite.config.ts → workbox.importScripts).
 * Handles taps on Cadence's system notifications, including the Log Now and Snooze buttons:
 * focuses an open Cadence window and tells it what was tapped, or opens one with the request
 * in the URL.
 */
self.addEventListener('notificationclick', (event) => {
  const notification = event.notification;
  const data = notification.data || {};
  notification.close();
  const action = event.action || 'open';
  event.waitUntil(
    (async () => {
      const windows = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
      if (windows.length > 0) {
        const client = windows[0];
        try {
          await client.focus();
        } catch (e) {
          // Focus can be refused; the message still gets through.
        }
        client.postMessage({ type: 'cadence-notification', action, routineId: data.routineId });
        return;
      }
      const url = new URL(self.registration.scope);
      url.searchParams.set('notification', action);
      if (data.routineId != null) url.searchParams.set('routine', String(data.routineId));
      await self.clients.openWindow(url.href);
    })(),
  );
});
