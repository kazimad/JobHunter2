# Deployment

One small server in AWS Lightsail runs four containers: Caddy (HTTPS), the server, PostgreSQL and a daily copy of the database.
The decision is ADR-019 in [docs/decisions.md](../docs/decisions.md).

| File | What it does |
|---|---|
| `setup.sh` | Runs once on a new server: installs Docker, switches on security updates, makes the secrets |
| `deploy.sh` | Builds the last commit on your computer, copies it to the server and starts it |
| `pull-backup.sh` | Makes a fresh copy of the database and brings it to `~/JobHunter2-backups` |
| `files/` | What lies on the server in `~/jobhunter2` |

## The first time

1. **Create the server** in the Lightsail console: "Create instance", region Stockholm, Linux, "OS Only", Ubuntu 24.04, the plan with
   2 GB of memory for $12, dual-stack network, name `jobhunter2`.
2. **Give it a permanent address:** "Networking", "Create static IP", attach it to `jobhunter2`. Do it before the next steps: the
   certificate belongs to this address.
3. **Open the port for HTTPS:** on the page of the server, tab "Networking", add the rule "HTTPS" (TCP 443) to the IPv4 firewall. Ports
   22 and 80 are open from the start. Leave 80 open: the certificate needs it.
4. **Download the SSH key:** the menu at the top right, "Account", tab "SSH keys", the key of the region Stockholm. It must be the key
   that the server was created with. Then tell your computer about the server. Put the real address instead of `203.0.113.7`:

   ```bash
   mv ~/Downloads/LightsailDefaultKey-eu-north-1.pem ~/.ssh/jobhunter2.pem && chmod 400 ~/.ssh/jobhunter2.pem
   ```

   ```bash
   printf '\nHost jobhunter2\n  HostName 203.0.113.7\n  User ubuntu\n  IdentityFile ~/.ssh/jobhunter2.pem\n  IdentitiesOnly yes\n' >> ~/.ssh/config
   ```

   `ssh jobhunter2` must work now. "Permission denied (publickey)" means that the server knows another key. Then print the public half
   with `ssh-keygen -y -f ~/.ssh/jobhunter2.pem`, open "Connect using SSH" on the page of the server and add that line there to
   `~/.ssh/authorized_keys`.

5. **Create a separate key of the Claude API** for this server in the Claude Console, with its own spending limit. Then the server can
   lose its key without harm to your computer.
6. **Prepare the server.** It asks for the key of the API. The key stays invisible and goes only into a file on the server:

   ```bash
   scp deploy/setup.sh jobhunter2: && ssh -t jobhunter2 bash setup.sh
   ```

7. **Start it:**

   ```bash
   deploy/deploy.sh jobhunter2
   ```

The token for the app is on the server:

```bash
ssh jobhunter2 'grep ACCESS_TOKEN jobhunter2/.env'
```

A new database has no criteria, so save them once with `PUT /profile` (see the [README](../README.md)).

## Later

- **A new version:** commit, then `deploy/deploy.sh jobhunter2`. It brings a copy of the database to your computer first and stops when
  that fails. The server is away for about ten seconds.
- **An older version:** `git checkout` the commit and deploy it. This works only when no migration was added since then. Otherwise put
  back the copy that was made before the deploy.
- **Put a copy back.** Everything that the database has now is replaced:

  ```bash
  ssh jobhunter2 jobhunter2/restore.sh < ~/JobHunter2-backups/jobhunter2-DATE.dump
  ```

  It also brings back what a person has deleted since then. If the profile was deleted, delete it again.

- **What happens there:** `ssh jobhunter2 'cd jobhunter2 && docker compose ps'`. "unhealthy" at `backup` means that there is no copy from
  the last 25 hours. The log: `docker compose logs --tail 50 server`.
- **Change a secret or the daily limit:** edit `~/jobhunter2/.env` on the server, then `docker compose up -d` in that folder. Do not change
  `DATABASE_PASSWORD`: PostgreSQL remembers the first one.
- **Move to another provider:** the same steps on any Ubuntu server, then put the last copy back. The app needs a new build with
  the new address.

## Check the files without a server

The configuration of Caddy asks Let's Encrypt for a real certificate, so it works only on a public address. For a test on your
computer use `issuer internal` there instead of `issuer acme`.
