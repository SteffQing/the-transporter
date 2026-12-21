// Shows alerts for admins, also while the site is closed. The server sends the
// words and the page to open (backend/internal/push, Message.Web), so this file
// needs no Firebase code or settings. It caches nothing.
self.addEventListener("install", () => self.skipWaiting());
self.addEventListener("activate", (e) => e.waitUntil(self.clients.claim()));

self.addEventListener("push", (e) => {
  let data = {};
  try {
    data = e.data.json().data ?? {};
  } catch {
    // Browsers insist that every push shows something.
  }
  const path = data.path ?? "/";
  e.waitUntil(
    self.registration.showNotification(data.title ?? "Something is waiting", {
      body: data.body ?? "Open the admin site to see it.",
      icon: "/icon-192.png",
      tag: path, // a new alert replaces the last one of its kind
      renotify: true,
      data: { path },
    }),
  );
});

self.addEventListener("notificationclick", (e) => {
  e.notification.close();
  // Only ever a page of this site.
  const asked = new URL(e.notification.data?.path ?? "/", self.location.origin);
  const url = asked.origin === self.location.origin ? asked.href : self.location.origin;
  e.waitUntil(
    (async () => {
      const [open] = await self.clients.matchAll({ type: "window", includeUncontrolled: true });
      if (!open) return self.clients.openWindow(url);
      await open.focus();
      return open.navigate(url).catch(() => self.clients.openWindow(url));
    })(),
  );
});
