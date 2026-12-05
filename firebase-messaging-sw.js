/* Orbit service worker: shows push notifications when the app is closed or in the background. */
importScripts('https://www.gstatic.com/firebasejs/10.14.1/firebase-app-compat.js', 'https://www.gstatic.com/firebasejs/10.14.1/firebase-messaging-compat.js');

const raw = new URL(self.location.href).searchParams.get('c');
if (raw) {
  try {
    firebase.initializeApp(JSON.parse(atob(raw)));
    const messaging = firebase.messaging();
    messaging.onBackgroundMessage((payload) => {
      const d = payload.data || {};
      return self.registration.showNotification(d.title || 'Orbit', {
        body: d.body || '',
        tag: d.tag || 'orbit',
        renotify: true,
        vibrate: [120, 60, 120],
        data: { url: './' }
      });
    });
  } catch (e) { /* config missing: local notifications still work */ }
}

self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', (e) => e.waitUntil(self.clients.claim()));
self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  event.waitUntil(self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then((list) => {
    for (const c of list) { if ('focus' in c) return c.focus(); }
    return self.clients.openWindow((event.notification.data && event.notification.data.url) || './');
  }));
});
