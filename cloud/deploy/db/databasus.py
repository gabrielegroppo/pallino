#!/usr/bin/python3 -I
"""Databasus from the command line, on the host (root): docs/RUNBOOK.md.

  databasus.py login            create the first account, or only a new API token when it exists already
  databasus.py setup            local storage, the two databases and their schedules; what exists only gets the
                                current passwords
  databasus.py add-r2 ENDPOINT BUCKET   add a Cloudflare R2 bucket to every backup; asks for the keys, never shows them
  databasus.py status           destinations, latest backups, recovery window
  databasus.py backup           take a full backup and a dump now, and wait for them
  databasus.py download DIR [TIME]      what restore.sh needs; TIME is UTC, 'YYYY-MM-DD HH:MM:SS'
"""
import getpass, json, os, re, shutil, subprocess, sys, time, urllib.error, urllib.parse, urllib.request

HERE = os.path.dirname(os.path.realpath(__file__))
API = os.environ.get("DATABASUS_URL", "http://127.0.0.1:4005") + "/api/v1"
TOKEN, LOGIN, EMAIL = HERE + "/admin/databasus_token", HERE + "/admin/databasus_login", "admin@pallino.local"
WORKSPACE, LOCAL, R2 = "Pallino", "Disco del server", "Cloudflare R2"
KINDS = {"physical": "Pallino: cluster e WAL", "logical": "Pallino: dump"}


def call(method, path, body=None, running_is_fine=False):
    headers = {"Authorization": "Bearer " + open(TOKEN).read().strip(), "Content-Type": "application/json"}
    data = None if body is None else json.dumps(body).encode()
    try:
        with urllib.request.urlopen(urllib.request.Request(API + path, data, headers, method=method), timeout=90) as r:
            text = r.read()
            return json.loads(text) if text else None
    except urllib.error.HTTPError as e:
        problem = e.read().decode()
        if not (running_is_fine and '"already_running"' in problem):
            sys.exit(f"Databasus: {method} {path.split('?')[0]}: {e.code} {problem[:500]}")


def items(reply):
    return reply if isinstance(reply, list) else next(v for v in reply.values() if isinstance(v, list))


def named(path, name):
    return next((i for i in items(call("GET", path)) if i["name"] == name), None)


def workspace():
    return (named("/workspaces", WORKSPACE) or sys.exit("no workspace yet: databasus.py setup"))["id"]


def databases():
    found = {k: named("/databases?workspaceId=" + workspace(), n) for k, n in KINDS.items()}
    return {k: d["id"] for k, d in found.items() if d} or sys.exit("no databases yet: databasus.py setup")


def backups(kind, database):
    return items(call("GET", f"/{kind}-backups?databaseId={database}"))


def save_config(database, config, storages, settings=None):
    call("PUT", "/backup-configs/" + database, {
        "isBackupsEnabled": True, "encryption": "ENCRYPTED", "settings": settings or config["settings"],
        "storages": [{"storageId": s} for s in storages]})


def login():
    def cli(*args):
        return subprocess.run(["docker", "compose", "exec", "-T", "databasus", "databasus", *args], cwd=HERE,
                              stdin=subprocess.DEVNULL, capture_output=True, text=True)
    os.umask(0o077)
    created = cli("--create-user", "--role=admin", "--email=" + EMAIL, "--name=Pallino")
    if created.returncode == 0 and "already exists" not in created.stdout: # it exits with 0 then too
        open(LOGIN, "w").write(created.stdout)
        print("account created: sign-in details in", LOGIN)
    token = cli("--create-api-token", "--email=" + EMAIL)
    if token.returncode:
        sys.exit("no token: " + token.stderr[-300:])
    open(TOKEN, "w").write(token.stdout)
    print("API token in", TOKEN)


