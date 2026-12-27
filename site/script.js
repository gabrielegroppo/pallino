'use strict';

const text = window.STRINGS;
const images = (document.documentElement.dataset.root || '') + 'assets/screenshots/';

document.querySelector('#year').textContent = new Date().getFullYear();

const header = document.querySelector('.site-header');
const menu = header.querySelector('.menu-toggle');
function setMenu(open) {
  header.classList.toggle('menu-open', open);
  menu.setAttribute('aria-expanded', String(open));
}
menu.addEventListener('click', () => setMenu(menu.getAttribute('aria-expanded') !== 'true'));
document.addEventListener('click', event => {
  if (!header.contains(event.target) || event.target.closest('a')) setMenu(false);
});
document.addEventListener('focusin', event => {
  if (!header.contains(event.target)) setMenu(false);
});
document.addEventListener('keydown', event => {
  if (event.key === 'Escape' && header.classList.contains('menu-open')) {
    setMenu(false);
    menu.focus();
  }
});
window.matchMedia('(max-width: 995px)').addEventListener('change', () => setMenu(false));
const updateHeader = () => header.classList.toggle('scrolled', window.scrollY > 8);
updateHeader();
window.addEventListener('scroll', updateHeader, { passive: true });

// One set of tasks. Changing spaces filters it without losing any ticks.
const filters = document.querySelectorAll('.space-filter button');
const tasks = [...document.querySelectorAll('.day-task')];
function updateCount() {
  const visible = tasks.filter(task => !task.hidden);
  const done = visible.filter(task => task.getAttribute('aria-pressed') === 'true');
  document.querySelector('.day-count').textContent = text.completed(done.length, visible.length);
}
filters.forEach(filter => {
  filter.addEventListener('click', () => {
    const space = filter.dataset.space;
    filters.forEach(button => button.setAttribute('aria-pressed', String(button === filter)));
    tasks.forEach(task => {
      task.hidden = space !== 'all' && task.dataset.space !== space;
    });
    updateCount();
  });
});
tasks.forEach(task => {
  task.addEventListener('click', () => {
    task.setAttribute('aria-pressed', String(task.getAttribute('aria-pressed') !== 'true'));
    updateCount();
  });
});

// Each tab list controls a single panel whose pictures and caption change together.
function wireTabs(selector, show) {
  const row = document.querySelector(selector);
  const tabs = [...row.querySelectorAll('[role="tab"]')];
  const panel = document.getElementById(tabs[0].getAttribute('aria-controls'));
  function select(chosen) {
    if (chosen.getAttribute('aria-selected') === 'true') return;
    tabs.forEach(tab => {
      tab.setAttribute('aria-selected', String(tab === chosen));
      tab.tabIndex = tab === chosen ? 0 : -1;
    });
    panel.setAttribute('aria-labelledby', chosen.id);
    show(chosen, panel);
  }
  tabs.forEach((tab, index) => {
    tab.addEventListener('click', () => select(tab));
    tab.addEventListener('keydown', event => {
      const vertical = row.getAttribute('aria-orientation') === 'vertical';
      let next;
      if (event.key === 'ArrowRight' || (vertical && event.key === 'ArrowDown')) next = (index + 1) % tabs.length;
      if (event.key === 'ArrowLeft' || (vertical && event.key === 'ArrowUp')) next = (index + tabs.length - 1) % tabs.length;
      if (event.key === 'Home') next = 0;
      if (event.key === 'End') next = tabs.length - 1;
      if (next === undefined) return;
      event.preventDefault();
      tabs[next].focus();
      select(tabs[next]);
    });
  });
}

function setShot(button, file, caption) {
  const image = button.querySelector('img');
  button.dataset.image = images + file;
  button.dataset.caption = caption;
  button.setAttribute('aria-label', text.zoomLabel(caption));
  image.alt = caption;
  image.src = button.dataset.image;
}

function androidFile(key) {
  return key === 'focus' ? 'focus.webp' : `android-${key}.png`;
}

wireTabs('.android-tabs', (tab, panel) => {
  const key = tab.dataset.screen;
  const screen = text.android[key];
  const focus = key === 'focus';
  // Focus is from the earlier gallery and already includes both system bars.
  panel.classList.toggle('has-bars', focus);
  const button = panel.querySelector('.screenshot-open');
  const image = button.querySelector('img');
  image.width = focus ? 1080 : 540;
  image.height = focus ? 2424 : 1199;
  setShot(button, androidFile(key), screen.caption);
  document.querySelector('#android-copy').textContent = screen.copy;
});

