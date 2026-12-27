'use strict';

// Testi aggiornati da script.js. Le descrizioni iniziali sono già nella pagina.
window.STRINGS = {
  zoomLabel: text => `Ingrandisci · ${text}`,
  completed: (done, total) => `${done} su ${total} ${total === 1 ? 'completata' : 'completate'}`,
  android: {
    tasks: {
      caption: 'Le task di tutti gli spazi divise per giorno',
      copy: 'La lista si apre con le task divise per giorno. Tocca Project per raggrupparle per progetto, oppure Person per vedere chi fa cosa.'
    },
    add: {
      caption: 'La nuova task con data, priorità e durata evidenziate',
      copy: 'Tocca + e scrivi «Inviare la bozza domani alle 10 #Tesi». Pallino riconosce giorno, ora e progetto. Puoi scrivere in italiano o in inglese.'
    },
    rambler: {
      caption: 'Quattro task dettate a Rambler, da rivedere prima di salvarle',
      copy: 'Detta più task di fila. Se hai attivato l’IA e dici «venerdì, anzi lunedì», Rambler corregge la data. Scegli tu quali schede salvare.'
    },
    timeline: {
      caption: 'La settimana e gli intervalli liberi fra due impegni',
      copy: 'Scorri verso destra dalla lista. Nella Timeline vedi gli impegni in ordine di orario e quanto tempo hai tra l’uno e l’altro.'
    },
    notes: {
      caption: 'Gli appunti della tesi con una lista di fonti da leggere',
      copy: 'Scorri verso sinistra per aprire le note. Tieni la scaletta, le fonti e la lista delle letture nello stesso progetto della tesi.'
    },
    focus: {
      caption: 'Le task scadute, urgenti o da fare oggi',
      copy: 'Tira in giù la lista e tieni premuto. In Focus restano le cose scadute, quelle urgenti e quelle di oggi.'
    }
  },
  web: {
    board: {
      desktop: 'Board con una colonna per progetto',
      phone: 'Task divise per progetto sul telefono',
      copy: 'Sul computer puoi trascinare una task da una colonna all’altra.'
    },
    tasks: {
      desktop: 'Una task aperta accanto alla lista',
      phone: 'La lista del giorno sul telefono',
      copy: 'Apri i dettagli a destra, senza perdere il punto della lista in cui eri.'
    },
    add: {
      desktop: 'Una task scritta in una riga sul computer',
      phone: 'Una task scritta in una riga sul telefono',
      copy: 'Mentre scrivi, Pallino evidenzia nella frase le date e gli orari che riconosce.'
    },
    notes: {
      desktop: 'Le note e i progetti nella barra laterale',
      phone: 'Le note recenti sul telefono',
      copy: 'In cima trovi le ultime note che hai modificato.'
    },
    note: {
      desktop: 'Una nota con titoli, codice e citazioni',
      phone: 'Una nota con titoli, codice ed elenchi sul telefono',
      copy: 'Scrivi in Markdown e vedi subito il risultato, nella stessa pagina.'
    },
    space: {
      desktop: 'Uno spazio con i suoi progetti nella barra laterale',
      phone: 'Le task di uno spazio sul telefono',
      copy: 'Scegli uno spazio per vedere solo le sue task e le sue note.'
    },
    dark: {
      desktop: 'Le note con il tema scuro sul computer',
      phone: 'Le note con il tema scuro sul telefono',
      copy: 'Puoi scegliere il tema scuro o seguire le impostazioni del dispositivo.'
    }
  },
  gallery: {
    projects: 'Task per progetto',
    spaces: 'Cambio di spazio',
    timeline: 'Orari e settimana',
    speak: 'Task dettate',
    note: 'Nota in Markdown',
    'note-tasks': 'Task collegate a una nota',
    themes: 'Scelta del tema',
    'task-detail': 'Dettagli e sottotask',
    review: 'Riepilogo del giorno',
    filters: 'Filtri salvati',
    search: 'Ricerca tra le task',
    'space-invite': 'Invito con codice QR',
    'space-people': 'Persone e progetti',
    'space-prompt': 'Istruzioni dello spazio',
    'api-keys': 'Permessi delle chiavi API',
    profile: 'Profilo e avanzamento'
  }
};
