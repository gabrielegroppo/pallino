'use strict';

// Text updated by script.js. The first view of each tour is also in the page.
window.STRINGS = {
  zoomLabel: text => `Enlarge · ${text}`,
  completed: (done, total) => `${done} of ${total} done`,
  android: {
    tasks: {
      caption: 'Tasks from all spaces grouped by day',
      copy: 'Your list opens with tasks grouped by day. Tap Project to see what’s left on your thesis, or Person to see who’s doing what.'
    },
    add: {
      caption: 'A new task with the date, priority and duration highlighted',
      copy: 'Tap + and write “Send the draft tomorrow at 10 #Thesis”. Pallino picks out the day, time and project. You can write in English or Italian.'
    },
    rambler: {
      caption: 'Four tasks dictated to Rambler, ready to review',
      copy: 'Dictate several tasks in one go. With AI on, saying “Friday, no, Monday” corrects the date. Review the cards and choose which ones to save.'
    },
    timeline: {
      caption: 'The week and the free time between two tasks',
      copy: 'Swipe right from your list. The Timeline shows your tasks in time order and how much room you have between them.'
    },
    notes: {
      caption: 'Thesis notes with a checklist of sources to read',
      copy: 'Swipe left for notes. Keep the outline, sources and reading list in the same project as your thesis tasks.'
    },
    focus: {
      caption: 'Overdue and urgent tasks alongside today’s list',
      copy: 'Pull down on your list and hold. Focus keeps just the tasks that are overdue, urgent or on your list for today.'
    }
  },
  web: {
    board: {
      desktop: 'Board with one column per project',
      phone: 'Tasks grouped by project on a phone',
      copy: 'On your computer, drag a task from one column to another.'
    },
    tasks: {
      desktop: 'Task details open next to the list',
      phone: 'Today’s list on a phone',
      copy: 'Open the details on the right without losing your place in the list.'
    },
    add: {
      desktop: 'A task written on one line on a computer',
      phone: 'A task written on one line on a phone',
      copy: 'Pallino highlights the dates and times it recognises as you type.'
    },
    notes: {
      desktop: 'Notes with their projects in the sidebar',
      phone: 'Recent notes on a phone',
      copy: 'The notes you edited most recently come first.'
    },
    note: {
      desktop: 'A note with headings, code and a quotation',
      phone: 'A note with headings, code and a list on a phone',
      copy: 'Write in Markdown and see the formatting take shape on the same page.'
    },
    space: {
      desktop: 'A space with its projects in the sidebar',
      phone: 'Tasks in one space on a phone',
      copy: 'Choose a space to see just its tasks and notes.'
    },
    dark: {
      desktop: 'Notes in the dark theme on a computer',
      phone: 'Notes in the dark theme on a phone',
      copy: 'Choose the dark theme or follow your device settings.'
    }
  },
  gallery: {
    projects: 'Tasks by project',
    spaces: 'Switching spaces',
    timeline: 'The week ahead',
    speak: 'Spoken tasks',
    note: 'A Markdown note',
    'note-tasks': 'Tasks linked to a note',
    themes: 'Theme settings',
    'task-detail': 'Details and subtasks',
    review: 'Today’s review',
    filters: 'Saved filters',
    search: 'Task search',
    'space-invite': 'Invite by QR code',
    'space-people': 'People and projects',
    'space-prompt': 'Space instructions',
    'api-keys': 'API key permissions',
    profile: 'Profile and progress'
  }
};
