# Web Push: i promemoria con Pallino Web chiuso

Stato: piano, 31 dicembre 2026. Niente di quanto descritto è implementato. La direzione è scelta; le decisioni ancora da
confermare sono in fondo. Il contratto entrerà in [API.md](../API.md) prima del codice (regola 4 di
[IMPLEMENTING.md](../IMPLEMENTING.md)).

**A chi serve.** Prima di tutto a chi ha un iPhone: l'app non c'è, e Pallino è la web app aggiunta alla schermata Home. Poi a
chi lavora al computer con la scheda chiusa. Su Android i promemoria li fa già l'app. Che cosa succede oggi, e perché al
browser da solo non riesce, è in [DIFFERENZE.md](../../../web/docs/DIFFERENZE.md), «Promemoria».

## 1. Come funziona

1. Il browser si iscrive presso il servizio di chi lo fa (Apple, Google, Mozilla) e dà l'iscrizione a Pallino Cloud: un
   indirizzo e due chiavi.
2. Il server calcola a che ora suona ogni promemoria. Quando è ora manda a quell'indirizzo un messaggio cifrato per quel
   browser.
3. Il servizio sveglia il service worker di Pallino, che mostra la notifica. Un tocco apre la task.

È lo standard: Web Push (RFC 8030), messaggi cifrati (RFC 8291), server riconosciuto dalla sua chiave (VAPID, RFC 8292). Il
servizio vede quando e verso quale browser, mai il testo.

Limiti che non dipendono da noi:

- **iPhone**: iOS 16.4 o successivo, con Pallino aggiunto alla schermata Home. Ogni messaggio deve mostrare una notifica.
- **Computer**: la scheda può essere chiusa, ma il browser deve essere in esecuzione.

## 2. Chi calcola gli orari: il server

L'alternativa era il browser: calcola con il core e manda solo gli istanti. Avrebbe tenuto una regola sola, ma una task
aggiunta dal computer non suonerebbe sull'iPhone finché lì non si riapre Pallino, che è proprio il caso per cui lo si fa.

- La regola è `ReminderSchedule.kt`, una cinquantina di righe. Si riscrive in Go in `internal/cloud`, provata con
  [reminders.json](../../../core/contracts/reminders.json), gli stessi casi di Android e web, come già si fa per il progetto
  delle note (`note-projects.json`).
- Il server legge già i dati delle task per le chiavi API (`ReadTask`, `CompleteTask` in `cloud/content.go`). Qui gli
  servono `title`, `due`, `time`, `reminders`, `who`, `done`.
- **Quali task**: quelle non fatte degli space dell'account, senza assegnatario o assegnate alla sua membership.
- **Fuso orario**: le task hanno ore locali, quindi lo dice ogni browser, come nome IANA, insieme all'anticipo scelto in
  Profile. I fusi si includono nel binario (`time/tzdata`). Al cambio d'ora vale la regola dell'app, e va provata: Go non
  promette quale delle due ore sceglie.

## 3. Il server

| Che cosa | Dove |
| :--- | :--- |
| `WEB_PUSH_KEY`, facoltativa: la chiave privata; la pubblica si ricava. Senza, tutto resta spento | `internal/config`, `deploy/` |
| Un comando che ne crea una | `cmd/` |
| `web_push_subscriptions`: indirizzo, sessione, le due chiavi, fuso, anticipo, fino a quando ha già suonato | migrazione `019` |
| `PUT` e `DELETE /v1/web-push`, per la sessione corrente | `internal/httpapi` |
| `web_push` nelle capacità: la chiave pubblica, o vuoto | `capabilities.go` |
| Cifratura e invio, con la sola libreria standard (`crypto/ecdh`, `hkdf`, `aes`, `ecdsa`): nessuna dipendenza nuova | `internal/push/web.go` |
| Il giro, una volta al minuto | `internal/push` |

- **Il giro** tiene in memoria i prossimi orari di ogni account e li ricalcola quando cambia la sua revisione, come già fa
  l'invio FCM. Non rilegge tutte le task ogni minuto.
- **Una volta sola**: fino a che istante ogni iscrizione ha suonato è nel database, quindi un riavvio non ripete e non perde.
  Dopo un fermo lungo suona solo ciò che è scaduto da meno di 30 minuti.
- **Indirizzi**: arrivano da fuori, e il server ci manda richieste. Si accettano solo `https` e i servizi noti (Apple,
  Google, Mozilla, Microsoft), senza seguire redirect.
- **Risposte**: `404` e `410` tolgono l'iscrizione; `429` e `5xx` si riprovano finché il promemoria ha senso.
- Uscire dall'account, o revocare la sessione, toglie l'iscrizione con lei.

## 4. Il web

- L'interruttore dei promemoria in Profile chiede il permesso, si iscrive e registra l'iscrizione. Con un server senza
  `web_push`, o senza account, resta tutto com'è oggi.
- **Su iPhone, da Safari**, l'interruttore dice come aggiungere Pallino alla schermata Home: lì le notifiche non esistono.
- A ogni apertura l'iscrizione si conferma, con il fuso e l'anticipo di adesso.
- Un browser iscritto non suona più da sé quando la pagina è aperta, o i promemoria sarebbero due.
- Il service worker ha già `push` e `notificationclick`.

## 5. In che ordine

1. La regola in Go, con i casi del core e quelli del cambio d'ora.
2. Cifratura e firma, provate con gli esempi delle RFC.
3. Migrazione, route, capacità, API.md.
4. Il giro, provato con un servizio finto: una volta sola, riavvio, iscrizione scaduta, task completata poco prima.
5. Il web, con il server vero nei test (`cloud.spec.ts`).
6. DEPLOY.md, DIFFERENZE.md, CHANGELOG. È un MINOR: niente di obbligatorio per chi tiene il server.
7. A mano: un iPhone vero, Chrome e Firefox sul computer.

A stima 700-900 righe più i test, quasi tutte nel server.

## 6. Dopo

I riepiloghi del mattino e della sera usano la stessa strada: un orario in più per iscrizione e un testo diverso.

## 7. Da confermare

- Che il server legga da sé, e non più solo per una chiave API, i campi delle task del punto 2.
- Il titolo della task nella notifica. L'alternativa è «Hai un promemoria», senza dire quale.
