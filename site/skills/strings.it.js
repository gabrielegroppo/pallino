'use strict';

// Testi scritti da skills.js. Gli altri sono nella pagina, e quello che dice ogni skill è in library/.
window.STRINGS = {
  language: 'it',
  site: 'Skill per il tuo assistente AI · Pallino',
  all: 'Tutte',
  kinds: { all: 'Tutte', schedule: 'A orario', event: 'Quando succede qualcosa', ask: 'Quando lo chiedi' },
  uses: { mail: 'Gmail', calendar: 'Google Calendar', github: 'GitHub', web: 'Ricerca sul web' },
  events: { issue: 'Issue', release: 'Release' },
  more: group => `Altre in ${group}`,
  copied: { claude: 'Copiato. Incollalo nella nuova task.', mistral: 'Copiato. Ora incollalo in Vibe.', google: 'Copiato. Ora incollalo in Antigravity.', other: 'Copiato.' },
  notCopied: 'Il browser non mi ha lasciato copiare. Seleziona il prompt e copialo a mano.',
  failed: 'Le skill non si sono caricate. Ricarica la pagina, o leggile su GitHub.',
  // Quello che arriva all'assistente: la richiesta, poi la skill.
  schedule: (title, when, prompt) => `Programma questa attività: parte ${when} e si chiama “${title}”.\n\n${prompt}`,
  automation: (when, prompt) => `/automation ${when}, fai questo:\n\n${prompt}`,
  run: id => `Usa la skill ${id}`
};
