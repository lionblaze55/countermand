// Keeps the download buttons current between site builds: asks GitHub for the latest release
// and updates the links if a newer one is out. If the request fails, the built links stay.
(function () {
  // what each platform's download ends with, as in build.py
  var ends = { Android: ".apk", Linux: "-linux-x64.tar.gz" };
  var buttons = document.querySelectorAll("[data-download]");
  if (!buttons.length) return;
  fetch("https://api.github.com/repos/lionblaze55/countermand/releases/latest", { headers: { Accept: "application/vnd.github+json" } })
    .then(function (r) { return r.ok ? r.json() : null; })
    .then(function (rel) {
      if (!rel) return;
      buttons.forEach(function (b) {
        var file = (rel.assets || []).filter(function (a) { return a.name.endsWith(ends[b.dataset.download]); })[0];
        if (!file) return;
        b.href = file.browser_download_url;
        b.querySelector("[data-size]").textContent = (file.size / 1048576).toFixed(1) + " MB";
      });
      var date = new Date(rel.published_at).toLocaleDateString("en-US", { month: "long", day: "numeric", year: "numeric" });
      document.querySelectorAll("[data-latest-meta]").forEach(function (m) { m.textContent = rel.tag_name.replace(/^v/, "") + ", " + date; });
    })
    .catch(function () {});
})();

// On a phone the wiki's page list is one row you swipe along: start it at the page you're on.
(function () {
  var cur = document.querySelector(".wiki-nav a[aria-current]");
  if (cur && cur.parentElement.scrollWidth > cur.parentElement.clientWidth) {
    cur.parentElement.scrollLeft = cur.offsetLeft - cur.parentElement.clientWidth / 2 + cur.clientWidth / 2;
  }
})();

// The silent battle behind the top of the front page. The page comes first: until everything else has
// loaded there is only its first picture. It plays while it is on screen and the tab is in front, can be
// paused, and does not start by itself, or load, for anyone who asked for less motion or to save data.
(function () {
  var v = document.querySelector(".hero-film video"), b = document.querySelector(".hero-pause");
  if (!v || !window.IntersectionObserver) return;
  var calm = window.matchMedia("(prefers-reduced-motion: reduce)").matches || (navigator.connection && navigator.connection.saveData);
  var wanted = !calm, seen = true;
  function update() {
    b.textContent = wanted ? "Pause" : "Play";
    b.setAttribute("aria-label", b.textContent + " the background video");
    if (!wanted || !seen || document.hidden) { v.pause(); return; }
    if (!v.src) v.src = window.matchMedia("(max-width: 700px)").matches ? v.dataset.small : v.dataset.wide;
    // a phone saving its battery refuses to start it: then the button does
    v.play().catch(function (e) { if (e.name === "NotAllowedError") { wanted = false; update(); } });
  }
  function start() {
    b.hidden = false;
    b.addEventListener("click", function () { wanted = !wanted; update(); });
    v.addEventListener("playing", function () { v.classList.add("on"); });
    document.addEventListener("visibilitychange", update);
    new IntersectionObserver(function (l) { seen = l[l.length - 1].isIntersecting; update(); }).observe(v);
  }
  if (document.readyState === "complete") start(); else window.addEventListener("load", start);
})();
