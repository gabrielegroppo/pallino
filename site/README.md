# Pallino · sito web

Il sito di [Pallino](https://pallino.me/) è statico. HTML, CSS, JavaScript, immagini e caratteri sono tutti in questa cartella. Non servono dipendenze, una build o chiavi di accesso. Non ci sono tracker.

## Anteprima

Dalla cartella `site/` avvia un server locale.

```sh
python3 -m http.server 3000
```

Apri [la versione inglese](http://localhost:3000/) o [quella italiana](http://localhost:3000/it/). La web app è un progetto separato e i pulsanti per aprirla portano a [cloud.pallino.me](https://cloud.pallino.me/). Per Android il sito rimanda [all’ultima release su GitHub](https://github.com/GabrieleGroppo/pallino/releases/latest), dove si trova l’APK.

## Modificare le pagine

- Le due home sono `index.html` e `it/index.html`. I testi che cambiano durante le interazioni sono in `strings.js` e `strings.it.js`, caricati prima di `script.js`. Mantieni le due versioni allineate.
- `styles.css` contiene le regole generali, l’apertura della pagina, la sezione sui dati, le FAQ e il visualizzatore. `tour.css` definisce la lista di esempio e le sezioni sulle funzioni. I font sono dichiarati in `fonts.css`.
- La guida, la sintassi di Add e Markdown e il riepilogo delle API sono in `docs/`, `docs/writing/` e `docs/api/`, con le traduzioni in `it/docs/`. Usano tutte `docs.css`. Il riferimento per le API è [cloud/docs/API.md](../cloud/docs/API.md).

## Cosa sta nella home

La home racconta poche cose, quelle che distinguono Pallino: Rambler, gli spazi, Focus, le note accanto alle task, gli assistenti AI. Non è un catalogo delle schermate: il resto si scopre usando l’app, o nella guida. Prima di aggiungere una sezione chiediti quale togliere.

Le frasi dicono cosa succede a chi usa Pallino, con esempi della stessa giornata che si vede nelle immagini. Quello che c’è solo su Android, o che chiede una chiave o un account, va detto lì accanto.

## Verificare le interazioni

1. Filtra le attività per spazio e spuntane una. Le spunte restano quando cambi filtro e il conteggio si riferisce alla lista visibile. Ricaricando la pagina si torna ai dati di esempio.
2. Scendi fino a Rambler: il filmato parte da solo, una volta, e si ferma sull’ultima schermata. Il pulsante lo ferma, lo fa ripartire e lo fa rivedere. Con `prefers-reduced-motion` non parte finché non lo chiedi.
3. Apri una schermata, sfoglia le altre con le frecce e prova lo zoom. Con lo zoom attivo le frecce spostano l’immagine. Esc chiude il visualizzatore e riporta il focus alla schermata di partenza.
4. Prova il menu su schermi piccoli, le FAQ e il cambio lingua su ciascuna pagina. Il sito rispetta `prefers-reduced-motion`.

## Immagini e caratteri

- L’icona Pop e le favicon derivano da [docs/pallino-icon](../docs/pallino-icon/). Il marchio `assets/wordmark.svg` riprende il tracciato DM Sans Bold di `pallino_wordmark.xml` e del componente `PallinoWordmark`. Le illustrazioni del sito sono in `assets/study.svg`, `assets/paper-plane.svg` e `assets/sunrise.svg`.
- I file WOFF2 di DM Sans e Newsreader e le relative licenze SIL Open Font License sono in `assets/fonts/`.
- Le immagini in `assets/screenshots/` hanno una versione per lingua, `-it` e `-en`, e raccontano tutte lo stesso giorno: mercoledì 23 dicembre 2026. I dati sono inventati, quelli di `PoolSample` nei test di Android.
- `android-tasks`, `android-focus` e `android-notes` (1080 × 2400) sono di Pallino 0.34.0, ottenute con Robolectric. Le barre di sistema le disegna il sito.
- `web-tasks` e `web-note` (2200 × 1375) sono di Pallino Web 0.29.0, acquisite con Playwright e Chromium.
- `rambler` (648 × 1440, H.264, circa 22 secondi, senza audio) è composto dai fotogrammi della schermata vera di Rambler, alla quale le parole e le letture dell’AI sono state date da un copione. Il WebP con lo stesso nome è l’ultimo fotogramma, che si vede prima dell’avvio.

## Pubblicazione

[site.yml](../.github/workflows/site.yml) pubblica la cartella `site/` su GitHub Pages. La CI richiama il workflow quando la cartella cambia su `main`. È disponibile anche l’avvio manuale. Il dominio `pallino.me` è configurato in Settings → Pages del repository.

I browser tengono fogli di stile e script per ore, le pagine solo per pochi minuti. Per questo il workflow aggiunge ai loro indirizzi il commit pubblicato (`styles.css?v=…`): chi torna sul sito non vede una pagina nuova con lo stile vecchio. Nei file di questa cartella gli indirizzi restano semplici.