def setup():
    space = (named("/workspaces", WORKSPACE) or call("POST", "/workspaces", {"name": WORKSPACE}))["id"]
    query = "?workspaceId=" + space
    local = (named("/storages" + query, LOCAL) or call("POST", "/storages", {
        "workspaceId": space, "name": LOCAL, "settings": {"type": "LOCAL", "subPath": "backups"}}))["id"]
    connection = {"host": "postgres", "port": 5432, "sslMode": "disable", "sshTunnel": {"isEnabled": False}}
    secret = lambda name: open(f"{HERE}/secrets/{name}").read().strip()
    settings = {
        "physical": {"type": "POSTGRES_PHYSICAL", "username": "backup_wal", "password": secret("backup_wal"),
                     "backupType": "FULL_INCREMENTAL_WAL_STREAM"},
        "logical": {"type": "POSTGRES_LOGICAL", "username": "backup_dump", "password": secret("backup_dump"),
                    "database": "pallino", "includeSchemas": [], "excludeTables": [], "excludeTableData": [],
                    "cpuCount": 1, "isSkipUserMappings": False}}
    # Times are UTC. An incremental every 6 hours bounds the WAL a restore replays; the WAL itself leaves every 5 minutes.
    schedules = {
        "physical": {"type": "PHYSICAL", "fullBackupSchedule": {"type": "WEEKLY", "weekday": 7, "timeOfDay": "02:00"},
                     "incrementalBackupSchedule": {"type": "CRON", "cronExpression": "0 5,11,17,23 * * *"},
                     "retention": {"policy": "CHAINS", "chainsCount": 4, "fullBackups": None},
                     "walLagThresholdBytes": 2 << 30,
                     "notificationTriggers": ["BACKUP_FAILED", "CHAIN_BROKEN", "WAL_GAP"]},
        "logical": {"type": "LOGICAL", "schedule": {"type": "DAILY", "timeOfDay": "03:30"},
                    "retention": {"policy": "GFS", "period": "MONTH", "count": 0, "gfsHours": 0, "gfsDays": 7,
                                  "gfsWeeks": 4, "gfsMonths": 6, "gfsYears": 0},
                    "isRetryIfFailed": True, "maxFailedTriesCount": 3, "notificationTriggers": ["BACKUP_FAILED"]}}
    for kind, name in KINDS.items():
        old = named("/databases" + query, name)
        if old:
            # on a new host the passwords in ./secrets are new, and a recovered Databasus knows the old ones
            kept = {k: v for k, v in old["settings"].items()
                    if k not in ("version", "systemIdentifier", "walSegmentSizeBytes")}
            call("PUT", "/databases/" + old["id"], {
                "name": name, "settings": {**kept, "password": settings[kind]["password"]},
                "notifierIds": old.get("notifierIds") or [n["id"] for n in old.get("notifiers", [])]})
            print(name, "is there already: password updated")
            continue
        made = call("POST", "/databases", {"workspaceId": space, "name": name, "notifierIds": [],
                                           "settings": {**connection, **settings[kind]}})
        save_config(made["id"], None, [local], schedules[kind])
        print(name, "added")


