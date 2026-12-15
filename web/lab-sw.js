/* 大物实验离线缓存（只覆盖实验页需要的静态资源，不缓存反馈/评价 API）
   作用域是整个站点，但 fetch 里用白名单限制在 lab.html + libs/ + books/ + images/，
   否则会把评价页等整站一起缓存，更新会滞后。 */
var CACHE = 'dw-lab-2.6.7-r39';
var CORE = ['./lab.html', './manifest.webmanifest',
  './libs/chart.umd.js?v=2.5.8', './libs/html2canvas.min.js?v=2.5.8',
  './libs/tex-svg.js?v=2.5.1'];

self.addEventListener('install', function (event) {
  event.waitUntil(caches.open(CACHE).then(function (cache) {
    return cache.addAll(CORE);
  }).then(function () { return self.skipWaiting(); }));
});

self.addEventListener('activate', function (event) {
  event.waitUntil(caches.keys().then(function (keys) {
    return Promise.all(keys.map(function (k) {
      if (k !== CACHE && k.indexOf('dw-lab-') === 0) return caches.delete(k);
    }));
  }).then(function () { return self.clients.claim(); }));
});

self.addEventListener('fetch', function (event) {
  var req = event.request;
  if (req.method !== 'GET') return;
  var url = new URL(req.url);
  if (url.origin !== self.location.origin) return;
  if (url.pathname.indexOf('/api/') >= 0) return;

  var path = url.pathname;
  var isLabPage = /\/lab(\.html)?$/.test(path);
  var isLabAsset = path.indexOf('/libs/') >= 0 || path.indexOf('/books/') >= 0 ||
    path.indexOf('/images/') >= 0;

  // 打开实验页：优先网络，断网回退到缓存；/lab 与 /lab.html 行为一致
  if (req.mode === 'navigate') {
    if (!isLabPage) return;
    event.respondWith(fetch(req).catch(function () {
      return caches.match('./lab.html');
    }));
    return;
  }

  // 只接管实验页的静态资源：缓存优先（忽略 ?v= 查询参数），命中后后台 revalidate
  if (!isLabAsset) return;
  event.respondWith(caches.match(req, { ignoreSearch: true }).then(function (hit) {
    if (hit) {
      fetch(req).then(function (resp) {
        if (!resp || !resp.ok) return;
        var copy = resp.clone();
        caches.open(CACHE).then(function (cache) { cache.put(req, copy); });
      }).catch(function () {});
      return hit;
    }
    return fetch(req).then(function (resp) {
      if (!resp || !resp.ok) return resp;
      var copy = resp.clone();
      caches.open(CACHE).then(function (cache) { cache.put(req, copy); });
      return resp;
    });
  }));
});



