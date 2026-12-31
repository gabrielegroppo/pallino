# Differenze fra Pallino Web e l'app Android

Stato al 31 dicembre 2026: web in uscita dopo la 0.30.0, Android 0.36.0. Il riferimento è Android. Questa pagina dice in un
posto solo che cosa ha uno e non l'altro, e perché: quando si aggiunge o si toglie qualcosa da una parte sola, si cambia qui.
Come è fatto il web è in [WEB.md](WEB.md), quello che fa l'app in [FEATURES.md](../../docs/FEATURES.md).

## Da fare, quando si decide

In ordine di utilità.

| Cosa | Su Android | Sul web oggi | Che cosa serve |
| :--- | :--- | :--- | :--- |
| **Promemoria con la pagina chiusa** | Suonano sempre | Suonano solo con Pallino aperto | Web Push dal server: sotto, *Promemoria* |
| **Riepiloghi del mattino e della sera** | Spenti finché non si accendono; 8:30 e 21:00 | Non ci sono | Hanno senso solo dopo il punto sopra: a quell'ora la pagina di solito è chiusa |
| **Selezione di più note** | Una pressione lunga, poi si spostano, archiviano o eliminano insieme | Una nota alla volta | Solo web |
| **Ordine degli spazi** | Si trascinano per la maniglia | Frecce su e giù | Solo web |
| ***Personal* non si condivide** | Oggi si può condividere | Oggi si può condividere | Deciso, per tutti e due e per il server: si condivideranno gli altri spazi o i singoli progetti ([BACKLOG.md](../../docs/BACKLOG.md), punto 11) |
| **Avviso prima di unire in uno spazio condiviso** | Non dice che gli altri vedranno ciò che si sposta | Lo dice | Solo Android (`SpaceConflictDialog.kt`) |
| **Subtask quando il genitore cambia spazio** | Restano nello spazio di prima (`updateTask` e `setParent` in `DataEditor.kt`) | Vanno con il genitore | Decidere quale dei due è giusto, poi una regola sola nel core |

## Non ora sul web, per scelta

Non mancano per errore: si è deciso di non portarli per il momento. Restano qui perché non vadano persi.

| Cosa | Nota |
| :--- | :--- |
| **Focus**, con la review | Le regole (*Do now*, *Up next*) sono in Kotlin nell'app: andrebbero nel core |
| ***Find tasks* in una nota** | Trova le task con le regole o con l'AI. Sul web resta *Make task* sulle parole selezionate |
| **Testo da una foto** | Su Android si legge sul telefono o nel cloud; il web oggi non ha un'AI sua |
| **Timeline** e i calendari del telefono | |
| **Rambler**, il dettato e l'AI nel cloud | |
| **Guida iniziale** (*Quick tour*) | Il benvenuto c'è |

## Diversi apposta

- **Sul computer** il web ha un disegno suo: la board, Add in una finestra, una task aperta di lato o al centro, le scorciatoie
  da tastiera, il menu del tasto destro. Sul telefono (fino a 860 px) ha l'aspetto dell'app.
- **Gesture**: sul web le righe non si trascinano; un foglio si chiude tirandone la maniglia.
- **Later** (le task fra più di un mese, insieme e chiuse) c'è solo alla larghezza del telefono; sul computer restano per mese.
- **Note**: sul web una nota sta in un progetto solo, e si può stampare o salvare in PDF.
- **Foto profilo**: 256 px sul web e 512 sul telefono, perché il cerchio è più piccolo. In tutti e due resta lì: non va
  nei backup né su Pallino Cloud.
- **Backup automatici**: le stesse regole (`AutoBackups.kt` nel core), uno al giorno e gli ultimi 7. Sul web si fanno dopo una
  decina di secondi, o quando si lascia la pagina, e stanno nella Cache Storage: se si cancellano i dati del sito vanno via
  anche loro.
