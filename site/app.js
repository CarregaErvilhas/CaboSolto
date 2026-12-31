// Page controller for Cabo Solto: three-state theme popover (synced across tabs)
// and, on the game page, mounting volta-ui.js with Nominatim geocoding.
import { mount } from './volta-ui.js';
import { findPlace } from './nominatim.js';
import { streets } from './streets.js';

const themeApi = window.CABOSOLTO_THEME;
const themeButtons = Array.from(document.querySelectorAll('[data-theme-choice]'));

function syncThemeButtons() {
  if (!themeApi || !themeButtons.length) return;
  const current = themeApi.current();
  for (const btn of themeButtons) {
    btn.setAttribute('aria-pressed', btn.getAttribute('data-theme-choice') === current ? 'true' : 'false');
  }
}

if (themeApi && themeButtons.length) {
  syncThemeButtons();
  for (const btn of themeButtons) {
    btn.addEventListener('click', () => {
      themeApi.set(btn.getAttribute('data-theme-choice') || 'auto');
      syncThemeButtons();
    });
  }
  window.addEventListener('storage', (e) => {
    if (!e.key || e.key === themeApi.key) {
      themeApi.sync();
      syncThemeButtons();
    }
  });
}

const root = document.getElementById('volta');
if (root) {
  const lang = document.documentElement.lang.toLowerCase().startsWith('en') ? 'en' : 'pt';
  let lookup = 0;
  mount(root, {
    lang,
    // A megabyte or so in a city: not for whoever saves data, nor where the page
    // shows the sketch only (forced colours, volta.css).
    streets,
    wantsStreets: () => !navigator.connection?.saveData && !matchMedia('(forced-colors: active)').matches,
    geocode: (text, qLang) => {
      const mine = ++lookup;
      return findPlace(text, { lang: qLang, current: () => mine === lookup });
    },
  });
}
