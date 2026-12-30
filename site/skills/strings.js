'use strict';

// Text written by skills.js. The rest is in the page, and what each skill says is in library/.
window.STRINGS = {
  language: 'en',
  site: 'Skills for your AI assistant · Pallino',
  all: 'All',
  kinds: { all: 'All', schedule: 'On a schedule', event: 'When something happens', ask: 'When you ask' },
  uses: { mail: 'Gmail', calendar: 'Google Calendar', github: 'GitHub', web: 'Web search' },
  events: { issue: 'Issue', release: 'Release' },
  more: group => `More in ${group}`,
  copied: { claude: 'Copied. Paste it into the new task.', mistral: 'Copied. Now paste it into Vibe.', google: 'Copied. Now paste it into Antigravity.', other: 'Copied.' },
  notCopied: 'Your browser didn’t let me copy. Select the prompt and copy it by hand.',
  failed: 'The skills didn’t load. Reload the page, or read them on GitHub.',
  // What goes to the assistant: the request, then the skill.
  schedule: (title, when, prompt) => `Schedule this task for me: it runs ${when}, and its name is “${title}”.\n\n${prompt}`,
  automation: (when, prompt) => `/automation ${when}, do this:\n\n${prompt}`,
  run: id => `Use the ${id} skill`
};