- **Due spazi con lo stesso nome**: su Android si deve rispondere. Sul web con **Esc**, o un clic fuori, la domanda torna alla
  prossima apertura.
- **What's new**: ognuno ha il suo file, perché le versioni sono diverse: `web/whats-new.md` e
  `android/app/src/main/assets/whats-new.md`. Il formato e la lettura sono gli stessi (`ReleaseNotes.kt` nel core).

Del telefono restano per natura solo su Android: i widget, i pulsanti sulle notifiche, i luoghi di una task (sul web restano
salvati, ma non si vedono), le task aperte dalle altre app, *Material You*.

## Promemoria

### Che cosa succede oggi

- Suonano **solo con Pallino aperto**, e una volta anche con più schede (`ui/notify/reminders.ts`: li manda la scheda che
  tiene il database). Gli orari li calcola il core, come su Android.
- **Sul computer** va bene anche una scheda in secondo piano: il browser la rallenta, e un promemoria può arrivare fino a circa
  un minuto dopo.
- **Sul telefono** la pagina si ferma poco dopo che si passa ad altro: arrivano con Pallino davanti, e quelli persi quando ci
  si torna.

### Che cosa era rotto, e ora no

- Chrome su Android rifiuta `new Notification(…)`: [vuole che a mostrarla sia il service
  worker](https://developer.mozilla.org/en-US/docs/Web/API/Notification/Notification). Lì i promemoria non si vedevano mai, senza
  un errore. Ora li mostra il service worker.
- Un tocco su un promemoria ricaricava la pagina. Ora apre la task nella scheda già aperta, e ciò che si stava scrivendo resta.

### Perché non basta il browser

Con la pagina chiusa nessun codice della pagina gira, e un modo locale per dire «avvisami alle 9» non c'è:

- i **[Notification Triggers](https://developer.chrome.com/docs/web-platform/notification-triggers)**, che facevano proprio
  questo, sono rimasti un esperimento di Chrome e non sono usciti;
- il **Periodic Background Sync** c'è solo su Chrome, con l'app installata, e l'ora la decide il browser;
- resta il **Web Push**: un server manda il messaggio, il browser sveglia il service worker. Funziona su Chrome, Edge, Firefox e
  Safari. Su iPhone [solo da iOS 16.4 e con Pallino aggiunto alla schermata Home](https://webkit.org/?p=13878), e ogni
  messaggio deve mostrare una notifica.

Quindi serve **Pallino Cloud**: senza un account i promemoria con la pagina chiusa non si possono avere.

### Come si farebbe

Il server oggi sa solo svegliare l'app Android con FCM (`cloud/internal/push`). Servono:

1. una coppia di chiavi VAPID nella configurazione di chi tiene il server, e una capacità che dica se ci sono;
2. una tabella con le iscrizioni dei browser, e le route per aggiungerne e toglierne una;
3. un orologio nel server che mandi i messaggi all'ora giusta, cifrati come vuole lo standard (RFC 8291);
4. nel web, l'iscrizione quando si accendono i promemoria. Il service worker ha già `push` e `notificationclick`.

Il punto da scegliere è **chi calcola gli orari**:

| | Il browser | Il server |
| :--- | :--- | :--- |
| Come | Calcola con il core i prossimi orari e manda **solo gli istanti**; il testo resta nel browser, che lo mostra all'arrivo | Legge le task e fa i conti |
| Pro | Una regola sola, quella del core; il server non sa di che cosa si tratta | Vede subito ciò che cambia su un altro dispositivo |
| Contro | Una task aggiunta sul telefono suona sul web solo dopo che lì si è riaperto Pallino | Le regole riscritte in Go, e il fuso orario di ogni browser da tenere sul server |

**Il consiglio è il browser**: rispetta la regola del core condiviso e manda fuori il meno possibile. Gli stessi messaggi
porterebbero poi i riepiloghi del mattino e della sera.
