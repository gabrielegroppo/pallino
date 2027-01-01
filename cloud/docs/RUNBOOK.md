# Runbook: il server della release

Che cosa fare quando serve rimettere in piedi Pallino, o solo tornare indietro nel tempo. I comandi si danno sul server, da
un utente con `sudo`. Qui non ci sono indirizzi, account o chiavi veri: il repository è pubblico.

- [Che cosa gira](#che-cosa-gira)
- [Che cosa tenere fuori dal server](#che-cosa-tenere-fuori-dal-server): da controllare **adesso**, non il giorno del guasto
- [Controlli](#controlli)
- [A. Tornare a un istante](#a-tornare-a-un-istante): dati cancellati o rovinati, il server sta bene
- [Immagini delle note perse o rovinate](#immagini-delle-note-perse-o-rovinate)
- [B. Il server è perso](#b-il-server-è-perso): si riparte da una macchina vuota
- [C. Qualcosa non risponde](#c-qualcosa-non-risponde)
- [Manutenzione](#manutenzione)
- [Che cosa è stato provato](#che-cosa-è-stato-provato)

## Che cosa gira

| Pezzo | Dove | Chi lo gestisce |
| --- | --- | --- |
| API, migrazioni, app web | progetto Compose `pallino-cloud-release` | doco-cd, a ogni release ([DEPLOY.md](DEPLOY.md)) |
| PostgreSQL, Databasus e `images`, che gli fa leggere le immagini | progetto Compose `pallino-db`, in `/opt/pallino-db` | a mano, dai file di [`deploy/db`](../deploy/db) |
| doco-cd | progetto Compose `doco-cd`, file in `/opt/doco-cd` | da solo, dal repository infra |
| HTTPS e dominio | servizio `cloudflared` | tunnel di Cloudflare verso `127.0.0.1:8080` |
| Configurazione della release | `/etc/pallino/pallino.env` | a mano |

PostgreSQL ascolta su `172.17.0.1:5432`, l'indirizzo di Docker sulla macchina: ci arrivano i container e il server, non la
rete. Databasus è su `127.0.0.1:4005`: da un altro computer, `ssh -L 4005:127.0.0.1:4005 <server>` e poi
`http://localhost:4005`.

Le immagini delle note sono file, nel volume `pallino-cloud-release_blob_data`. Databasus le legge via SFTP dal servizio
`images`, che ha quel volume in sola lettura, sta solo sulla rete di `pallino-db` e accetta una chiave sola
(`admin/images_key`): con quella si può leggere e basta.

I backup, tutti cifrati, vanno sul disco del server e su un bucket Cloudflare R2 (orari in UTC):

| Backup | Quando | Conservato |
| --- | --- | --- |
| WAL | ogni 5 minuti, se è cambiato qualcosa | con il suo completo |
| Incrementale | 05, 11, 17, 23 | con il suo completo |
| Completo | domenica 02:00 | gli ultimi 4, circa 4 settimane |
| Dump del database | ogni giorno 03:30 | 7 giornalieri, 4 settimanali, 6 mensili |
| Immagini delle note, tutte | ogni giorno 04:00 | 7 giornalieri, 4 settimanali |
| Databasus stesso | ogni ora | 30 giorni |

Quindi si torna a un istante qualsiasi delle ultime 4 settimane circa, e se il server sparisce si perdono al massimo 5-6
minuti di modifiche, e le immagini aggiunte dopo le 04:00. Ogni backup delle immagini le contiene tutte: su ogni destinazione
lo spazio è fino a 11 volte quello del volume. Quando saranno tante, è la prima cosa da guardare.

## Che cosa tenere fuori dal server

In un gestore di password. Senza la prima riga, i backup su R2 **non si possono decifrare**.

| Che cosa | Dove si trova | Senza |
| --- | --- | --- |
| **Chiave principale di Databasus** | la fa scaricare Databasus | i backup sono inutilizzabili |
| Versione di Databasus | `deploy/db/compose.yaml`: oggi `v3.87.0` | il recupero vuole proprio quella, patch compresa |
| Accesso all'account Cloudflare | | niente R2, niente dominio |
| Login di Databasus | `/opt/pallino-db/admin/databasus_login` | si rifà con `--new-password` di Databasus |
| Copia di `/etc/pallino/pallino.env` | sul server | si riscrive: SMTP, `PUBLIC_URL`, `CLIENT_IP_HEADER`, registrazione |
| Token GitHub di doco-cd | `/opt/doco-cd/git-access-token` | se ne crea un altro |

Il token di GitHub scade: segnarsi la data. Da scaduto, le release smettono di arrivare **senza avvisi**.

## Controlli

```bash
cd /opt/pallino-db
sudo ./databasus.py status    # copie per destinazione, ultimi backup, periodo a cui si può tornare
sudo ./restore.sh             # prova: ricostruisce il database in un container senza rete, conta le righe, butta via tutto
sudo ./restore-images.sh      # prova: scarica le immagini, controlla ogni file, butta via tutto
```

`failing` deve essere 0, il WAL `HEALTHY`, e le due prove finire con `DRILL PASSED`. Conviene farle una volta al mese e dopo ogni
aggiornamento di PostgreSQL o di Databasus. Non toccano i dati veri.

Il nome di un'immagine è l'impronta SHA-256 del suo contenuto, quindi la seconda prova vede da sola un file rovinato
(`spoiled`). `not here` conta le immagini che il database conosce e il backup non ha: quelle aggiunte dopo il backup sono
normali, altre no.

## A. Tornare a un istante

Per dati cancellati o rovinati. `restore.sh` ricostruisce il database **in un volume nuovo**: quello di prima resta intero, e
si può sempre rimettere.

1. Scegli l'istante, in **UTC** (l'ora italiana meno 1 d'inverno, meno 2 d'estate), appena prima dell'errore, e guarda che
   sia fra quelli di `sudo ./databasus.py status`. Se l'errore è di pochi minuti fa, aspettane 5.

2. Ricostruisci. Il server intanto continua a lavorare:

   ```bash
   cd /opt/pallino-db
   sudo ./restore.sh -t '2026-12-29 14:51:16' -v pallino-db_data_20261229
   ```

   Stampa quanti utenti, note e task ci sono. Con `-q 'select …'` risponde a un'altra domanda, per esempio se c'è la nota
   cercata. Se l'istante è sbagliato, ripeti con un altro nome di volume.

3. Metti in uso il volume nuovo. **Tutto quello che è stato scritto dopo quell'istante sparisce dal server**:

   ```bash
   API=pallino-cloud-release-api-1
   sudo docker stop $API
   sudo docker compose stop postgres
   echo 'DATA_VOLUME=pallino-db_data_20261229' | sudo tee .env
   sudo ./setup.sh
   sudo docker run --rm --env-file /etc/pallino/pallino.env --entrypoint migrate \
     "$(sudo docker inspect -f '{{.Config.Image}}' $API)" rotate-epochs
   sudo docker start $API
   curl -s http://127.0.0.1:8080/health/ready
   ```

   `rotate-epochs` non va saltato: i telefoni hanno sincronizzato dopo quell'istante, e così ripartono da zero senza perdere
   i propri dati. Ciò che hanno solo loro torna sul server, quindi può tornare anche una parte di quello che si voleva
   annullare: controlla dall'app.

4. Le immagini di solito ci sono ancora: il server tiene per 45 giorni quelle che nessuna nota usa più. Mancano se era stato
   eliminato uno spazio intero. Si rimettono con il backup di allora, senza toccare le altre:

   ```bash
   sudo ./restore-images.sh -t '2026-12-29 14:51:16' -v pallino-cloud-release_blob_data
   ```

5. Fai subito un backup completo, da cui riparte la storia: `sudo ./databasus.py backup`, poi `status`.

Per ripensarci: gli stessi comandi del punto 3 con il nome del volume di prima (`pallino-db_data`, la prima volta). Il volume
vecchio si elimina dopo qualche giorno, con `sudo docker volume rm`, guardando prima in `.env` quale è in uso.

## Immagini delle note perse o rovinate

```bash
cd /opt/pallino-db
sudo ./restore-images.sh -v pallino-cloud-release_blob_data
```

Mette nel volume quelle che mancano e sostituisce quelle rovinate. Le altre non le tocca, quindi l'API può restare accesa. Se nel
backup stesso qualcuna è rovinata finisce con un errore, dopo aver rimesso le buone: riprova con uno precedente, `-t` e un
istante in UTC.

## B. Il server è perso

Serve una macchina Linux con almeno 2 CPU, 4 GB di RAM e 20 GB di disco. Quella di prima era una Rocky Linux 9. **Il server
vecchio deve restare spento**: due Databasus insieme scriverebbero sugli stessi backup.

1. **Docker**, con il plugin Compose, dal [repository ufficiale](https://docs.docker.com/engine/install/):
   `sudo systemctl enable --now docker`. Poi `git`, `python3` e `ssh-keygen` (pacchetto `openssh`).

2. **PostgreSQL e Databasus, vuoti.** La versione di Databasus dev'essere quella che ha fatto i backup:

   ```bash
   git clone https://github.com/GabrieleGroppo/pallino.git
   sudo cp -r pallino/cloud/deploy/db /opt/pallino-db
   cd /opt/pallino-db
   sudo ./setup.sh              # crea le password e avvia
   sudo ./databasus.py login    # un account provvisorio
   ```

3. **Databasus dal suo backup.**
   - Dal pannello di Cloudflare scarica dal bucket il file più recente fra quelli che iniziano con `databasus-backups-`.
     Rinominalo in `backup.dbbackup`.
   - Apri Databasus (`ssh -L 4005:127.0.0.1:4005 <server>`) ed entra con l'account provvisorio, in
     `/opt/pallino-db/admin/databasus_login`.
   - Nelle impostazioni di Databasus cerca **Recover from a Databasus backup file**, carica il file e incolla la chiave principale. Se
     dice che la versione è un'altra, metti quella in `compose.yaml` e ripeti dal punto 2.
   - A recupero finito tornano account, destinazioni e storia dei backup. Si entra con il login **di prima**.

   ```bash
   sudo ./databasus.py login    # un token nuovo: quello provvisorio non vale più
   sudo ./databasus.py status   # deve elencare i backup di prima
   ```

   Un backup in errore a questo punto è normale: Databasus prova già a collegarsi, con le password vecchie.

4. **Il database**, all'ultimo istante salvato:

   ```bash
   sudo ./restore.sh -v pallino-db_data_ripristinato
   sudo docker compose stop postgres
   echo 'DATA_VOLUME=pallino-db_data_ripristinato' | sudo tee .env
   sudo ./setup.sh set-passwords    # il database ripristinato ha le password vecchie
   sudo ./databasus.py setup        # e le nuove vanno anche a Databasus, con la chiave per le immagini
   ```

   Poi le immagini delle note, prima che arrivi l'API. Il backup nuovo di tutto si fa solo dopo:

   ```bash
   sudo ./restore-images.sh -v pallino-cloud-release_blob_data
   sudo ./databasus.py backup       # FULL, DUMP e IMAGES: COMPLETED
   ```

   Dopo, doco-cd può avvisare che quel volume *already exists but was not created by Docker Compose*: è giusto così.

5. **La configurazione della release.** Rimetti `/etc/pallino/pallino.env` dalla copia, o da
   [`pallino.env.example`](../deploy/pallino.env.example) (con `CLIENT_IP_HEADER=CF-Connecting-IP`, perché davanti c'è il
   tunnel di Cloudflare), poi scrivi la password nuova del database senza mostrarla:

   ```bash
   sudo install -d -m 700 /etc/pallino /etc/pallino/secrets
   sudoedit /etc/pallino/pallino.env
   sudo bash -c 'f=/etc/pallino/pallino.env
     u="postgresql://pallino:$(cat /opt/pallino-db/secrets/pallino)@172.17.0.1:5432/pallino?sslmode=disable"
     sed -i -E "/^(DIRECT_)?DATABASE_URL=/d" $f
     printf "DATABASE_URL=%s\nDIRECT_DATABASE_URL=%s\n" "$u" "$u" >> $f
     chmod 600 $f'
   ```

6. **Le epoche di sincronizzazione**, prima che l'API riparta. L'immagine è quella di `deploy/compose.yaml` su `main`:

   ```bash
   IMG=$(curl -fsS https://raw.githubusercontent.com/GabrieleGroppo/pallino/main/cloud/deploy/compose.yaml \
     | sed -n 's/^x-image: &image //p')
   sudo docker run --rm --env-file /etc/pallino/pallino.env --entrypoint migrate "$IMG" rotate-epochs
   ```

7. **doco-cd**, che porta su l'API e l'app web. Metti il token in `/opt/doco-cd/git-access-token` (GitHub, *fine-grained*:
   solo il repository `doco-cd`, *Contents: Read-only*), poi il `bootstrap.sh` del repository infra
   ([DEPLOY.md](DEPLOY.md#preparare-la-macchina)). In un paio di minuti:

   ```bash
   sudo docker compose -p pallino-cloud-release ps -a    # migrate e web usciti con 0, api healthy
   curl -s http://127.0.0.1:8080/health/ready
   ```

8. **Il dominio.** Installa [`cloudflared`](https://developers.cloudflare.com/cloudflare-one/connections/connect-networks/) e
   collegalo **allo stesso tunnel** di prima, con il comando che dà il pannello (Zero Trust → Networks → Tunnels). Il DNS non
   cambia. Poi `curl -s https://<dominio>/health/live` da un altro computer.

9. **Controlli finali.** Apri l'app sul telefono e sul web, e una nota con un'immagine. Rimetti anche l'accesso remoto
   (NetBird o altro) e gli avvisi di Databasus, se c'erano.

**Se la chiave principale è persa**, i backup non si aprono più. Restano solo i dati che sono già sui
telefoni e nei browser: prima di fare altro, esportali da lì.

**Se Databasus non si recupera ma la chiave c'è**, usa un suo backup più vecchio: ce n'è uno all'ora per 30 giorni.

## C. Qualcosa non risponde

| Sintomo | Guarda | Di solito |
| --- | --- | --- |
| L'app non si collega, `curl` a `127.0.0.1:8080` sì | `systemctl status cloudflared` | il tunnel |
| L'API non è `healthy` | `sudo docker logs --tail 50 pallino-cloud-release-api-1` | il database, o `pallino.env` |
| Il database non parte | `cd /opt/pallino-db; sudo docker compose logs --tail 50 postgres` | disco pieno (`df -h /`) |
| Una release non arriva | `sudo docker compose -p doco-cd logs --tail 50` | `authentication required`: token scaduto |
| Un backup è fallito | `sudo ./databasus.py status`, poi la pagina di Databasus | chiavi di R2, o spazio finito |

Token di doco-cd scaduto: riscrivi il file **sul posto**, perché è montato nel container, e riavvia. Il comando aspetta il
token senza mostrarlo:

```bash
sudo bash -c 'read -rsp "Token: " t && printf "%s\n" "$t" > /opt/doco-cd/git-access-token'
sudo docker restart "$(sudo docker compose -p doco-cd ps -q | head -1)"
```

## Manutenzione

- **Aggiornare PostgreSQL 18.x**: cambia tag e digest in `deploy/db/compose.yaml`, copia il file in `/opt/pallino-db`, fai
  un backup, poi `sudo ./setup.sh`. L'API resta senza database per qualche secondo. Una major (19) è un'altra cosa: il volume
  non è compatibile, serve `pg_upgrade` o un dump.
- **Aggiornare Databasus**: allo stesso modo. Poi aggiorna la versione in questa pagina e aspetta il suo backup dell'ora
  dopo, il primo che si recupera con la versione nuova.
- **Aggiungere R2 su un'installazione nuova**: `sudo ./databasus.py add-r2 https://<account>.r2.cloudflarestorage.com <bucket>`.
  Chiede le due chiavi S3 senza mostrarle. Il token di Cloudflare ha *Object Read & Write* solo su quel bucket. Il bucket va
  creato **senza giurisdizione**: Databasus 3.87 non riconosce gli indirizzi `.eu.` come R2 e fallisce
  ([issue 1030](https://github.com/databasus/databasus/issues/1030)).
- **Aggiungere il backup delle immagini** a una macchina che ha già `pallino-db` da prima. I dati e le password restano, e
  PostgreSQL non si riavvia. Da una copia aggiornata del repository:

  ```bash
  sudo cp -r pallino/cloud/deploy/db/. /opt/pallino-db/
  cd /opt/pallino-db
  sudo ./setup.sh              # crea la chiave e avvia images
  sudo ./databasus.py setup    # aggiunge il backup, sul disco e su R2
  sudo ./databasus.py backup   # FULL, DUMP e IMAGES: COMPLETED
  sudo ./restore-images.sh     # DRILL PASSED
  ```

- **Ripartire senza storia** (nessun backup da recuperare): `setup.sh`, `databasus.py login`, `databasus.py setup`,
  `databasus.py add-r2 …`. Salva subito la chiave principale nuova.

I file di `/opt/pallino-db` sono copie di `deploy/db`: una modifica si fa nel repository e poi si copia. `secrets/`, `admin/`
e `.env` esistono solo sul server.

## Che cosa è stato provato

Il 29 dicembre 2026, con PostgreSQL 18.7 e Databasus 3.87.0:

- **In produzione**: `status`, la prova di `restore.sh` con i dati veri, l'invio dei backup a R2.
- **Su un clone isolato, con una copia dei dati veri**: installazione da zero; ritorno a un istante in un volume nuovo e sua
  messa in uso; `rotate-epochs`; perdita totale, cioè password, volumi e disco locale eliminati, e poi ripartenza dalla sola
  copia remota e dalla chiave, fino all'ultima riga scritta.
- **Le immagini, il 1 gennaio 2027, su un computer di sviluppo** con il server vero e immagini caricate dall'API: backup, prova,
  file mancanti e rovinati rimessi con l'API accesa, volume eliminato e ricostruito, un backup rovinato rifiutato, l'aggiunta a
  un'installazione che aveva già i due backup del database. **Non in produzione, e non su R2.**
- **Non ancora provati**: la copia remota del clone era una cartella, non R2, quindi manca un ripristino che scarichi davvero
  da R2; il recupero di Databasus è passato dalla sua API e non dalla pagina; i punti 1 e 5-9 della sezione B su una macchina
  nuova. Alla prima occasione, aggiorna questo elenco.