def add_r2(endpoint, bucket):
    if not re.fullmatch(r"https://[0-9a-f]{32}\.r2\.cloudflarestorage\.com", endpoint):
        # Databasus 3.87 doesn't recognise .eu. endpoints as R2 and fails: github.com/databasus/databasus/issues/1030
        sys.exit("ENDPOINT must be https://<account>.r2.cloudflarestorage.com: a bucket without a jurisdiction")
    space, new = workspace(), None
    storage = named("/storages?workspaceId=" + space, R2)
    if not storage:
        keys = {}
        for field, label, size in (("s3AccessKey", "Access Key ID", 32), ("s3SecretKey", "Secret Access Key", 64)):
            while field not in keys:
                value = re.sub(r"\x1b\[20[01]~|\s", "", getpass.getpass(f"{label} ({size} characters, hidden): "))
                if re.fullmatch("[0-9a-fA-F]{%d}" % size, value):
                    keys[field] = value
                else:
                    print(f"  got {len(value)} characters, expected {size} hexadecimal ones: again")
        storage = new = call("POST", "/storages", {"workspaceId": space, "name": R2, "settings": {
            "type": "S3", "s3Bucket": bucket, "s3Region": "auto", "s3Endpoint": endpoint, **keys,
            "isVirtualHostedStyle": False, "isSkipTlsVerify": False}})
    path = "/storages/" + storage["id"]
    test = call("POST", path + "/test?probeRevision=" + urllib.parse.quote(call("GET", path)["probeRevision"]))
    if not test["isConnected"]: # HTTP 200 either way
        if new:
            call("DELETE", path)
        sys.exit("R2 refused the test: " + json.dumps(test)[:500])
    for database in databases().values():
        config = call("GET", "/backup-configs/" + database)
        storages = [s["storageId"] for s in config["storages"]]
        if storage["id"] not in storages:
            save_config(database, config, storages + [storage["id"]])
    print("R2 works and receives every backup")


def status():
    names = {s["id"]: s["name"] for s in items(call("GET", "/storages?workspaceId=" + workspace()))}
    for kind, database in databases().items():
        print(KINDS[kind])
        for s in call("GET", "/backup-configs/" + database)["storages"]:
            sync = s["sync"]
            print(f"  {names[s['storageId']]}: {sync['storedBackupCount']} stored, {sync['pendingBackupCount']} pending, "
                  f"{sync['failingBackupCount']} failing")
        for b in [b for b in backups(kind, database) if b.get("type") != "WAL"][:4]:
            print(f"  {b['createdAt'][:19]} {b.get('type', 'DUMP'):11} {b['status']} {b['sizeMb']:.2f} MB")
    wal = call("GET", f"/wal-streams/{databases()['physical']}/statistics?period=DAY")
    print("WAL:", wal["health"]["level"])
    for r in wal["restorableRanges"]:
        print(f"  any instant from {r['from'][:19]} to {r['to'][:19]} UTC")


def backup():
    ids = databases()
    known = {b["id"] for k, d in ids.items() for b in backups(k, d) if b["status"] != "IN_PROGRESS"}
    call("POST", "/physical-backups", {"databaseId": ids["physical"], "kind": "FULL"}, running_is_fine=True)
    call("POST", "/logical-backups", {"databaseId": ids["logical"]}, running_is_fine=True)
    deadline = time.time() + 600
    while time.time() < deadline:
        time.sleep(2)
        new = [b for k, d in ids.items() for b in backups(k, d) if b["id"] not in known and b.get("type") != "WAL"]
        if len(new) >= 2 and all(b["status"] != "IN_PROGRESS" for b in new):
            for b in new:
                print(b.get("type", "DUMP"), b["status"], f"{b['sizeMb']:.2f} MB")
            sys.exit(any(b["status"] != "COMPLETED" for b in new))
    sys.exit("not finished after 10 minutes: databasus.py status")


def download(target, at=None):
    body = {"type": "POINT_IN_TIME", "databaseId": databases()["physical"]}
    if at:
        body["targetTime"] = at.replace(" ", "T") + "Z"
    token = call("POST", "/physical-restore-tokens", body)["token"]
    for path, name in (("/physical-restore-sets?token=" + urllib.parse.quote(token), "set.tar"),
                       ("/physical-recovery-scripts", "recovery.sh")):
        with urllib.request.urlopen(API + path, timeout=600) as source, open(f"{target}/{name}", "wb") as out:
            shutil.copyfileobj(source, out)


COMMANDS = {"login": login, "setup": setup, "add-r2": add_r2, "status": status, "backup": backup, "download": download}
if __name__ == "__main__":
    if len(sys.argv) < 2 or sys.argv[1] not in COMMANDS:
        sys.exit(__doc__)
    try:
        COMMANDS[sys.argv[1]](*sys.argv[2:])
    except TypeError:
        sys.exit(__doc__)