wireTabs('.web-tabs', (tab, panel) => {
  const key = tab.dataset.webScreen;
  const screen = text.web[key];
  setShot(panel.querySelector('.web-window button'), `web-${key}.webp`, screen.desktop);
  setShot(panel.querySelector('.pixel button'), `pwa-${key}.webp`, screen.phone);
  document.querySelector('#web-caption').textContent = screen.copy;
});

// Leave the sixteen secondary Android screenshots unloaded until requested.
const gallery = document.querySelector('.tour-gallery');
function populateGallery() {
  const grid = gallery.querySelector('.tour-gallery-grid');
  if (!gallery.open || grid.childElementCount) return;
  for (const [file, caption] of Object.entries(text.gallery)) {
    const button = document.createElement('button');
    button.className = 'screenshot-open';
    const img = new Image(1080, 2424);
    img.loading = 'lazy';
    button.append(img, caption);
    setShot(button, file + '.webp', caption);
    grid.append(button);
  }
}
gallery.addEventListener('toggle', populateGallery);
populateGallery();

// The hero, tabs and gallery use the same keyboard-accessible native viewer.
const viewer = document.querySelector('#screenshot-viewer');
const viewerImage = viewer.querySelector('.viewer-image');
const stage = viewer.querySelector('.viewer-stage');
const zoom = viewer.querySelector('.viewer-zoom');
let imageTrigger, collection, index;

function setZoom(active, x, y) {
  zoom.setAttribute('aria-pressed', String(active));
  viewer.classList.toggle('zoomed', active);
  if (!active) {
    stage.removeAttribute('tabindex');
    stage.scrollTo(0, 0);
    return;
  }
  const landscape = viewerImage.naturalWidth > viewerImage.naturalHeight;
  viewerImage.classList.toggle('landscape', landscape);
  stage.tabIndex = 0;
  stage.focus({ preventScroll: true });
  // The button starts on the task list. Tapping the image zooms around the tap.
  const centerX = x ?? (landscape ? .32 : .5);
  const centerY = y ?? 0;
  stage.scrollTo(centerX * viewerImage.width - stage.clientWidth / 2,
                 centerY * viewerImage.height - stage.clientHeight / 2);
}

function showImage(offset) {
  setZoom(false);
  index = (index + offset + collection.length) % collection.length;
  const { image, caption } = collection[index];
  viewerImage.src = image;
  viewerImage.alt = caption;
  viewer.querySelector('.viewer-caption').textContent =
    (index + 1) + ' / ' + collection.length + ' · ' + caption;
}

document.addEventListener('click', event => {
  const trigger = event.target.closest('.screenshot-open');
  if (!trigger) return;
  imageTrigger = trigger;
  const group = trigger.closest('.hero-preview, .web-pair, .tour-gallery-grid');
  if (group) {
    const buttons = [...group.querySelectorAll('.screenshot-open')];
    collection = buttons.map(button => button.dataset);
    index = buttons.indexOf(trigger);
  } else {
    // The Android tabs share one picture. Browsing here leaves the page as it was.
    const tabs = [...document.querySelectorAll('.android-tabs [data-screen]')];
    collection = tabs.map(({ dataset: { screen } }) => ({
      image: images + androidFile(screen),
      caption: text.android[screen].caption
    }));
    index = tabs.findIndex(tab => tab.getAttribute('aria-selected') === 'true');
  }
  showImage(0);
  viewer.showModal();
  document.body.classList.add('viewer-open');
});

zoom.addEventListener('click', () => setZoom(!viewer.classList.contains('zoomed')));
viewerImage.addEventListener('click', event =>
  setZoom(!viewer.classList.contains('zoomed'), event.offsetX / viewerImage.width, event.offsetY / viewerImage.height));
viewer.querySelector('.viewer-prev').addEventListener('click', () => showImage(-1));
viewer.querySelector('.viewer-next').addEventListener('click', () => showImage(1));
viewer.querySelector('.viewer-close').addEventListener('click', () => viewer.close());
viewer.addEventListener('click', event => {
  if (event.target === viewer || event.target === stage) viewer.close();
});
viewer.addEventListener('keydown', event => {
  if (viewer.classList.contains('zoomed')) return; // Arrow keys pan a zoomed image.
  if (event.key === 'ArrowLeft' || event.key === 'ArrowRight') {
    event.preventDefault();
    showImage(event.key === 'ArrowLeft' ? -1 : 1);
  }
});
viewer.addEventListener('close', () => {
  document.body.classList.remove('viewer-open');
  imageTrigger.focus({ preventScroll: true });
});
