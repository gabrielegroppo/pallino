# Pallino · sito web

Il sito di [Pallino](https://pallino.me/) è statico. HTML, CSS, JavaScript, immagini e caratteri sono tutti in questa cartella. Non servono dipendenze, una build o chiavi di accesso. Non ci sono tracker.

## Anteprima

Dalla cartella `site/` avvia un server locale.

```sh
python3 -m http.server 3000
```

Apri [la versione inglese](http://localhost:3000/) o [quella italiana](http://localhost:3000/it/). La web app è un progetto separato e i pulsanti per aprirla portano a [cloud.pallino.me](https://cloud.pallino.me/). Per Android il sito rimanda [all’ultima release su GitHub](https://github.com/GabrieleGroppo/pallino/releases/latest), dove si trova l’APK.

## Modificare le pagine

- Le due home sono `index.html` e `it/index.html`. I testi che cambiano durante le interazioni sono in `strings.js` e `strings.it.js`, caricati prima di `script.js`. Mantieni le due versioni allineate. L’attributo `data-root="../"` sulla home italiana serve allo script per trovare le immagini.
- `styles.css` contiene le regole generali, l’apertura della pagina, la sezione sui dati, le FAQ e il visualizzatore. `tour.css` definisce la lista di esempio e le sezioni Android e web. I font sono dichiarati in `fonts.css`.
- La guida, la sintassi di Add e Markdown e il riepilogo delle API sono in `docs/`, `docs/writing/` e `docs/api/`, con le traduzioni in `it/docs/`. Usano tutte `docs.css`. Il riferimento per le API è [cloud/docs/API.md](../cloud/docs/API.md).

## Verificare le interazioni

1. Filtra le attività per spazio e spuntane una. Le spunte restano quando cambi filtro e il conteggio si riferisce alla lista visibile. Ricaricando la pagina si torna ai dati di esempio.
2. Sfoglia le sei viste Android e le sette viste web. Da tastiera puoi usare le frecce, Home ed End. La galleria Android contiene altre 16 schermate.
3. Apri una schermata, sfoglia le altre dello stesso gruppo con le frecce e prova lo zoom. Con lo zoom attivo le frecce spostano l’immagine. Esc chiude il visualizzatore e riporta il focus alla schermata di partenza.
4. Prova il menu su schermi piccoli, le FAQ e il cambio lingua su ciascuna pagina. Il sito rispetta `prefers-reduced-motion`.

## Immagini e caratteri

- L’icona Pop e le favicon derivano da [docs/pallino-icon](../docs/pallino-icon/). Il marchio `assets/wordmark.svg` riprende il tracciato DM Sans Bold di `pallino_wordmark.xml` e del componente `PallinoWordmark`. Le illustrazioni del sito sono in `assets/study.svg`, `assets/paper-plane.svg` e `assets/sunrise.svg`.
- I file WOFF2 di DM Sans e Newsreader e le relative licenze SIL Open Font License sono in `assets/fonts/`.
- Le cinque nuove immagini Android in `assets/screenshots/` sono copie dei PNG di [docs/preview](../docs/preview/). Per aggiornarle mantieni la corrispondenza della tabella sotto.
- Focus e la galleria usano i WebP di Pallino 0.31 del 24 dicembre 2026 (1080 × 2424), ottenuti con Robolectric dal ramo `feature/new-task-sheet` usando `android/demo/pallino-demo.json` e un profilo fittizio. Le barre di sistema sono aggiunte. Per `space-invite` e `api-keys` è stato renderizzato solo il componente.
- Le coppie `web-*.webp` (2200 × 1375) e `pwa-*.webp` (1080 × 2424) provengono da Pallino Web, revisione `1f6b7ea` del 24 dicembre 2026. Sono state acquisite con Playwright e Chromium a 1440 × 900 e 360 × 740 a 3×, con i dati demo. Le immagini del telefono includono le barre di sistema.

| Originale in `docs/preview/` | Copia in `site/assets/screenshots/` |
| --- | --- |
| `1_tasks.png` | `android-tasks.png` |
| `2_new_task.png` | `android-add.png` |
| `3_rambler.png` | `android-rambler.png` |
| `4_timeline.png` | `android-timeline.png` |
| `5_notes.png` | `android-notes.png` |

## Pubblicazione

[site.yml](../.github/workflows/site.yml) pubblica la cartella `site/` su GitHub Pages. La CI richiama il workflow quando la cartella cambia su `main`. È disponibile anche l’avvio manuale. Il dominio `pallino.me` è configurato in Settings → Pages del repository.
