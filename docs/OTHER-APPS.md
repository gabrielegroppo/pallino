# Pallino e le altre app

Che cosa un'altra app può chiedere a Pallino per Android, con un `Intent`. Sono promesse: i nomi qui sotto non cambiano senza
una versione che lo dica sotto *Breaking* (`.claude/skills/semver/references/android.md`). Per leggere e scrivere le task c'è
l'API di Pallino Cloud ([API.md](../cloud/docs/API.md)): qui si apre soltanto l'app, e non si riceve niente indietro.

| Azione | Extra | Che cosa si apre |
| --- | --- | --- |
| `me.pallino.action.OPEN_TASK` | `me.pallino.extra.TASK_ID`, una stringa | La pagina di una task |
| `com.gabriele.pallino.NEW_TASK` | nessuno | Il riquadro per scrivere una task, sopra l'app da cui si viene |

Il pacchetto è `it.gabrielegroppo.pallino`. Non serve nessun permesso.

## Aprire una task

```kotlin
val open = Intent("me.pallino.action.OPEN_TASK")
    .setPackage("it.gabrielegroppo.pallino")
    .putExtra("me.pallino.extra.TASK_ID", task.id)
try {
    startActivity(open)
} catch (e: ActivityNotFoundException) {
    // Pallino non c'è, o è una versione precedente
}
```

- **L'id** è quello che dà l'API (`id` di una task), un UUID. Maiuscole e minuscole sono uguali.
- **Indietro torna all'app che ha chiamato**, come quando da un evento si apre il calendario. Perché succeda, si chiama
  `startActivity` da un'activity e **senza** `FLAG_ACTIVITY_NEW_TASK`: con quello la pagina si apre fra quelle di Pallino.
  Da una sottotask aperta lì si torna prima alla task.
  E se Pallino era stato avviato proprio da una richiesta con quel flag, Android lo riporta in primo piano sulla task di prima, senza
  passargli quella nuova.
- **Se la task non è sul telefono**, per esempio perché è stata appena creata con l'API, Pallino si sincronizza e la
  apre appena arriva, aspettando 8 secondi al massimo. Se non arriva dice perché, e resta aperto sulla lista: la task è stata
  eliminata o è in uno spazio di un altro account, oppure Pallino non è collegato a Pallino Cloud, non riesce a sincronizzarsi
  o lo sta ancora facendo.
- **Aprire non cambia niente**: né la task, né lo spazio in cui vanno di solito le task nuove.
- Per sapere prima se si può: `packageManager.resolveActivity(open, 0) != null`. Da Android 11 l'app che chiede deve
  dichiarare il pacchetto, o la risposta è sempre no:

```xml
<queries>
    <package android:name="it.gabrielegroppo.pallino" />
</queries>
```

## Scrivere una task

L'azione `com.gabriele.pallino.NEW_TASK` apre il riquadro del + con la tastiera, sopra quello che c'è sullo schermo: è quello
della scorciatoia e del widget *New task* ([FEATURES.md](FEATURES.md)). Resta per un'altra task finché non si tocca fuori o
Indietro. Non accetta un testo già scritto: per creare una task da un'altra app c'è l'API.

## Dove sta il codice

`OpenTask.kt` legge la richiesta, `AppViewModel.findTask` cerca la task, `AppNavigation.backLeaves` dice quando Indietro esce.
`NewTask.kt` ha l'azione del riquadro e `QuickAddActivity.kt` lo mostra. Si prova anche senza un'altra app, ma così Indietro
torna alla Home: `adb` apre sempre fra le pagine di Pallino.

```bash
adb shell am start -a me.pallino.action.OPEN_TASK -p it.gabrielegroppo.pallino --es me.pallino.extra.TASK_ID <id>
```
