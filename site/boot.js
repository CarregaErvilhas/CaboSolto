// Runs in <head>, before first paint: applies saved theme without FOUC.
// External same-origin script so strict `script-src 'self'` CSP holds.
(function () {
  var KEY = 'cabosolto.theme';
  function read() {
    try {
      var v = localStorage.getItem(KEY);
      return v === 'light' || v === 'dark' ? v : 'auto';
    } catch (e) {
      return 'auto';
    }
  }
  function apply(theme) {
    var r = document.documentElement;
    var meta = document.querySelector && document.querySelector('meta[name="color-scheme"]');
    if (theme === 'light' || theme === 'dark') {
      r.setAttribute('data-theme', theme);
      if (meta) meta.setAttribute('content', theme);
    } else {
      r.removeAttribute('data-theme');
      if (meta) meta.setAttribute('content', 'light dark');
    }
  }
  function set(theme) {
    var next = theme === 'light' || theme === 'dark' ? theme : 'auto';
    try {
      if (next === 'auto') localStorage.removeItem(KEY);
      else localStorage.setItem(KEY, next);
    } catch (e) {}
    apply(next);
    return next;
  }
  apply(read());
  window.CABOSOLTO_THEME = { key: KEY, read: read, apply: apply, set: set };
})();
