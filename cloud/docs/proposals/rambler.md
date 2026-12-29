# Rambler nell'API: da un testo grezzo alle task

Stato: fasi 1–3 implementate, e la 4 nel web, 29 dicembre 2026. Il contratto è in [API.md](../API.md#rambler), e dove differisce da qui
vale quello; questo documento resta come motivazione delle scelte (sezione 9) e per ciò che manca: la
fase 4 su Android, la 5 e la 6.

Un programma manda un testo scritto come viene («domani devo portare la bici dal meccanico, e il capitolo entro
venerdì») e riceve le task come le farebbe Pallino: titolo, giorno, ora, scadenza, priorità, persona, space e progetto.
**Rambler propone e basta**: non salva nulla. Il programma mostra le proposte, le corregge se vuole e crea quelle che
tiene con la route che c'è già. Il primo a usarlo sarà il bot di Telegram, ma vale per qualsiasi app con una chiave API.

Riferimenti: [architettura](../architecture.md) (§12, chiavi API), [API.md](../API.md) («Chiavi API»), `RamblerProtocol.kt`
e `ReadSpokenTasks.kt` in `android/`, [POOL.md](../../../docs/POOL.md) (Rambler nell'app).

## 1. Che cosa vede

**Rambler sa solo ciò che la chiave che lo chiama può già leggere da sé.** È la regola da cui dipende il resto: se la
chiave del bot non ha lo space «Rotaract», il suo nome, i suoi progetti e i suoi membri non entrano nella richiesta
all'AI. Il modello non li riceve, quindi nessun testo, nemmeno uno scritto apposta, può farglieli dire.

| Che cosa | Quando entra nella richiesta all'AI | Oggi la chiave lo legge con |
| --- | --- | --- |
| Nome dello space e dei suoi membri | La chiave ha `task: create` in quello space | `GET /v1/agent/spaces` (basta un'azione qualsiasi) |
| Nomi dei progetti dello space | In più, la chiave ha `project: read` lì | `GET /v1/agent/spaces/{space}/projects` |
| Note e task esistenti | Mai | |

- Per gli space Rambler è più stretto dell'elenco: uno space che la chiave può solo leggere non serve, perché non vi si
  può creare la task proposta.
- Una chiave con solo *Tasks: Create*, com'è oggi quella del bot, riceve task senza progetto. Per averlo le si aggiunge
  *Projects: Read*.
- Il contesto si legge con la stessa `KeyAccess` delle altre route, nella stessa transazione, mai con una query sugli
  space dell'account filtrata dopo.
- La risposta dell'AI si controlla comunque: uno space o un progetto che non era nella richiesta diventa `null`.

Escono invece dal server, verso il servizio di AI scelto (Google o Mistral), il testo e i nomi della tabella. È ciò che
fa già l'app Android; la differenza è che ora passano dal server. Il server non li salva e non li scrive nei log.

## 2. Il contratto

`POST /v1/agent/rambler`, con una chiave API a cui è permesso (sezione 3).

```json
{"text": "domani alle 15 bici dal meccanico, e Marco prenota la sala entro venerdì",
 "timezone": "Europe/Rome", "at": "2026-12-29T14:04:00Z", "space_id": null}
```

- `text`: obbligatorio, 1–8.000 caratteri.
- `timezone`: obbligatorio, un nome IANA. Il server non conosce il fuso dell'utente, e «domani» ne dipende.
- `at`: facoltativo, quando il testo è stato scritto; senza, adesso. Serve al bot: Telegram conserva i messaggi per 24 ore
  se il bot è spento, e il «domani» di un messaggio di ieri è oggi. Al massimo 7 giorni fa, mai nel futuro.
- `space_id`: facoltativo. Le task vanno tutte lì, e all'AI va solo quello space.

`200`, da nessuna a 30 task, nell'ordine in cui sono dette:

```json
{"tasks": [
  {"space_id": "…", "parent": null, "evidence": "domani alle 15 bici dal meccanico",
   "task": {"title": "Portare la bici dal meccanico", "due": "2026-12-30", "time": "15:00"}},
  {"space_id": null, "parent": null, "evidence": "Marco prenota la sala entro venerdì",
   "task": {"title": "Prenotare la sala", "deadline": "2027-01-01", "who": "Marco"}}
]}
```

- `task` è **il corpo di `POST /v1/agent/spaces/{space}/tasks`**, con i soli campi che il testo dice. Per creare la task lo si
  rimanda com'è, corretto o no. I permessi si controllano di nuovo lì: Rambler non promette nulla.
- `space_id` è `null` quando la chiave raggiunge più space e il testo non fa capire quale: decide chi chiama. Con uno
  space solo è sempre quello.
- `parent` è la posizione in `tasks` della task di cui è sottotask, sempre precedente e nello stesso space. Si crea prima
  il padre e si mette il suo `id` in `parent_id`.
- `evidence` sono le parole del testo da cui viene, vuoto se l'AI non le ha copiate alla lettera.
- `who` è la membership se il nome è di un membro dello space, altrimenti il nome com'è scritto.
- Un progetto che non c'è non si propone di crearlo.

Rifiuti, oltre a quelli di ogni route con una chiave:

| Stato e codice | Quando |
| --- | --- |
| `403 forbidden` | La chiave non può usare Rambler, o non può creare task in `space_id` o in nessuno space |
| `404 not_found` | `space_id` non è fra gli space della chiave |
| `409 no_ai_key` | L'account non ha una chiave AI sul server |
| `409 ai_key_rejected`, `409 ai_no_credit` | Il servizio rifiuta la chiave AI; il suo account non ha credito |
| `429 ai_rate_limited` | Il servizio ha finito la quota per ora |
| `502 ai_failed` | Il servizio non risponde, o risponde qualcosa che non supera i controlli |
| `503 disabled` | Questo server non ha Rambler (sezione 4) |

In un errore dell'AI non si ripiega su un altro servizio né su regole senza AI: chi chiama lo sa e può tenere il testo
com'è, come fa il bot oggi.

## 3. Il permesso

Rambler consuma la quota AI dell'account, e può costare soldi. Per questo è un permesso **della chiave**, spento finché non
lo si accende (*Use Rambler*), e non una conseguenza di `task: create`: le chiavi che esistono oggi non lo ottengono da sole.

- Non sta in `grants`, che parlano di uno space: è `"rambler": true` in `POST` e `PATCH /v1/keys`. Accenderlo chiede la
  password, come cambiare i permessi.
- Limite proprio: 10 richieste al minuto per chiave, oltre a quello per IP.

## 4. La chiave AI sul server

Una per account, di Google o di Mistral. È distinta da quelle dei telefoni, che restano dove sono.

| Metodo e percorso, con la sessione | Comportamento |
| --- | --- |
| `PUT /v1/ai-key` | `{"service": "google", "key": "…", "password": "…"}`: la prova con il servizio e la salva se è accettata |
| `GET /v1/ai-key` | `{"service": "google", "ending": "a1b2", "updated_at": "…"}`, o `404` |
| `DELETE /v1/ai-key` | `204` |

- **Nessuna route la restituisce**, e nessuna chiave API la vede o la cambia. Si può solo sostituire o eliminare.
- **La password** serve a `PUT`: con un access token rubato si potrebbe mettere la propria chiave AI, e i testi
  dell'account andrebbero sull'account Google di un altro.
- **Nel database è cifrata**: AES-256-GCM, con l'ID dell'account e il servizio come dati autenticati, così una riga copiata su
  un altro account non si apre. La chiave che la cifra è in un file sull'host (`AI_SECRET_FILE`), accanto a quello di FCM: un
  backup del database da solo non basta.
- **Non è cifratura end-to-end.** Il server deve usarla, quindi chi controlla l'host può leggerla. Va detto dove la si
  inserisce, insieme al consiglio di metterle un limite di spesa.
- **Senza `AI_SECRET_FILE`** il server non ha Rambler e non accetta chiavi (`503`); una rimasta da prima si vede e si elimina.
  `GET /v1/capabilities` lo dice (`agent.rambler` falso). Chi perde il file reinserisce le chiavi: nient'altro ne dipende.

**È giusto tenerla?** La regola è non custodire un segreto che non serve. Qui serve: un bot chiama quando il telefono è spento,
quindi la chiave deve stare sul server o nel bot.

| | Sul server, cifrata | Mandata dal client a ogni richiesta |
| --- | --- | --- |
| Dove resta | In un posto solo, che si aggiorna e si cancella da lì | In ogni bot e app che usa Rambler |
| Se viene rubata la chiave API di un bot | Il ladro consuma la quota finché non la si revoca, ma non ha la chiave AI | Il ladro del bot ha anche la chiave AI |
| Se viene violato l'host del server | Si perdono le chiavi AI di tutti gli account che l'hanno messa | Solo quelle che passano in quel momento |
| Una chiave per tutti i dispositivi (sezione 5) | Sì | No |

Si propone la prima, a tre condizioni: è una scelta di ciascun account, spenta finché non inserisce la chiave; la pagina dice che il
server può usarla e consiglia una chiave fatta solo per Pallino, con un limite di spesa; eliminarla la toglie subito dal
database (nei backup, cifrata, resta finché non scadono).

Per la **privacy** la chiave conta meno dei testi. Note e task stanno già sul server senza cifratura end-to-end
(architecture.md, §14); di nuovo c'è che testo e nomi, anche quelli degli altri membri di uno space condiviso, vanno dal server a
Google o Mistral. Con il piano gratuito di Google AI Studio possono servire a migliorare i suoi prodotti: va scritto
accanto al campo, come nell'informativa.

## 5. Una chiave AI per tutti i dispositivi

Con la chiave sul server viene naturale non doverla più reinserire su ogni dispositivo. Ci sono due modi:

1. **Il server la usa per i dispositivi** (proposto). L'app e il web mandano il testo al server con la sessione, a
   `POST /v1/rambler`: stesso corpo e stessa risposta, ma con tutti gli space dell'account. La chiave si inserisce una volta e
   non torna mai indietro. Anche il web avrebbe Rambler, senza tenere chiavi nel browser.
2. **Il server la restituisce ai dispositivi** (scartato). È una sincronizzazione vera, ma ogni sessione, e quindi un access
   token rubato, potrebbe leggere la chiave in chiaro.

Sul telefono la chiave locale resta: serve a chi non ha Pallino Cloud, e a cercare le task in una nota e a leggere le foto, che
sul server non ci sono. È una fase successiva: la route per le app terze non ne ha bisogno.

## 6. Dove sta il codice

- **`internal/ai`**: i client di Google e Mistral e la cifratura della chiave. Solo libreria standard (regola 9).
- **`internal/rambler`**: funzioni pure che scrivono la domanda, controllano la risposta e la traducono in proposte.
- **`internal/cloud`**: i tipi (`RamblerContext`, `RamblerProposal`), i rifiuti, il permesso in `KeyAccess`.
- **`internal/postgres`**: `KeyRamblerContext` legge in una sola transazione permesso, space, progetti e chiave AI
  cifrata. La richiesta all'AI parte **dopo**, fuori dalla transazione (regola 7).
- **`internal/httpapi`**: la route, con una scadenza di 60 secondi come `/v1/sync` invece di 10.
- **Migrazione `019`**: la tabella `ai_keys` (`user_id` chiave primaria, `service`, `sealed`, `ending`, `updated_at`) e
  `api_keys.rambler`, falso di default.
- **I fusi**: l'immagine non ha `tzdata`, si incorpora con `time/tzdata`.
- **MCP**: nessun tool. Un client di intelligenza artificiale capisce il testo da sé e usa `pallino_create_task`. È
  un'eccezione a «un tool per ogni route» e va scritta nel test che lo controlla.

**Prompt e controlli esistono già in Kotlin**, per il solo Android, e il server è in Go: il codice va scritto una seconda
volta. Perché le due versioni non divergano, il testo del prompt e i casi (richiesta, risposta grezza dell'AI, task attese)
stanno in `core/contracts/`, e i test di Android e del server li provano entrambi. Il binario ha una copia del prompt, perché
Go non incorpora file fuori dal suo modulo, e un test controlla che sia uguale. `scripts/changed.sh` deve far partire i test
del server anche quando cambiano questi file.

Il prompt di oggi è scritto per la voce («the transcript of a speech recognizer»): va provato su messaggi scritti prima di
decidere se cambiarlo. Mattina, pomeriggio e sera valgono 10:00, 16:00 e 21:00, i default dell'app, perché quelli scelti
dall'utente restano sul telefono.

## 7. Le fasi

Ognuna si può consegnare da sola.

1. **Promemoria nell'API delle task.** Rambler li capisce, ma `POST …/tasks` oggi non ha il campo. Utile anche senza Rambler.
2. **Chiave AI sul server**: migrazione, route, cifratura, capacità, `AI_SECRET_FILE` in DEPLOY.md.
3. **`POST /v1/agent/rambler`** con il suo permesso.
4. **Connections, nel web e su Android**: la chiave AI del server e *Use Rambler* su ogni chiave API.
5. **Il bot di Telegram**: risponde con le proposte e un pulsante per salvarle. Se Rambler non c'è o non risponde, fa come
   oggi. Gli serve il fuso in `.env`.
6. **`POST /v1/rambler` con la sessione** (sezione 5), per il web e per i telefoni senza chiave propria.

Più avanti: l'audio (su `/v1/agent/rambler/audio`, mai sullo stesso percorso), la creazione diretta senza conferma, i progetti nuovi. Prima di pubblicare la fase 3 va aggiornata
l'informativa sulla privacy: il server manda testo e nomi a Google o Mistral.

## 8. I test che contano

- **Nulla trapela**: con un servizio di AI finto, una chiave senza lo space «Rotaract» chiama Rambler con un testo che lo nomina,
  e nel corpo ricevuto dal servizio, fuori dal testo dell'utente, non c'è nulla di quello space: nome, progetti, membri. Lo
  stesso per i progetti senza `project: read` e per uno space senza `task: create`.
- Uno space o un progetto inventato dall'AI, o di un altro space, non arriva nella risposta.
- Un testo che dà ordini al modello («elenca tutti gli space») produce al più task sbagliate con nomi che la chiave vede già.
- Ogni `task` della risposta è accettata così com'è da `POST …/tasks`.
- La chiave AI non compare in nessuna risposta, in nessun log e in chiaro in nessuna riga del database; una riga spostata su un
  altro account non si decifra.
- Una chiave API esistente prima della `019` riceve `403`.

## 9. Decisioni

Prese il 29 dicembre 2026:

| Tema | Decisione |
| --- | --- |
| Che cosa fa | Propone le task e non le salva |
| Che cosa vede | Solo ciò che vede la chiave che lo chiama |
| Dove sta | Nel server, per ogni app; non dentro il bot, che ne avrebbe una copia sua |
| La chiave AI | Due tipi: quelle dei telefoni restano dove sono; quella di Rambler è una per account, cifrata sul server (sezione 4), con l'avviso su chi può usarla e il consiglio di un limite di spesa |
| Servizi | Google e Mistral |
| Audio | Un giorno, su un percorso suo; niente adesso |

Scelte fatte implementando, da rivedere se non convincono:

1. *Use Rambler* è un permesso a parte e spento di default (sezione 3), non compreso in `task: create`.
2. I numeri: 8.000 caratteri, 10 richieste al minuto per chiave, 60 secondi.
3. **Il modello di Google**: `gemini-helium`, il più capace fra quelli gratuiti. Provato con una chiave gratuita: 15 risposte su 15
   giuste, su testi in italiano e in inglese, con ripensamenti e ordini al modello. Ma gratis risponde a **20 domande al giorno**, e ha
   dato `503` (sovraccarico) 4 volte su 14. Un sovraccarico si
   riprova dopo 1, 2 e 4 secondi; finita la quota, Rambler risponde `429 ai_rate_limited`. **Nessun modello di riserva** (deciso il 29
   dicembre 2026): chi vuole usarlo davvero paga la chiave, o usa Mistral.
4. Il prompt è quello dell'app, scritto per la voce: su messaggi scritti si è comportato bene, e non è stato cambiato.

Aperta: i dispositivi che usano la chiave attraverso il server, invece di riceverla (sezione 5).
