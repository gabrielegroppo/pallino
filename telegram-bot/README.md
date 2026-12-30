# Bot di Telegram

Un bot personale e facoltativo: ogni messaggio che il suo proprietario gli scrive diventa una task di Pallino. La prima riga è il
titolo, le altre la descrizione. Se la chiave vale per più space, il bot chiede in quale con un pulsante per ciascuno e crea la
task quando ne tocchi uno. Un 👍 sul messaggio dice che è salvata. Il bot crea e basta: non elenca, non cambia e non elimina.

Sta fuori dal server: è un programma a sé che usa l'API pubblica con una chiave
([API.md](../cloud/docs/API.md#con-la-chiave)), quindi funziona con qualsiasi server Pallino e da qualsiasi macchina con Docker.
È lui a chiamare Telegram e Pallino: non apre porte. Non fa parte di nessuna release: si copia a mano, e doco-cd non lo tocca.

| File | Che cosa fa |
| --- | --- |
| `bot.mjs` | Il bot: un file solo, per Node 22 o successivo, senza dipendenze |
| `compose.yaml` | Il suo container |
| `setup.sh` | Chiede i valori che mancano, li scrive in `.env` e avvia il bot |
| `bot.test.mjs` | I test: `node --test telegram-bot/bot.test.mjs`, dalla root |

## Avviarlo

1. **Il bot.** Su Telegram scrivi a [@BotFather](https://t.me/BotFather), `/newbot`, e scegli un nome (qui `@il_tuo_bot`). Il token
   che risponde è la password del bot.
2. **Il tuo ID Telegram**, un numero: lo dice, per esempio, [@userinfobot](https://t.me/userinfobot). Il bot ignora chiunque
   altro, senza rispondere.
3. **La chiave API.** In Pallino tocca le tue iniziali → **Connections** → **New**: gli space fra cui vuoi
   scegliere, e solo *Tasks: Create*. Al bot non serve altro, e chi rubasse una chiave così non potrebbe leggere le task.
4. **Sulla macchina**, da una copia del repository. `setup.sh` chiede i tre valori, senza mostrare i due segreti:

   ```bash
   sudo cp -r telegram-bot /opt/pallino-telegram-bot
   cd /opt/pallino-telegram-bot
   sudo ./setup.sh
   ```

   Quando stampa «è pronto», apri `@il_tuo_bot` e scrivigli una task.

## Dopo

- **Cambiare un valore** (un token rigenerato, una chiave scaduta): `sudo ./setup.sh PALLINO_KEY`, con il nome di quello da rifare.
- **Un altro server, o sempre lo stesso space**: aggiungi a mano in `.env` `PALLINO_URL=https://…` (di suo è
  `https://cloud.pallino.me`) o `PALLINO_SPACE=<nome>`, che toglie la domanda, poi `sudo ./setup.sh`.
- **Aggiornarlo**: copia di nuovo `bot.mjs`, `compose.yaml` e `setup.sh`, poi `sudo ./setup.sh`. `.env` resta com'è.
- **I log**: `sudo docker compose logs --tail 50`. Non contengono i messaggi, né il token o la chiave.

## Che cosa sapere

- Se Pallino non risponde il bot riprova, e dopo un po' lo dice in chat. Se è spento il bot, Telegram conserva i messaggi per 24 ore.
- Se la risposta di Pallino si perde per strada, il bot riprova e la task può risultare doppia: una chiave che crea soltanto non
  può controllare se c'è già.
- I messaggi passano dai server di Telegram, e le chat con i bot non sono cifrate end-to-end.
- Una data scritta nel messaggio resta nel titolo: la task non ha giorno.
