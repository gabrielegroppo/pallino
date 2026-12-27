'use strict';

const text = window.STRINGS;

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

// Rambler starts when it comes into view, once. Without this script the video has the browser's controls.
const video = document.querySelector('.rambler-screen video');
const toggle = document.querySelector('.video-toggle');
let started = false;
function start() {
  started = true;
  video.play().catch(() => {}); // Refused, for example to save power: the button is there.
}
function updateToggle() {
  const playing = !video.paused && !video.ended;
  toggle.classList.toggle('playing', playing);
  toggle.querySelector('span').textContent =
    playing ? toggle.dataset.pause : video.ended ? toggle.dataset.again : toggle.dataset.play;
}
video.controls = false;
toggle.hidden = false;
toggle.addEventListener('click', () => {
  if (video.paused || video.ended) start();
  else video.pause();
});
['play', 'pause', 'ended'].forEach(type => video.addEventListener(type, updateToggle));
if (!window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
  new IntersectionObserver((entries, observer) => {
    if (!entries.some(entry => entry.isIntersecting)) return;
    observer.disconnect();
    if (!started) start();
  }, { threshold: .6 }).observe(video);
}

// The pictures of the page open, in their order, in a native viewer that works from the keyboard.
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
  const buttons = [...document.querySelectorAll('.screenshot-open')];
  collection = buttons.map(button => button.dataset);
  index = buttons.indexOf(trigger);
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
