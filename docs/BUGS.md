# Bug e stranezze

Che cosa è rotto o strano, e ancora aperto. Le voci vengono dai giri di prova del 2026-11-04 (`0.14-beta`) e del 2026-12-21
(`0.29.0`); il 2027-01-01 sono state **ricontrollate nel codice** di `dev` (Android 0.36.0, web 0.31.0), **non sul
dispositivo**. Un bug corretto esce da qui: resta nel CHANGELOG e nella storia di git. Le idee e le funzioni nuove stanno in
[BACKLOG.md](BACKLOG.md), le differenze fra app e web in [DIFFERENZE.md](../web/docs/DIFFERENZE.md).

I nomi (C8, U4, I1…) sono quelli di sempre, così i commit che li citano si ritrovano.

## Da correggere

| # | Che cosa succede | Dove |
| --- | --- | --- |
| **I1** | Un backup fatto da una versione più nuova si importa senza avvisare: ciò che questa non conosce si perde in silenzio | `Backup.read` in `data/Backup.kt` guarda solo `version < 5` |
| **U4** | Nell'editor della task, *Save* con il titolo vuoto chiude e tiene il titolo di prima, senza dire nulla | `save()` in `TaskEditor.kt` |
| **U5** | Con un intervallo fuori scala (`9999` in *Repeat every*) *Save* non fa nulla: il messaggio c'è, ma può essere fuori schermo | `save()` in `TaskEditor.kt` |
| **U9** | Completare o eliminare una task con subtask offre solo le due azioni: si annulla toccando fuori o con Back, ma non c'è *Cancel* | `TaskScreen.kt`, `CompleteParentDialog` |
| **I2** | "1 tasks and 1 notes": manca il singolare prima di importare, nei backup automatici e nel benvenuto | `ProfileScreen.kt`, `AutoBackupsDialog.kt`, `WelcomeScreen.kt`, `PallinoInfoSheet.kt` |

## Da decidere

- **C8. Pin delle note.** Tolti dall'app, ma `pinned` resta nel database, nei backup e nel sync, perché il web lo usa ancora. Va
  tolto insieme da app, web e protocollo, a tappe (skill `semver`, *expand, migrate, contract*).
- **Date che Add non legge**, e restano nel titolo: `Dec 25` (ma `25 Dec` e `December 25` sì) e `on the 15th`, senza il mese.
  Le regole sono in `PlainWords.kt` e `plainWords.ts`.

- **Un backup che entra nello spazio di un altro.** L'importazione unisce gli spazi per nome, su Android e sul web: se ne hai uno
  condiviso da un altro con lo stesso nome, il contenuto del backup finisce lì e lo vedono tutti. Unire due spazi così non è più
  permesso; per il backup va deciso se farne uno nuovo (*Uni 2*) o chiedere. `DataEditor.importBackup` e
  `web/src/lib/data/transfer/ImportBackup.ts`.

## Da riprovare sul dispositivo

Dal codice sembrano a posto o cambiati, ma erano difetti che si vedono solo usando l'app:

- **C10. Nome dell'AVD.** `AGENTS.md` e la skill `test-devices` dicono `Pixel_10`; nel giro del 2026-12-21 l'AVD del PC si
  chiamava `Pixel_10a`. Da allineare al nome vero.
- **U1. Nuovo progetto sotto la tastiera.** La pagina dello spazio ora si alza con la tastiera (`imePadding`) e il nome già
  usato è detto mentre si scrive: da vedere che campo e messaggio restino sopra la tastiera.
- **U8. Undo in una lista.** La riga che torna spostava la lista, e il gesto dopo poteva colpire un'altra task. Le liste sono
  state rifatte.
- **U13. Impostazioni con la pagina scorsa.** Accanto a Back ora resta il titolo della pagina. Da guardare anche la pagina di
  uno spazio.

## Mai provato

- **Notifiche:** arrivo reale e azioni, riepiloghi, permessi negati, cambio di giorno.
- **Dati:** ripristino dei backup automatici, *Erase all data*, import di `.md`, `.pallino` e `.zip`, export delle note.
- **Volumi e testo:** 3000 task e 800 note, Unicode, emoji, RTL, testi molto lunghi, molti spazi e progetti.
- **Backup alterati:** date e ripetizioni non valide, ID duplicati, campi nulli, palette fuori scala, 25 spazi.
- **Aspetto:** testo ingrandito, tablet e schermi larghi, TalkBack, temi, Low colour.
- **Sistema:** rotazione, chiusura del processo da parte del sistema, bozze in Add.
- **Aggiornamento** da una versione vecchia su un telefono vero con un account Pallino Cloud.

## Uscito da questo elenco il 2027-01-01

Per chi trova un nome vecchio in un commit:

- **Corretti:** B1 (un orario impossibile rendeva l'app inapribile), T1, C2, C3, U3 (durata 00:00), U12 (titolo ripetuto sotto
  quello della nota), C9 (il titolo segue il primo `# titolo` sul telefono come sul web). D1–D14, ciò che Add leggeva male:
  ognuno ha il suo caso nel [contratto comune](../core/contracts/add.json), che i test di app e web controllano. `25 dicembre` e
  `Meet at 5`, che stavano fra i non riconosciuti, ora si leggono.
- **Voluto:** U2, il conteggio delle note comprende archiviate e template ([FEATURES.md](FEATURES.md)).
- **Spariti con ciò che riguardavano** (Home, Tasks, Search, Add e il percorso `~ / tasks`, sostituiti dalla 0.31:
  [POOL.md](POOL.md)): C1, C4, C5, C6, C7, C11, S1–S4, U6, U7, U10, U11.
