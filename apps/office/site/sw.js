// Before the website moved in, the app itself was served here and registered a
// service worker for the whole site. A browser that kept that worker would go on
// answering this address with the cached app, so this file replaces it: it takes
// over, removes itself and reloads its pages, which then come from the network.
// Nothing on the website registers it; it is only ever fetched as that old
// worker's update.
self.addEventListener('install', function () {
  self.skipWaiting();
});
self.addEventListener('activate', function (event) {
  event.waitUntil(self.registration.unregister().then(function () {
    return self.clients.matchAll({ type: 'window' });
  }).then(function (windows) {
    windows.forEach(function (w) {
      w.navigate(w.url);
    });
  }));
});
