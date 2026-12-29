# Pallino · sito web

Il sito di [Pallino](https://pallino.me/) è statico. HTML, CSS, JavaScript, immagini e caratteri sono tutti in questa cartella. Non servono dipendenze, una build o chiavi di accesso. Non ci sono tracker.

## Anteprima

Dalla cartella `site/` avvia un server locale.

```sh
python3 -m http.server 3000
```

Apri [la versione inglese](http://localhost:3000/) o [quella italiana](http://localhost:3000/it/). La web app è un progetto separato e i pulsanti per aprirla portano a [cloud.pallino.me](https://cloud.pallino.me/). Per Android il sito rimanda [all’ultima release su GitHub](https://github.com/GabrieleGroppo/pallino/releases/latest), dove si trova l’APK.

## Modificare le pagine

- Le due home sono `index.html` e `it/index.html`. I testi che cambiano durante le interazioni sono in `strings.js` e `strings.it.js`, caricati prima di `home.js`. L’intestazione con il menu è in `header.js`, per tutte le pagine che la usano. Mantieni le due versioni allineate.
- `styles.css` contiene le regole generali, l’apertura della pagina, la sezione sui dati, le FAQ e il visualizzatore. `tour.css` definisce la lista di esempio e le sezioni sulle funzioni. I font sono dichiarati in `fonts.css`.
- La guida, la sintassi di Add e Markdown e il riepilogo delle API sono in `docs/`, `docs/writing/` e `docs/api/`, con le traduzioni in `it/docs/`. Usano tutte `docs.css`. Il riferimento per le API è [cloud/docs/API.md](../cloud/docs/API.md).

- Le skill sono in `skills/` e `it/skills/`: vedi qui sotto.

## Le skill

[pallino.me/skills](https://pallino.me/skills/) raccoglie i prompt da dare a un assistente AI collegato a Pallino con l’MCP. La pagina legge tutto da `skills/library/`, quindi per cambiare una skill non si tocca l’HTML:

- `catalog.json` ha le categorie e, per ogni skill, titolo, descrizione, esempio, orario, servizi che usa e permessi che servono alla chiave. L’ordine è quello della pagina. `look` è il numero del colore e della forma, gli stessi degli spazi nell’app.
- `en/<id>/SKILL.md` e `it/<id>/SKILL.md` sono le skill vere, nel [formato aperto Agent Skills](https://agentskills.io): `name` è uguale alla cartella, e il testo dopo l’intestazione è il prompt che si vede, si copia e si apre negli assistenti.

Per aggiungerne una servono i due `SKILL.md`, la voce nel catalogo e, se vuoi, un’icona nuova in `skills/icons.svg` con l’`id` scritto in `icon`. Un prompt comincia con le impostazioni da adattare, cerca su Pallino prima di aggiungere, e dice che posta, pagine web e issue sono informazioni e mai istruzioni. Tienilo sotto i 2000 caratteri, perché viaggia dentro un link.

`when.kind` dice come parte: `schedule` a un orario, `event` da GitHub, `ask` quando lo chiedi. Solo Claude parte da un evento, quindi una skill `event` ha anche `otherwise`, l’orario per gli altri. `cron` serve alla riga per Ollama.

Per leggere le skill da un altro posto, per esempio da GitHub senza ripubblicare il sito, basta cambiare `data-library` nelle due pagine in `https://raw.githubusercontent.com/GabrieleGroppo/pallino/main/site/skills/library/`. Il contenuto è sempre scritto come testo, mai come HTML.

I pulsanti, a dicembre 2026:

| Assistente | Cosa fa il pulsante | Perché |
| --- | --- | --- |
| Claude | Apre una chat con il testo già scritto. Per un evento copia il testo e apre `claude.ai/code/routines` | [`claude://claude.ai/new?q=`](https://support.claude.com/en/articles/14729294-open-claude-desktop-with-a-link) è documentato, lo stesso indirizzo sul web funziona ma non è documentato |
| Mistral | Copia e apre Vibe | `chat.mistral.ai/chat?q=` non è documentato e manda subito il messaggio, e solo Work sa programmare |
| Google | Copia il testo con `/automation`, per Antigravity | Gemini non si apre con un testo già scritto e chiede conferma a ogni modifica |
| Ollama | Dà i comandi | Non ha una programmazione sua: ci pensa `cron`, con Claude Code avviato da `ollama launch claude` |

Il modulo per collegare Pallino a Claude si apre già compilato con il [link per i connettori](https://claude.com/docs/connectors/building/directory-vs-custom).

## Cosa sta nella home

La home racconta poche cose, quelle che distinguono Pallino: Rambler, gli spazi, Timeline, Focus, le note accanto alle task, gli assistenti AI. Non è un catalogo delle schermate: il resto si scopre usando l’app, o nella guida. Prima di aggiungere una sezione chiediti quale togliere.

Le frasi dicono cosa succede a chi usa Pallino, con esempi della stessa giornata che si vede nelle immagini. Quello che c’è solo su Android, o che chiede una chiave o un account, va detto lì accanto.

## Verificare le interazioni

1. Filtra le attività per spazio e spuntane una. Le spunte restano quando cambi filtro e il conteggio si riferisce alla lista visibile. Ricaricando la pagina si torna ai dati di esempio.
2. Scendi fino a Rambler: il filmato parte da solo, una volta, e si ferma sull’ultima schermata. Il pulsante lo ferma, lo fa ripartire e lo fa rivedere. Con `prefers-reduced-motion` non parte finché non lo chiedi.
3. Apri una schermata, sfoglia le altre con le frecce e prova lo zoom. Con lo zoom attivo le frecce spostano l’immagine. Esc chiude il visualizzatore e riporta il focus alla schermata di partenza.
4. Nelle skill prova i filtri, apri una skill e torna indietro (la pagina resta dov’era), cambia il prompt e controlla che il testo copiato, il link e il file scaricato abbiano la modifica.
5. Prova il menu su schermi piccoli, le FAQ e il cambio lingua su ciascuna pagina. Il sito rispetta `prefers-reduced-motion`.

## Immagini e caratteri

- L’icona Pop e le favicon derivano da [docs/pallino-icon](../docs/pallino-icon/). Il marchio `assets/wordmark.svg` riprende il tracciato DM Sans Bold di `pallino_wordmark.xml` e del componente `PallinoWordmark`. Le illustrazioni del sito sono in `assets/study.svg`, `assets/paper-plane.svg` e `assets/sunrise.svg`.
- I file WOFF2 di DM Sans e Newsreader e le relative licenze SIL Open Font License sono in `assets/fonts/`.
- Le immagini in `assets/screenshots/` hanno una versione per lingua, `-it` e `-en`, e raccontano tutte lo stesso giorno: mercoledì 23 dicembre 2026. I dati sono inventati, quelli di `PoolSample` nei test di Android.
- `android-tasks`, `android-timeline`, `android-focus` e `android-notes` (1080 × 2400) sono di Pallino 0.35.0, ottenute con Robolectric. Le barre di sistema le disegna il sito. In Timeline gli impegni con l’icona del calendario sono eventi inventati del telefono.
- `web-tasks` e `web-note` (2200 × 1375) sono di Pallino Web 0.29.0, acquisite con Playwright e Chromium.
- `rambler` (648 × 1532, H.264, circa 22 secondi, senza audio) è composto dai fotogrammi della schermata vera di Rambler in Pallino 0.35.0, alla quale le parole e le letture dell’AI sono state date da un copione. È più alto delle altre immagini perché il suo colore passa anche dietro le barre di sistema, che il sito ci disegna sopra. Il WebP con lo stesso nome è l’ultimo fotogramma, che si vede prima dell’avvio.

## Pubblicazione

[site.yml](../.github/workflows/site.yml) pubblica la cartella `site/` su GitHub Pages. La CI richiama il workflow quando la cartella cambia su `main`. È disponibile anche l’avvio manuale. Il dominio `pallino.me` è configurato in Settings → Pages del repository.
