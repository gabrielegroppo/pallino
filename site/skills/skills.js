'use strict';

// The gallery of skills and the page of each one (#its-id), from library/catalog.json and the SKILL.md files. What comes
// from there is always written as text, never as markup: one day the library may be read from somewhere else.
{
  const text = window.STRINGS;
  const main = document.querySelector('#main');
  const LIBRARY = new URL(main.dataset.library, location.href);
  const ICONS = main.dataset.icons;
  const SOURCE = 'https://github.com/GabrieleGroppo/pallino/blob/main/site/skills/library/';
  const ASSISTANTS = [['claude', 'Claude'], ['mistral', 'Mistral'], ['google', 'Google'], ['ollama', 'Ollama']];
  const KINDS = ['all', 'schedule', 'event', 'ask'];

  const gallery = document.querySelector('#gallery');
  const page = document.querySelector('#skill');
  const editor = document.querySelector('#prompt-text');
  const status = page.querySelector('.skill-status');

  let categories = [];
  let skills = [];
  let current = null; // the skill whose page is open
  let front = ''; // the lines of its SKILL.md above the prompt
  let original = ''; // its prompt as it is in the library
  let group = 'all';
  let kind = 'all';
  let galleryScroll = 0;

  /** An element: el('p.small', {title: 'x'}, 'text', child…). */
  function el(name, attributes = {}, ...children) {
    const [tag, ...classes] = name.split('.');
    const node = document.createElement(tag);
    if (classes.length) node.className = classes.join(' ');
    for (const [key, value] of Object.entries(attributes)) node.setAttribute(key, value);
    node.append(...children);
    return node;
  }
  function icon(name) {
    const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    const use = document.createElementNS('http://www.w3.org/2000/svg', 'use');
    use.setAttribute('href', `${ICONS}#${name}`);
    svg.setAttribute('aria-hidden', 'true');
    svg.append(use);
    return svg;
  }
  const own = item => item[text.language];
  const categoryOf = skill => categories.find(category => category.id === skill.category);

  /** A drawing on the shape of its category, in the colours of a space. */
  function badge(look, name) {
    const node = el('span.badge', { 'data-look': look, 'aria-hidden': 'true' });
    node.append(icon(`shape-${look}`), icon(name));
    return node;
  }

  /** What the skill leaves in Pallino: two tasks, or a note. */
  function preview(skill) {
    const example = own(skill).example;
    const sheet = el('div.sheet', { 'data-look': categoryOf(skill).look });
    if (example.tasks) {
      for (const [title, detail] of example.tasks) {
        const row = el('p.sheet-task', {}, icon(`shape-${categoryOf(skill).look}`), el('b', {}, title));
        if (detail) row.append(el('span', {}, detail));
        sheet.append(row);
      }
    } else {
      sheet.classList.add('sheet-note');
      sheet.append(el('b', {}, example.note), ...example.lines.map(line => el('p', {}, line)));
    }
    return sheet;
  }

  function card(skill) {
    const { title, about } = own(skill);
    const look = categoryOf(skill).look;
    const when = el('p.card-when', {}, icon(skill.when.kind), el('span', {}, own(skill.when)));
    return el('a.card', { href: `#${skill.id}`, 'data-look': look },
      el('div.card-sheet', { 'aria-hidden': 'true' }, preview(skill)),
      badge(look, skill.icon),
      el('h3', {}, title), el('p', {}, about), when);
  }

  // The gallery

  function filters() {
    const groups = document.querySelector('.market-groups');
    const choose = (id, content, count) => {
      const button = el('button', { type: 'button', 'data-group': id }, ...content, el('small', {}, String(count)));
      button.addEventListener('click', () => { group = id; filter(); });
      return button;
    };
    groups.append(choose('all', [el('span.badge.badge-all', { 'aria-hidden': 'true' }), text.all], skills.length));
    for (const category of categories) {
      const count = skills.filter(skill => skill.category === category.id).length;
      groups.append(choose(category.id, [badge(category.look, category.id), own(category).name], count));
    }
    const kinds = document.querySelector('.market-kinds');
    for (const id of KINDS) {
      const button = el('button', { type: 'button', 'data-kind': id });
      if (id !== 'all') button.append(icon(id));
      button.append(text.kinds[id]);
      button.addEventListener('click', () => { kind = id; filter(); });
      kinds.append(button);
    }
    document.querySelector('.market-reset').addEventListener('click', () => { group = kind = 'all'; filter(); });
  }

  function sections() {
    const list = document.querySelector('.market-sections');
    for (const category of categories) {
      const { name, about } = own(category);
      const cards = el('div.cards');
      for (const skill of skills.filter(s => s.category === category.id)) {
        const node = card(skill);
        node.dataset.kind = skill.when.kind;
        cards.append(node);
      }
      const heading = el('header', {}, badge(category.look, category.id), el('h2', {}, name), el('p', {}, about));
      list.append(el('section', { 'data-group': category.id }, heading, cards));
    }
  }

  function filter() {
    for (const button of document.querySelectorAll('.market-groups button')) {
      button.setAttribute('aria-pressed', String(button.dataset.group === group));
    }
    for (const button of document.querySelectorAll('.market-kinds button')) {
      button.setAttribute('aria-pressed', String(button.dataset.kind === kind));
    }
    let some = false;
    for (const section of document.querySelectorAll('.market-sections section')) {
      let here = false;
      for (const node of section.querySelectorAll('.card')) {
        node.hidden = kind !== 'all' && node.dataset.kind !== kind;
        here ||= !node.hidden;
      }
      section.hidden = !here || (group !== 'all' && section.dataset.group !== group);
      some ||= !section.hidden;
    }
    document.querySelector('.market-empty').hidden = some;
  }

  // The assistant: one choice for the whole site, remembered in this browser

  function remembered() {
    try {
      const saved = localStorage.getItem('pallino-assistant');
      if (ASSISTANTS.some(([id]) => id === saved)) return saved;
    } catch { /* storage may be off */ }
    return 'claude';
  }
  let assistant = remembered();

  function assistants() {
    for (const place of document.querySelectorAll('.assistants')) {
      for (const [id, name] of ASSISTANTS) {
        const button = el('button', { type: 'button', 'data-assistant': id }, name);
        button.addEventListener('click', () => {
          assistant = id;
          try { localStorage.setItem('pallino-assistant', id); } catch { /* storage may be off */ }
          showAssistant();
        });
        place.append(button);
      }
    }
    showAssistant();
  }
  function showAssistant() {
    for (const button of document.querySelectorAll('.assistants button')) {
      button.setAttribute('aria-pressed', String(button.dataset.assistant === assistant));
    }
    for (const panel of document.querySelectorAll('.assistant-panel')) panel.hidden = panel.dataset.assistant !== assistant;
    status.textContent = '';
  }

  // The page of a skill

  const fileOf = skill => `${text.language}/${skill.id}/SKILL.md`;
  const prompt = () => editor.value.trim();
  /** When it runs where only a clock can start it. */
  const clock = skill => skill.when.otherwise ?? skill.when;
  const messages = {
    prompt,
    schedule: () => text.schedule(own(current).title, own(clock(current)), prompt()),
    automation: () => text.automation(own(clock(current)), prompt())
  };

  function links() {
    const message = encodeURIComponent(current.when.kind === 'schedule' ? messages.schedule() : prompt());
    const addresses = {
      claude: `https://claude.ai/new?q=${message}`,
      'claude-desktop': `claude://claude.ai/new?q=${message}`
    };
    for (const link of page.querySelectorAll('[data-open]')) link.href = addresses[link.dataset.open];
  }

  const skillFile = () => `${front}\n${prompt()}\n`;

  function commands() {
    const { id, uses } = current;
    const folder = `~/.claude/skills/${id}`;
    const tools = ['mcp__pallino', 'Skill', ...(uses.includes('web') ? ['WebFetch', 'WebSearch'] : [])].join(' ');
    const run = `ollama launch claude --model qwen3.5 --yes -- -p "${text.run(id)}" --allowedTools ${tools}`;
    // Changed here, the skill is in the command itself; as it was, it is taken from the library.
    const save = prompt() === original
      ? `curl -fsSL ${new URL(fileOf(current), LIBRARY)} -o ${folder}/SKILL.md`
      : `cat > ${folder}/SKILL.md <<'SKILL_END'\n${skillFile()}SKILL_END`;
    const lines = {
      save: `mkdir -p ${folder}\n${save}`,
      run,
      cron: `${clock(current).cron} bash -lc '${run}'`
    };
    for (const code of page.querySelectorAll('[data-command]')) code.textContent = lines[code.dataset.command] ?? '';
  }

  async function open(skill) {
    current = skill;
    front = '';
    const { title, about } = own(skill);
    const category = categoryOf(skill);
    document.title = `${title} · Pallino`;
    page.dataset.look = category.look;
    page.querySelector('.skill-badge').replaceChildren(icon(`shape-${category.look}`), icon(skill.icon));
    page.querySelector('#skill-title').textContent = title;
    page.querySelector('.skill-about').textContent = about;
    page.querySelector('.skill-preview').replaceChildren(preview(skill));
    page.querySelector('.fact-when').replaceChildren(icon(skill.when.kind), el('span', {}, own(skill.when)));
    page.querySelector('.fact-uses').textContent = ['Pallino', ...skill.uses.map(use => text.uses[use])].join(', ');
    page.querySelector('.fact-access').replaceChildren(...['project', 'note', 'task'].filter(type => skill.access[type]).map(type => {
      const names = { project: 'Projects', note: 'Notes', task: 'Tasks' }; // as the app writes them
      return el('span.access', {}, el('b', {}, names[type]), ...skill.access[type].map(action => el('i', {}, action)));
    }));
    page.querySelector('.prompt-source').href = SOURCE + fileOf(skill);
    page.querySelector('#more-heading').textContent = text.more(own(category).name);
    page.querySelector('.skill-more .cards').replaceChildren(...skills.filter(s => s !== skill && s.category === skill.category).map(card));
    for (const node of page.querySelectorAll('[data-kind]')) {
      if (!node.closest('.card')) node.hidden = !node.dataset.kind.split(' ').includes(skill.when.kind);
    }
    for (const node of page.querySelectorAll('.event-only')) node.hidden = skill.when.kind !== 'event';
    for (const node of page.querySelectorAll('.event-name')) node.textContent = text.events[skill.when.event] ?? '';
    for (const node of page.querySelectorAll('.otherwise')) node.textContent = own(clock(skill));
    status.textContent = '';
    original = editor.value = '';
    editor.disabled = true;
    links();
    commands();
    try {
      const response = await fetch(new URL(fileOf(skill), LIBRARY));
      if (!response.ok) throw new Error(response.status);
      const file = await response.text();
      if (current !== skill) return; // another one was opened in the meantime
      const parts = /^(---\n[\s\S]*?\n---\n)\s*([\s\S]*)$/.exec(file);
      front = parts?.[1] ?? '';
      original = editor.value = (parts?.[2] ?? file).trimEnd();
      editor.disabled = false;
      links();
    } catch {
      if (current === skill) status.textContent = text.failed;
    }
  }

  /** Copies it, or answers false. */
  async function copy(what) {
    try {
      await navigator.clipboard.writeText(what);
      return true;
    } catch {
      return false;
    }
  }

  function download() {
    const file = URL.createObjectURL(new Blob([skillFile()], { type: 'text/markdown' }));
    el('a', { href: file, download: `${current.id}.md` }).click();
    setTimeout(() => URL.revokeObjectURL(file), 1000);
  }

  editor.addEventListener('input', () => { links(); commands(); });
  page.addEventListener('click', async event => {
    const button = event.target.closest('[data-copy], [data-copy-command], [data-download]');
    if (!button) return;
    if ('download' in button.dataset) return download();
    const { copy: message, copyCommand: command } = button.dataset;
    event.preventDefault();
    const done = await copy(command ? page.querySelector(`[data-command="${command}"]`).textContent : messages[message]());
    const here = button.closest('.assistant-panel') && !command;
    status.textContent = done ? text.copied[here ? assistant : 'other'] : text.notCopied;
    button.classList.toggle('copied', done);
    setTimeout(() => button.classList.remove('copied'), 1600);
    if (done && button.href) window.open(button.href, '_blank', 'noopener');
  });

  // Where we are: the gallery, one of its places (#connect) or a skill (#its-id)

  function route() {
    const id = decodeURIComponent(location.hash.slice(1));
    const skill = skills.find(s => s.id === id);
    const wasOpen = !page.hidden;
    for (const link of document.querySelectorAll('a[hreflang]')) link.hash = location.hash; // the same skill, in the other language
    if (skill && !wasOpen) galleryScroll = window.scrollY;
    gallery.hidden = Boolean(skill);
    page.hidden = !skill;
    if (skill) {
      open(skill);
      window.scrollTo({ top: 0, behavior: 'instant' });
      page.querySelector('#skill-title').focus({ preventScroll: true });
      return;
    }
    current = null;
    document.title = text.site;
    if (!wasOpen) return;
    const place = id && document.getElementById(id);
    if (place) place.scrollIntoView({ behavior: 'instant' });
    else window.scrollTo({ top: galleryScroll, behavior: 'instant' });
  }

  // The browser would put the scroll back before the right part of the page is there.
  history.scrollRestoration = 'manual';
  addEventListener('hashchange', route);

  assistants();
  fetch(new URL('catalog.json', LIBRARY)).then(response => {
    if (!response.ok) throw new Error(response.status);
    return response.json();
  }).then(catalog => {
    ({ categories, skills } = catalog);
    filters();
    sections();
    filter();
    if (location.hash) route();
    const place = !current && location.hash && document.getElementById(location.hash.slice(1));
    if (place) place.scrollIntoView({ behavior: 'instant' });
  }).catch(() => {
    document.querySelector('.market-sections').textContent = text.failed;
  });
}
