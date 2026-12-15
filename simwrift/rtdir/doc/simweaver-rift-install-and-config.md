# SimWeaver Rift — Installation and configuration

SimWeaver Rift is an HLA/DIS datasource gateway with a REST API and a browser-based Web UI.
This guide covers installing the server, starting it, and the configuration files it reads.
Paths in it are relative to the server's **site folder** (in the quick start, the unzipped
folder), unless they say otherwise (1, *The program folder and the site folder*).

- **Using the Web UI:** see [web-ui.md](web-ui.md).
- **Integrating over the REST API:** see [rest-api.md](rest-api.md) and, for Junction, [junction-rest-api.md](junction-rest-api.md).

---

## Requirements

| | |
|---|---|
| **Java** | Java 11 or later. No other libraries are needed |
| **RTI** | For HLA datasources: an RTI for the standards you use (IEEE 1516-2010 and/or IEEE 1516-2025), with its LSD/CRC reachable from the server |
| **DIS** | For DIS and C-DIS datasources: no RTI. The server must receive the UDP traffic (default port 3000; the C-DIS sample uses 3100): broadcast, unicast or multicast, and through the firewall |
| **Network** | Clients must reach the server's HTTPS port (the REST API and the Web UI share one port) |
| **Browser** | A current Microsoft Edge or Google Chrome. No internet access is needed |

---

## 1. Install

### Quick start: unzip and run

For a quick look at a federation or an exercise, or to bridge HLA and DIS from a console:

```
unzip simweaver-junction-0.14.9.zip
cd simweaver-junction-0.14.9
./run.sh            (Windows: run.bat; macOS: run.command)
```

Open `https://localhost:8843/` in a browser. That is all.

- The first start makes the server's own files in that folder: `etc/` (the settings, copied from
  `etc.dist/`), its HTTPS key `etc/tls/server.p12` and `logs/`. Later starts use them and change
  nothing.
- The key's certificate is self-signed, so the browser warns on the first visit. The start-up line
  `HTTPS: etc/tls/server.p12, SHA-256 3F:A2:…` shows its fingerprint: compare it with the one the
  browser shows, then accept it.
- HLA needs your RTI's library: `RTI_JAR=/path/to/your/rti.jar ./run.sh` (see *The RTI library*
  below). DIS needs nothing more.
- **Ctrl+C** stops the server. To start again from scratch, delete `etc/` and `logs/`.
- The folder must be writable. If it is not (unpacked as another user, or into a system folder),
  the server says so and stops: unpack it where you can write, or give it a site folder with
  `--root=` (below).

### The program folder and the site folder (0.14.5)

The unpacked zip is the **program folder**: what a release delivers and an update replaces. The
server never writes into it, except in the quick start, where the program folder is also the site.

```
simweaver-junction-0.14.9/        the program folder
├── run.sh, run.bat, run.command  start scripts: Linux, Windows, macOS
├── lib/simweaverrift.jar
├── webroot/                      the web pages
├── doc/                          this guide and the others
├── fom/                          the delivered FOM modules: ieee1516-2010/, ieee1516-2025/
├── enumerations/                 SISO-REF-010 (2.10)
├── mappings/                     the table between RPR 2 and RPR 3 (Junction)
├── etc.dist/                     the templates a new site's etc/ is made from
├── junctions.dist/               every sample gateway configuration, as delivered (never read by the server)
└── deploy/                       systemd/, windows/, docker/: running it as a service (1b to 1d)
```

The **site folder** holds one running server's own files: its settings, its logs, its key.

```
<site>/
├── etc/
│   ├── server.root.settings      the server's settings (2.1)
│   ├── datasources/              datasource configurations (2.2)
│   ├── junctions/                Junction gateway configurations
│   ├── listprofiles.properties   (2.3)
│   ├── j2j/, auth/               J2J (2.8) and API tokens (2.9), when used
│   ├── tls/server.p12            the HTTPS key, made on the first start
│   ├── fom/                      optional: your own FOM modules, found before the delivered ones
│   └── enumerations/             optional: another SISO-REF-010
├── logs/                         the log files (2.7)
├── cache/maps/                   map tiles, made when needed
├── maps/raster/, maps/overlays/  optional: your maps (2.4, 2.5)
└── .lock                         held while a server runs on this site
```

**Which folder is the site:** `--root=<folder>` on the command line (`root=<folder>` works too), else
the environment variable **`JUNCTION_SITE`**, else the program folder (the quick start). The
start-up lines say which: `Site: /var/lib/simweaver-junction (root)`.

- **A new site** gets its `etc/` from the program's `etc.dist/` on its first start. An `etc/` that
  exists is never changed: not by a start, not by an update, not even for a missing file, so a
  sample you deleted stays deleted.
- **Delivered files** (FOM modules, SISO-REF-010, the RPR table, maps) are looked for in the site
  first, then in the program folder. A site needs no copies of them, and gets a new release's
  without doing anything. A file in the site with the same name hides the delivered one: the
  start-up lines say how many do, and the log file lists them (*… is the same as the delivered …:
  delete it to get updates*).
- **One server per site:** a second server started on the same site stops at once with *the site …
  is in use by another server (pid 4711)*. Several servers on one machine each need a site (and a
  port) of their own; they can share one program folder.

Five commands do their job and stop, without starting the server:

| Command | What |
|---|---|
| `./run.sh --root=<site> --init` | Makes the site: `etc/`, the HTTPS key and `logs/`, and says what it made (or found). For a service, before its first start, to edit the settings first |
| `./run.sh --root=<site> --setup` | The setup wizard (0.14.7, below): server settings, HTTPS certificates, API tokens and datasource configurations, step by step |
| `./run.sh --root=<site> --check` | Checks the configuration (0.14.7, below) and prints what it found. Exit status 0 (fine), 1 (warnings), 2 (errors) |
| `./run.sh --root=<site> --health` | Asks the running server whether it answers (HTTPS, on the port in the site's settings). Exit status 0 when it does, 1 when not: for monitoring and container health checks |
| `./run.sh --root=<site> --new-token=<name>` | Makes an API token (2.9) |

### The setup wizard and the configuration check (0.14.7)

**The check** reads the site's configuration as the server would and says what is wrong, where, and
what to do:

```
./run.sh --root=/var/lib/simweaver-junction --check
...
Server settings
  WARN  SET-001  etc/server.root.settings:14
        webserver.prot is not a known setting (did you mean webserver.port?)
        -> Correct the name, or remove the line
HTTPS
  ok    etc/tls/server.p12: the server's own certificate, valid until 2031-12-10, SHA-256 3F:A2:...
...
Summary: 1 warning, 2 notes
```

- It looks at the folders (can the server write them, files that hide delivered ones, files not read
  because of their names), every key of `etc/server.root.settings`, the gateway and kit files and the
  datasource configurations (unknown keys with the nearest known one, older names, values a setting
  does not take), the HTTPS key store (password, expiry, the names of `webserver.tls.san`, a CA's
  chain), API authentication and its tokens, files with secrets that other accounts can read, syslog,
  SISO-REF-010, the maps, the RTI libraries the configurations need, the FOMs (each is read), the
  gateways as the Junction page judges them (and those that start with the server but cannot), and
  the J2J member list and key. Section 4 lists every finding code.
- It only reads: it makes nothing (not even a missing `etc/`) and connects to nothing. With `--probe`
  it also tries to open the ports the server would listen on and resolves the J2J members' names.
- It reads the files as they are now. A running server uses what it read when it started (server
  settings, the key store): the check says when such a file changed since then.
- `--check=server,junctions,datasources,j2j` checks those parts only; `--json` prints the report as
  JSON (`summary` and `findings` with `severity`, `code`, `file`, `line`, `text`, `fix`) for monitoring;
  `--strict` makes warnings exit with 2; `--plain` leaves out the colour.
- Run it as the server's account, like `--new-token`, so it sees what the server sees.

**The wizard** asks, shows what it will change, and writes only when you say yes:

```
./run.sh --root=/var/lib/simweaver-junction --setup        (Windows: run.bat ...)
```

- The main menu shows the site, whether a server runs on it, and the check's summary. Its parts:
  *Server settings* (the web port; HTTPS: a new key of the server's own with more names, or a
  certificate of your own from a PKCS12 / JKS file or from **PEM files** as CAs deliver them, turned
  into `etc/tls/server.p12` without OpenSSL; logs and syslog; API authentication, its first token and
  MCP; Junction and Infra; maps; and every other setting, with help), *Check the configuration*,
  *Rift datasources* (new from a delivered sample or from scratch, edit, turn off and on, remove) and
  *API tokens* (new, revoke, authentication on and off). Gateways and J2J follow in a later release:
  until then the Config Assistant page and the J2J page, and the check already checks them.
  `--setup=server`, `=check`, `=datasources` or `=tokens` goes straight to one part.
- In every question: Enter keeps the value in brackets, `?` shows the setting's help (its default and
  the guide's section), `<` goes back, `-` returns to the default (the line is removed), `q` leaves the
  part without writing.
- Before writing, it shows every change (old and new lines; passwords as `********`). It changes only
  the lines it has to: comments, blank lines and the order stay. Files with a password, the key store
  and the token file are made readable by the server's account only.
- Every file it changes, renames or removes is copied first to `etc/.backup/<date-time>/`; the last
  20 are kept. *Undo the last change* puts them back.
- After writing, it checks what it changed. Datasource configurations and gateway files are read
  again by a running server; server settings and the key store are used at the next start, and the
  wizard says how to restart.
- Run it as the server's account (`sudo -u simweaver /opt/simweaver/junction/run.sh --root=... --setup`);
  it warns when the site belongs to another account. It reads its answers line by line, so it also
  works in an IDE's console; passwords are not shown when it runs in a terminal.

### The RTI library

**HLA datasources** need the HLA RTI's Java library on the class path, for example
`/opt/anrti/lib/hlaimpl.jar` (in this guide a placeholder for your RTI's jar). It is not part of
SimWeaver. **DIS datasources need no RTI.**

All ways of starting the server below take the library from the variable **`RTI_JAR`**:
- The start scripts have a placeholder default (`/opt/anrti/lib/hlaimpl.jar`,
  `C:\Program Files\anrti\lib\hlaimpl.jar`): change it to your RTI's library, or set an environment
  variable `RTI_JAR`, which overrides it. The services set it in their own settings (1b to 1d).
- Several libraries (e.g. one for HLA 1516-2010 and one for HLA 4) are separated with `:` on
  Linux and macOS and `;` on Windows.
- Set `RTI_JAR` empty for DIS only. A path that does not exist is ignored by Java, so the default
  does no harm where no RTI is installed.
- An optional `JAVA_OPTS` (e.g. `-Xmx2g`) is passed on to Java, and `JAVA_HOME` chooses another
  Java than the one on the `PATH`.

If the RTI also needs native libraries, they must be on `LD_LIBRARY_PATH` (Linux) or `PATH`
(Windows); see the RTI's own documentation.

### 1a. In a console

```
./run.sh                                  (Linux; Windows: run.bat)
./run.sh --root=/srv/junction/lab         a site folder of its own
```

- The scripts find the program folder themselves, also through a link, so they can be started
  from anywhere; the working folder does not matter.
- They run Java with `lib/simweaverrift.jar` and `RTI_JAR` on the class path, main class
  `com.simweaver.rift.Server`. Arguments are passed on to the server: `--root=`, the commands
  above, and any setting, e.g. `webserver.port=9443`.
- **Ctrl+C** stops the server.

### 1b. As a systemd service (Linux)

`deploy/systemd/simweaver-junction.service` runs the server as the user `simweaver`, with the
program in `/opt/simweaver/junction` and the site in `/var/lib/simweaver-junction`. It restarts
the server if it fails, gives it 30 s to resign from its federations when it stops, and keeps it to
its site: the rest of the system is read-only to it (the program folder too), home folders are
hidden.

1. Unpack the zip into `/opt/simweaver` and point the link `junction` at it, so an update only
   moves the link:

    ```sh
    sudo mkdir -p /opt/simweaver
    sudo unzip simweaver-junction-0.14.9.zip -d /opt/simweaver
    sudo ln -sfn /opt/simweaver/simweaver-junction-0.14.9 /opt/simweaver/junction
    ```

2. Create the service user:

    ```sh
    sudo useradd --system --home-dir /var/lib/simweaver-junction --shell /usr/sbin/nologin simweaver
    ```

3. The service's settings: the RTI library and Java options, kept apart from the service file so a
   new version of it never loses them. Set `RTI_JAR` in the copy (empty for DIS only):

    ```sh
    sudo cp /opt/simweaver/junction/deploy/systemd/simweaver-junction.default /etc/default/simweaver-junction
    ```

   (Red Hat and its kin: `/etc/sysconfig/simweaver-junction`; both are read.) It also has
   `JAVA_OPTS`, `JAVA_HOME` and `JUNCTION_ARGS` (more arguments for the server). The RTI must not be
   in a home folder (`ProtectHome=true` hides them from the service).

4. Install, enable and start the service:

    ```sh
    sudo cp /opt/simweaver/junction/deploy/systemd/simweaver-junction.service /etc/systemd/system/
    sudo systemctl daemon-reload
    sudo systemctl enable --now simweaver-junction
    ```

   systemd makes `/var/lib/simweaver-junction` for the user, and the first start makes the site in
   it. To edit the settings before the first start, make the site first:
   `sudo -u simweaver /opt/simweaver/junction/run.sh --root=/var/lib/simweaver-junction --init`.

- `systemctl status simweaver-junction` shows its state; `journalctl -u simweaver-junction -f`
  follows its console output; `sudo systemctl restart simweaver-junction` after a change of the
  settings.
- The settings: `sudo -u simweaver nano /var/lib/simweaver-junction/etc/server.root.settings`
  (as the user, so the server can still read and write its files).
- API tokens (2.9), as the user:
  `sudo -u simweaver /opt/simweaver/junction/run.sh --root=/var/lib/simweaver-junction --new-token=<name>`.
- The setup wizard and the check (1), as the user:
  `sudo -u simweaver /opt/simweaver/junction/run.sh --root=/var/lib/simweaver-junction --setup` (or `--check`).
- An RTI that writes files of its own outside the site needs that folder added to
  `ReadWritePaths=` in the service file.
- J2J's last resort on port 443 (2.8) needs the two `CAP_NET_BIND_SERVICE` lines of the service
  file; remove their `#`.

**Several servers on one machine:** `simweaver-junction@.service` runs one per site,
`/var/lib/simweaver-junction/<name>`, each with its settings in
`/etc/default/simweaver-junction-<name>`. Give each its own `webserver.port` (and `j2j.port`):

```sh
sudo cp /opt/simweaver/junction/deploy/systemd/simweaver-junction@.service /etc/systemd/system/
sudo cp /opt/simweaver/junction/deploy/systemd/simweaver-junction.default /etc/default/simweaver-junction-lab2
sudo install -d -o simweaver -g simweaver /var/lib/simweaver-junction/lab2
sudo -u simweaver /opt/simweaver/junction/run.sh --root=/var/lib/simweaver-junction/lab2 --init
sudo -u simweaver nano /var/lib/simweaver-junction/lab2/etc/server.root.settings     # webserver.port
sudo systemctl daemon-reload && sudo systemctl enable --now simweaver-junction@lab2
```

### 1c. In Docker

`deploy/docker/Dockerfile` builds an image on Java 11 (`eclipse-temurin:11-jre`; another with
`--build-arg BASE=…`) with the program in `/opt/simweaver/junction`, read-only to the server, and
the site on the volume `/var/lib/simweaver-junction`. The server runs as the user 10001
(`simweaver`), not as root. A new image replaces the program; the site stays on its volume.

Build it from the program folder (the build context is that folder, not `deploy/docker`):

```sh
docker build -f deploy/docker/Dockerfile -t simweaver-junction:0.14.9 .
```

The RTI is not in the image. Mount its installation at `/opt/rti`:

```sh
docker run -d --name simweaver-junction --network host \
    -v junction-site:/var/lib/simweaver-junction \
    -v /opt/anrti:/opt/rti:ro \
    simweaver-junction:0.14.9
```

Or with Docker Compose, which does the same from `deploy/docker/compose.yaml` (uncomment the RTI
mount there first):

```sh
docker compose -f deploy/docker/compose.yaml up -d --build
```

- The image expects the RTI library at `/opt/rti/lib/hlaimpl.jar` (a placeholder). For your RTI's
  layout, add `-e RTI_JAR=/opt/rti/<path to its jar>`. For DIS only, leave out the RTI mount.
- **The site:** the first start makes it on the volume. Edit its settings in the container
  (`docker exec -it simweaver-junction vi /var/lib/simweaver-junction/etc/server.root.settings`) and
  restart, or mount a host folder as the site instead of the volume:
  `-v /srv/simweaver-junction:/var/lib/simweaver-junction`, after
  `sudo chown -R 10001:10001 /srv/simweaver-junction`.
- **Network:** `--network host` is the simplest for HLA, because RTIs often open connections in
  both directions between the federate and the CRC/LSD. With Docker's default network, publish the
  server port instead (`-p 8843:8843`, the port from the site's settings) and make sure the RTI can
  reach the container. With J2J (2.8), publish its port too, TCP and UDP
  (`-p 8844:8844 -p 8844:8844/udp`). **DIS needs `--network host`**, because broadcast and
  multicast PDUs do not cross Docker's default network.
- **Health:** the image's health check runs `--health`; `docker ps` shows *healthy* once the server
  answers.
- API tokens (2.9): `docker exec simweaver-junction /bin/sh /opt/simweaver/junction/run.sh --new-token=<name>`
- The setup wizard (1): `docker exec -it simweaver-junction /bin/sh /opt/simweaver/junction/run.sh --setup`;
  the check: `docker exec simweaver-junction /bin/sh /opt/simweaver/junction/run.sh --check`.
  (the site is the container's `JUNCTION_SITE`).
- `docker logs -f simweaver-junction` follows its console output; `docker stop simweaver-junction`
  stops it (it has 10 s unless you give `--stop-timeout 30`; Compose gives it 30 s).
- **Podman** builds and runs the same image with the same commands. Rootless Podman cannot use
  ports below 1024 unless the system allows it, which only matters for J2J's last resort on 443.
- `deploy/docker/Dockerfile.dockerignore` keeps a site (a quick start's `etc/` and `logs/`), the
  Windows and systemd files out of the image.

### 1d. As a Windows service (0.11.4)

Windows cannot run a Java program as a service by itself. There are two ways:

**With WinSW (recommended).** The [Windows Service Wrapper](https://github.com/winsw/winsw)
(MIT licence, a single `.exe`, not part of SimWeaver) runs the server as a real service: it starts
with Windows, is seen in **Services**, restarts the server when it fails, and stops it with Ctrl+C,
so the server resigns from its federations properly. `deploy\windows\simweaver-junction.xml` is its
configuration: the program in `C:\Program Files\SimWeaver\Junction`, the site in
`%ProgramData%\SimWeaver\Junction` (normally `C:\ProgramData\SimWeaver\Junction`). In a command
prompt run **as administrator**, in the program folder:

1. Download `WinSW-x64.exe` (release 2.12) and save it in the program folder as
   `simweaver-junction.exe`.
2. Copy the configuration next to it: `copy deploy\windows\simweaver-junction.xml simweaver-junction.xml`
3. Check it in a text editor:
   - the RTI's library in `<arguments>`: `C:\Program Files\anrti\lib\hlaimpl.jar` is a placeholder:
     change it to your RTI's; remove `;…` after `simweaverrift.jar` for DIS only;
   - `<executable>`: `java` is looked up in the **system** `PATH`, not your own user `PATH`. Give
     the full path to `java.exe` if it is not there;
   - Java options such as `-Xmx2g` go before `-cp`; settings for the server (e.g.
     `webserver.port=9443`) after `--root=…`.
4. Install and start it:

    ```bat
    simweaver-junction.exe install
    simweaver-junction.exe start
    ```

- `simweaver-junction.exe status`, `stop`, `restart` and `uninstall`; or **Services**
  (`services.msc`), *SimWeaver Junction*.
- The first start makes the site. Its settings:
  `notepad "%ProgramData%\SimWeaver\Junction\etc\server.root.settings"` (as administrator), then
  `simweaver-junction.exe restart`.
- The server writes its log files to `<site>\logs`; WinSW keeps its capture of the console in
  `<site>\logs\service`.
- API tokens (2.9): `run.bat --root="%ProgramData%\SimWeaver\Junction" --new-token=<name>`, as
  administrator.
- The setup wizard and the check (1): `run.bat --root="%ProgramData%\SimWeaver\Junction" --setup` (or
  `--check`), as administrator.
- It runs as *LocalSystem* unless you choose an account (in the XML, or in **Services**,
  *Properties*, *Log On*). That account needs to read the program folder and to write the site
  folder: make the folder and give the account *Modify* on it.
- After editing the XML: `simweaver-junction.exe restart` (changes to the account or the start
  mode: `uninstall`, then `install`).

**With Task Scheduler (no extra software).** A task that runs `run.bat` at start-up works too,
with less comfort: it has no console, it is not listed in **Services**, and *End task* kills the
server without a proper resign. In a command prompt run as administrator:

```bat
schtasks /Create /TN "SimWeaver Junction" /TR "\"C:\Program Files\SimWeaver\Junction\run.bat\" --root=C:\ProgramData\SimWeaver\Junction" /SC ONSTART /RU SYSTEM /RL HIGHEST /F
schtasks /Run /TN "SimWeaver Junction"
```

In the task's properties (**Task Scheduler**), set *If the task fails, restart every* 1 minute, and
clear *Stop the task if it runs longer than* 3 days.

**Either way, the Windows firewall** must let the browsers and the other servers in. For example:

```bat
netsh advfirewall firewall add rule name="SimWeaver Junction web" dir=in action=allow protocol=TCP localport=8843
netsh advfirewall firewall add rule name="SimWeaver Junction J2J" dir=in action=allow protocol=TCP localport=8844
netsh advfirewall firewall add rule name="SimWeaver Junction J2J UDP" dir=in action=allow protocol=UDP localport=8844
netsh advfirewall firewall add rule name="SimWeaver Junction DIS" dir=in action=allow protocol=UDP localport=3000
```

(the ports are settings: `webserver.port`, `j2j.port`, each DIS endpoint's port; the RTI has its
own rules.)

### 1e. In a Terminal on macOS (0.11.4)

`run.command` starts the server in a Terminal window: double-click it in Finder, or run
`./run.command` in Terminal. **Ctrl+C** stops it. As with `run.sh`, the program folder is also the
site unless `--root=` or `JUNCTION_SITE` names another, e.g. `./run.command --root=$HOME/SimWeaver/site`.

- It uses Java 11 or later: `JAVA_HOME` when it is set, else the newest Java macOS knows
  (`/usr/libexec/java_home`), else `java` from the `PATH`. Without one it says so.
- Set the RTI's library in the `RTI_JAR` line (or as an environment variable), e.g.
  `RTI_JAR=/Applications/<your RTI>/lib/<its jar> ./run.command`. Empty for DIS only.
- The first time: macOS marks files from the internet as quarantined, so Finder refuses to open
  it. Run once in Terminal, in the program folder:

    ```sh
    xattr -dr com.apple.quarantine .
    chmod 755 run.command
    ```

- Unpack it where you can write (e.g. in your home folder, not in `/Applications`), or give it a
  site with `--root=`.
- macOS asks whether Java may accept incoming network connections: allow it, or the browsers and
  the other servers cannot reach it.

### Check that it runs

When the server is ready, its output shows:

```
Program:       /opt/simweaver/simweaver-junction-0.14.9
Site:          /var/lib/simweaver-junction (root)
Config folder: /var/lib/simweaver-junction/etc
Log directory: /var/lib/simweaver-junction/logs
HTTPS:         etc/tls/server.p12, SHA-256 3F:A2:…:9C
…
HTTPS-server started at <port>
```

Open `https://<server>:<port>/` in a browser. With the server's own self-signed certificate, the
browser warns on the first visit: compare the fingerprint it shows with the `HTTPS:` line, then
accept it, or install the certificate as trusted on the client machines. `--health` (above) asks
the same from a script.

### Updating

**A site of its own** (a service, Docker, `--root=`): unpack the new release next to the old one
and start the server from it with the same site. On Linux, move the link
(`sudo ln -sfn /opt/simweaver/simweaver-junction-0.14.9 /opt/simweaver/junction`) and restart the
service; in Docker, build the new image and start it on the same volume; on Windows, stop the
service, replace the program folder's contents (keep `simweaver-junction.exe` and its `.xml`) and
start it. The site is not touched: the new release's FOM modules, SISO-REF-010, RPR table and web
pages are used at once. New or changed samples are not copied into an existing site: compare the
old and the new `junctions.dist/` and copy what you want from there.

**The quick start** (the program folder is the site): unpack the new release into a new folder and
copy the old folder's `etc/` into it (and `logs/` if you want to keep them), then start the new one.

**From a release before 0.14.5**, where everything was in one installation folder: the folder's
`etc/` is the site's `etc/`. Make a site folder (or a new program folder, for the quick start) and
copy the old `etc/` into it. Then:

- The old `etc/` has copies of the delivered FOM modules (`etc/fom/`), SISO-REF-010
  (`etc/enumerations/`) and the RPR table (`etc/junctions/mappings/`). They still work, but hide the
  new release's: the start-up lines say how many, and the log file lists each, with *the same as
  the delivered … : delete it to get updates*. Delete those; keep the FOM modules of your own in
  `etc/fom/`.
- `etc/junctions.dist/` is in the program folder now: delete the old copy.
- An old `etc/server.root.settings` names `webserver.keystore.path=keystore.jks`: copy that file
  into the site too, or the server makes a new key there (and the browsers see a new fingerprint).
  Or delete the `webserver.keystore.*` lines, and the server makes and uses `etc/tls/server.p12`.
- `logdir=./log` and `map.cache.dir=maps/cache` in the old settings still work; delete the lines
  to get the new defaults `logs` and `cache/maps`.
- Service files from before 0.14.5 ran the server in its installation folder: install the new ones
  (1b to 1d).

### Backups

Back up the **site folder**; the program folder can be unpacked again. Within the site, `etc/` is
what matters; `logs/` and `cache/` can be left out. `etc/tls/server.p12`, `etc/j2j/network.key`
and `etc/auth/` are secrets: keep the backups as safe as the server.

---

## 2. Configure

> The **Config assistant** page of the Web UI (`config-assistant.html`) writes these files for you: it asks what you need and shows each file's name, place and content, ready to copy or download. It does not change anything on the server.

All configuration files are plain text in Java properties format: `key = value`, one per line;
`#` starts a comment. Files are read as UTF-8.

| File | Scope | Read |
|---|---|---|
| `etc/server.root.settings` | Server-wide settings | At startup |
| `etc/datasources/*.datasource.settings` | One datasource configuration per file | Each time the configuration list is shown |
| `etc/listprofiles.properties` | Optional: which attributes the object list shows | At startup |
| `maps/raster/<map>/<map>.tif` | Optional: background maps of the map view | At startup |
| `etc/j2j/network.settings`, `etc/j2j/network.key` | Optional: the J2J network of Junction servers (2.8) | At startup, and on *Reload member list* |
| `etc/auth/api-tokens.settings` | Optional: the API tokens, when API authentication is on (2.9) | At startup, and again within a second of each change |
| `etc/enumerations/SISO-REF-010.xml` | Optional: another release of SISO's enumerations than the delivered one, to name entity types in the object view (2.10) | At startup |
| `etc/tls/server.p12` | The HTTPS key, made on the first start (*HTTPS* below) | At startup |

### 2.1 Server settings: `etc/server.root.settings`

Server-wide settings. Restart the server after changing this file.

| Key | Default | Meaning |
|---|---|---|
| `webserver.port` | `8843` | HTTPS port of the Web UI and the REST API |
| `webserver.root` | `webroot` | The web folder, in the program folder |
| `webserver.keystore.path` | `etc/tls/server.p12` | 0.14.5: the key store with the server's certificate, made on the first start when it does not exist (*HTTPS* below). PKCS12, or JKS from before |
| `webserver.keystore.pwd` | `password` | Its password |
| `webserver.tls.san` | | 0.14.5: more names and addresses for the certificate the server makes, `;`-separated, e.g. `junction.example.org;10.20.0.5` |
| `logdir` | `logs` | Log folder (2.7) |
| `etcdir` | `etc` | 0.11.4: another configuration folder than the site's `etc`, see *Paths* below |
| `syslog.enabled` | `false` | Also send the log to a syslog server (2.7) |
| `syslog.host` / `syslog.port` | / `514` (`6514` for TLS) | The syslog server |
| `syslog.protocol` | `udp` | `udp`, `tcp` or `tls` |
| `syslog.format` | `rfc5424` | `rfc5424` or `rfc3164` (the older BSD format) |
| `syslog.facility` / `syslog.level` | `local0` / `INFO` | Facility; lowest level sent: `SEVERE`, `WARNING`, `NOTICE`, `INFO`, `CONFIG`, `FINE` |
| `syslog.*` (more) | | Names, framing, lengths, queue and TLS trust: see 2.7 |
| `junction.enabled` | `true` | Run SimWeaver Junction gateways (see [junction.md](junction.md)). The 0.9.0 name `junktion.enabled` is still read |
| `junction.dir` | `etc/junctions` | Junction's configuration folder (0.9.0 name `junktion.dir` still read). The program folder's `junctions.dist/` holds every delivered sample, untouched |
| `junction.datasourceconfigs` | `true` | List each gateway endpoint as a datasource configuration; `false`: only the files in `etc/datasources` (Inspect on the Junction page still works) |
| `infra.enabled` | `true` | The Infra page (2.6): the DIS / C-DIS exercises and HLA federations the datasources and gateways have contact with; `false` collects nothing |
| `infra.hla.mom` | `true` | Ask each joined federation's MOM about its federates (2.6); `false`: the federates are known only by their traffic |
| `infra.hla.pollseconds` / `infra.hla.slowpollseconds` | `5` / `60` | Seconds between MOM requests while someone watches a federation / otherwise |
| `infra.dis.forgetseconds` | `600` | A DIS sender not heard for this long is forgotten (`0` = never) |
| `map.enabled` | `true` | The map view of the datasource page (2.4); `false` removes it everywhere |
| `map.file` | | The default background map: an image file, in `map.dir` or anywhere on the server, e.g. `maps/raster/HYP_HR_SR_W_DR/HYP_HR_SR_W_DR.tif` |
| `map.files` | | More maps outside `map.dir`, `;`-separated files |
| `map.dir` | `maps/raster` in the site, then in the program folder | The background maps: one sub folder per map. Set: that folder alone |
| `map.cache.dir` | `cache/maps` | 0.14.5 (was `maps/cache`): map tiles made from them |
| `map.maxzoom` | from the raster | Deepest tile zoom (Natural Earth 10 m: 6); closer zooms scale those tiles |
| `map.default` | the first | Id (file name without extension) of the default map, when `map.file` is not set |
| `map.cache.memorymb` / `map.threads` / `map.jpegquality` / `map.background` | `48` / `2` / `0.85` / `#9db7c9` | Tiles in memory; tile makers; JPEG quality; colour where the raster has no data |
| `map.overlays` | | Shapefiles drawn over the map (2.5), `;`-separated `.shp` files or `.zip` packages |
| `map.overlays.dir` | `maps/overlays` in the site, then in the program folder | Every `.shp` and `.zip` package in this folder (and its sub folders) is an overlay too; a layer in both, the site's. Set: that folder alone |
| `map.overlay.<id>.*` | | The style and labels of an overlay (2.5) |
| `j2j.node.id` | | This server's id in the J2J member list (2.8). J2J itself is switched on by the member list, not here |
| `j2j.*` (more) | | J2J ports, the last resort on 443, timers: see 2.8 |
| `enumerations.siso.file` | `etc/enumerations/SISO-REF-010.xml` when the site has it, else the program's `enumerations/SISO-REF-010.xml` | SISO-REF-010, to name entity types (2.10); empty: none |
| `api.auth.enabled` | `false` | Require an API token for `/api` and a sign-in for the Web UI (2.9) |
| `api.auth.tokens` | `etc/auth/api-tokens.settings` | The token file (2.9) |
| `api.auth.sessionhours` | `12` | How long a browser stays signed in (2.9) |
| `api.auth.origins` | | More origins whose pages may change things with a signed-in browser, `;`-separated, e.g. a reverse proxy's `https://rift.example.org` (2.9) |

**Paths** (0.14.5). A relative path in a setting is relative to the site folder: `logdir=logs`
is `<site>/logs`, `webserver.keystore.path=etc/tls/server.p12` is `<site>/etc/tls/server.p12`. The
one exception is `webserver.root`, the web pages, relative to the program folder. Absolute paths
are used as they are. On Windows, write `/` or `\\` in the settings file (`map.file=D:/maps/x.tif`):
a single `\` is an escape character there.

The site folder itself is not a setting in this file (the file is in it): it is `--root=` on the
command line or the environment variable `JUNCTION_SITE` (1). The start-up lines show what the
server uses: `Program:`, `Site:`, `Config folder:`, `Log directory:` and `HTTPS:`.

**`etcdir`** (0.11.4) still names another configuration folder than the site's `etc`, in the site's
`etc/server.root.settings` or on the command line (e.g. `etcdir=/srv/simweaver/etc`). Everything the
server reads as configuration is then taken from there, and that folder's own `server.root.settings`
is read on top of the site's; a new one is made from `etc.dist/` like a site's `etc`. With a site
folder of its own, `etcdir` is seldom needed. An old `junction.dir=etc/junctions` line means the
default, `junctions` in the configuration folder.

**HTTPS** (0.14.5). The server uses HTTPS only. On its first start it makes its own key,
`etc/tls/server.p12`: an EC P-256 key with a self-signed certificate valid for 5 years, for
`localhost`, the computer's name, `127.0.0.1`, `::1`, the addresses of its network interfaces, and
the names in `webserver.tls.san`. The file is readable by the server's account only. The start-up
line `HTTPS:` shows the certificate's SHA-256 fingerprint: compare it with what a browser shows
before trusting it. The key is never replaced: delete the file and restart to make a new one (after
adding a name to `webserver.tls.san`, say).

**Your own certificate** (e.g. from your organisation's CA). The server makes a key only when the
file `webserver.keystore.path` names does not exist; a file that exists is used as it is and never
replaced.

The quickest way (0.14.7): `./run.sh --root=<site> --setup=server`, *HTTPS*, *a certificate of your
own from PEM files* (or *from a PKCS12 or JKS file*). It takes the files as the CA delivered them
(the certificate, an unencrypted private key, the chain; RSA or EC), shows what it found, makes
`etc/tls/server.p12` with a password of its own, sets both settings and keeps the old key in the
backup; no OpenSSL needed. Restart afterwards. By hand:

1. Put the certificate, its private key and the CA's intermediate certificates in a PKCS12 file,
   e.g. with OpenSSL:

   ```sh
   openssl pkcs12 -export -in server.crt -inkey server.key -certfile ca-chain.crt -name server -out server.p12
   ```

   - Include the intermediate certificates (`-certfile`), or browsers that lack them do not trust
     the server.
   - The private key must have the same password as the file: the server opens both with
     `webserver.keystore.pwd`.
   - Any alias works; the server takes the key in the file. A JKS key store works too, whatever the
     file is called.
2. Put it in the site, e.g. `etc/tls/server.p12`, readable by the server's account (the user
   `simweaver` of the systemd service, the user 10001 in Docker) and by nobody else.
3. Set in `etc/server.root.settings`:

   ```properties
   webserver.keystore.path=etc/tls/server.p12
   webserver.keystore.pwd=<its password>
   ```

   The path is relative to the site folder, or absolute.
4. Restart, and check the start-up line: `HTTPS: etc/tls/server.p12, SHA-256 …` shows your
   certificate's fingerprint. If it says *made now*, the file was not where the setting points, and
   the server made a self-signed key there instead: correct the path, delete that file, restart.

To replace the server's own key with yours, overwrite `etc/tls/server.p12` with your file and set
`webserver.keystore.pwd`. A new certificate later: replace the file and restart. J2J's last resort on
port 443 (2.8) uses the same key store unless `j2j.fallback.keystore` names another.
`keystore-gen-line.txt` in the program folder repeats these commands.

### 2.2 Datasource configurations: `etc/datasources/`

Each `.datasource.settings` file in `etc/datasources/` is one **datasource configuration**:
a recipe from which users start datasources in the Web UI (or with `POST /api/datasources`).
Some samples are provided; copy one and adapt it to add your own:

| File | Name | What |
|---|---|---|
| `hla3-rpr2.datasource.settings` | HLA3-RPR2 | HLA Evolved, RPR FOM v2.0 with Link 16 |
| `hla4-rpr2.datasource.settings` | HLA4-RPR2 | HLA 4, the same RPR FOM v2.0 with Link 16 in the HLA 4 format |
| `hla3-rpr2-comms.datasource.settings` | HLA3-RPR2-Comms | HLA Evolved with RPR v2 and the HLA Comms FOM, taken from the running federation (`datasource.hla.foms=dynamic`: no HLA Comms FOM is delivered; to use your own copy of the HLA Comms FOM files, put them in `etc/fom/ieee1516-2010` and list them) |
| `dis6.datasource.settings` | DIS6 | A DIS 6 network on UDP port 3000 |
| `cdis.datasource.settings` | CDIS | A C-DIS network (SISO-STD-023-2024) on UDP port 3100 |


A file is listed only when it contains both of these settings:

```properties
datasource.name     = HLA3-RPR2
datasource.standard = IEEE1516-2010
```

- `datasource.standard` must be `IEEE1516-2010` (HLA Evolved) or `IEEE1516-2025` (HLA 4), or
  `DIS6` / `DIS7` (DIS 6 / DIS 7), or `CDIS` (C-DIS, Compressed DIS, SISO-STD-023-2024).
- Files without these two settings are skipped by the server, with no message; the configuration
  check (`--check`, 1) lists them.
- Files laid aside by their name are not read (0.14.7): ending with `.off`, `.bak`, `.orig`, `.old`,
  `.disabled` or `~`, or starting with `.`. Rename a file to `x.datasource.settings.off` to turn it
  off (the wizard does this).
- The other settings, such as the RTI connection, federation and FOM files, are shown in the
  samples and in the table below.

| Key | Default | Meaning |
|---|---|---|
| `datasource.name` | | The configuration's name (required) |
| `datasource.standard` | | `IEEE1516-2010`, `IEEE1516-2025`, `DIS6`, `DIS7` or `CDIS` (required) |
| `datasource.hla.lsd` | `""` | HLA: the LSD choices, `;`-separated, the first is the default (*LSD choices* below) |
| `datasource.hla.federation` | | HLA: the default federation |
| `datasource.hla.foms` | | HLA: FOM modules, `;`-separated, or `dynamic` (*FOM from the federation* below). DIS: the RPR FOM the PDUs are mapped to |
| `datasource.hla.customfomrootdir` | the site's `etc/fom`, then the program's `fom` | A FOM folder of your own instead, relative to the site |
| `datasource.hla.customfederatetype` | `SimwRift` | HLA: the federate type |
| `datasource.hla.fddtimeoutseconds` | `15` | HLA, `dynamic`: how long to wait for the federation's FDD |
| `datasource.hla.reconnectondisconnect` / `reconnectintervalseconds` | `true` / `5` | HLA: join again when the RTI connection is lost, and how often to try |
| `datasource.dis.interface` | all | DIS: address, interface name, or a multicast group such as `239.1.2.3@eth0` |
| `datasource.dis.port` | `3000` | DIS: the UDP port |
| `datasource.dis.exid` | `1` | DIS: the default exercise; `0`: every exercise |
| `datasource.dis.entitytimeoutsecs` | `13` | DIS: an entity not heard from this long is removed |
| `datasource.cdis.timeoutmultiplier` | `2.4` | C-DIS: an object is forgotten after this × its heartbeat |
| `datasource.cdis.heartbeat.entitystate` / `.emission` / `.designator` / `.transmitter` / `.iff` | `5` / `10` / `5` / `2` / `10` | C-DIS: the heartbeats agreed in the federation, seconds |
| `datasource.comms.samplerate` / `pcmbyteorder` | `16000` / `little` | HLA Comms audio (*HLA Comms audio* below) |

- FOM files named in `datasource.hla.foms` are looked for in the site's `etc/fom/<standard>/`
  first, then in the program folder's `fom/<standard>/` (0.14.5; `<standard>` is `ieee1516-2010` or
  `ieee1516-2025`). `datasource.hla.customfomrootdir` names one folder of your own instead, relative
  to the site; its `<standard>` sub folder holds the files.
- **DIS configurations** keep the HLA 1516-2010 FOM settings, pointing at the RPR FOM: it is
  the reference that DIS PDUs are mapped to and decoded with. They add:
  - `datasource.dis.exid`: the default exercise, 0–255, where 0 means every exercise. The
    Web UI asks for the exercise when a datasource is created.
  - the DIS interface, port and entity timeout. The interface can be empty (all interfaces),
    an address or interface name, or a multicast group such as `239.1.2.3` or
    `239.1.2.3@eth0`.
  - PDUs read: Entity State (and Entity State Update), Fire, Detonation, Collision, Transmitter,
    Signal (Link 16 Signal PDUs, TDL type 100, as the `Link16RadioSignal` subclasses of the
    Link-16 FOM module, SISO-STD-002), Receiver, Start/Resume, Stop/Freeze, Acknowledge, **Designator** (an
    `EmbeddedSystem.Designator` `<entity>/designator`), **IFF** (an IFF object
    `<entity>/iff-<system type>` of the class of its system type, e.g. `NatoIFFTransponder`, with
    modes, codes and layer 2 data; kept at least 24 s, as IFF heartbeats are 10 s) and
    **Electromagnetic Emission**.
    An Electromagnetic Emission PDU gives an `EmitterSystem` object per emitter
    (`<entity>/emitter-<n>`, hosted by the entity) and a `RadarBeam` or `JammerBeam` (beam
    function *Jamming*) per beam (`<entity>/emitter-<n>/beam-<m>`), as the RPR GRIM maps them.
    A beam that is no longer listed is removed, and so is a system missing from a heartbeat;
    otherwise they time out with the entity timeout.
- **C-DIS configurations** (`datasource.standard = CDIS`, 0.9.18) are DIS 7 configurations
  whose network carries C-DIS: each datagram is decoded to DIS 7 PDUs (all 22 C-DIS PDU types;
  full and partial updates; one or several PDUs per datagram) and then read as above. A partial
  update of an object whose first full update has not arrived is dropped. The decoder forgets an
  object after `datasource.cdis.timeoutmultiplier` (2.4) × its heartbeat
  (`datasource.cdis.heartbeat.entitystate` 5, `.emission` 10, `.designator` 5,
  `.transmitter` 2, `.iff` 10, seconds). Altitude is the height above the WGS84 ellipsoid. See
  [junction.md](junction.md), section 9, *C-DIS endpoints*, for the codec.
- **HLA Comms audio** (HLA, 0.12.0, for the Comms page's *Listen*): HLA Comms PCM16 carries no
  sample rate, so the datasource tells it: `datasource.comms.samplerate` (default `16000`) and
  `datasource.comms.pcmbyteorder` (`little`, the default, or `big`), as `comms.audio.*` in a
  Junction HLA Comms router. RPR / DIS radio audio carries its own rate.
- **Federation probes** (HLA only, 0.11.5): the federation list of the Create dialog comes from a
  probe, one per standard and LSD, shared by all configurations that use it. It connects to the
  RTI when the dialog first asks, not at start-up. When it cannot connect (no RTI at that LSD),
  the console shows one WARNING per probe; it is tried again when the dialog asks (not sooner than
  3 s after a failure), the repeats go to the log file only (at most one line per 10 minutes, or
  when the RTI's message changes), and an INFO line tells when it connects. The RTI library itself
  may print its own messages on a failed connect; those are the RTI's.
- **LSD choices** (HLA only): `datasource.hla.lsd = default;crc2;crc@10.0.0.5:8989` offers
  several, the first is the default. The Create dialog offers the others, and any other value
  can be typed there; empty is the RTI's own default. An empty entry in the list offers that
  too. An LSD that contains `;` cannot be listed, but can be typed.
- **FOM from the federation** (HLA only): `datasource.hla.foms = dynamic` joins without FOM
  files and takes the FOM from the federation, from its MOM object
  (`HLAobjectRoot.HLAmanager.HLAfederation`, attribute `HLAcurrentFDD`). The datasource then
  decodes whatever FOM the federation runs. The federation must already exist; the
  datasource never creates it. `datasource.hla.fddtimeoutseconds` (default 15) is how long it
  waits for the FDD after the join. Classes added later by federates that join with more FOM
  modules are seen after the datasource is removed and created again.
  - A class that appears more than once in the FDD is combined (0.14.9), as the RTI did: some
    RTIs list a class once per FOM module that declares it. The log says which classes
    (*FOM note: ... appears more than once*). Copies that contradict each other, such as the
    same attribute with another datatype, are still an error.
  - When the FDD cannot be read as a FOM, it is saved in the log folder as
    `fdd-datasource-<name>.xml` (0.14.9), and the error names the file. The line numbers in
    the error are lines in that file. It is replaced at the next failure of the same datasource.

  ```properties
  datasource.name     = Blue, FOM from the federation
  datasource.standard = IEEE1516-2010
  datasource.hla.lsd  = default
  datasource.hla.foms = dynamic
  datasource.hla.federation = Blue
  ```
- **FOM modules that define the same datatype** (0.14.9): a datatype with the same name in
  several modules must be defined the same way. A difference only in the names of the types it
  is built on is accepted when those types encode the same way (the same size and byte order,
  all the way down), and the first module's definition is kept. Typical case: RPR FOM v2 builds
  `UnsignedInteger32` on its own `RPRunsignedInteger32BE`, because IEEE 1516-2010 has no unsigned
  basic types, and another FOM builds it on `HLAinteger32BE` or a basic type of its own. The log
  shows a *FOM note* for each such datatype, and says *signed vs unsigned* when one side is
  signed. Load the module whose definition you want first. A real difference (another size or
  byte order, other record fields) is still an error.
- The folder is read again each time the configuration list is shown. New or changed files
  appear without a restart.

### 2.3 Object list attributes: `etc/listprofiles.properties` (optional)

Sets which attributes the Web UI's object list shows per object class. Without this file,
RPR defaults are used: for example, `EntityIdentifier`, `EntityType` and `ForceIdentifier`
for RPR entities. Each line names a class and its attributes, in display order:

```properties
rift.listprofile.HLAobjectRoot.BaseEntity = EntityIdentifier, EntityType, ForceIdentifier
rift.listprofile.EmbeddedSystem.RadioTransmitter = HostObjectIdentifier, Frequency, TransmitterOperationalStatus
```

- A setting also applies to the subclasses of that class.
- The `HLAobjectRoot.` prefix may be left out.
- Classes without a setting show their first three attributes.
- An empty value removes a default for that class.

Restart the server after changing this file.

### 2.4 Maps: `maps/raster/` (optional)

The datasource page can show its objects on a map (**Map** in the object panel, or **Map tab** for
a page of its own). The background comes from a raster image of the world in latitude/longitude,
for example the Natural Earth *Cross Blended Hypso with Shaded Relief, Water, and Drainages*
(10 m, `HYP_HR_SR_W_DR.tif`, 21600 × 10800 pixels):

```
<site>/maps/raster/HYP_HR_SR_W_DR/HYP_HR_SR_W_DR.tif
```

- One sub folder per map. Maps in the program folder's `maps/raster/` are offered too (0.14.5), so
  maps can come with a release or be added per site. A map's id is its file name without the extension.
- **The default map** is `map.file` when set, else `map.default`, else the first one found.
  `map.file` can name a file outside `maps/raster`, and `map.files` adds more such files:

  ```properties
  map.file=D:/maps/region-north.tif
  map.files=D:/maps/world-light.tif; maps/extra/night.tif
  ```

- **Each user can pick another one.** With two maps or more, the map view has a map chooser (the
  default is marked). The pick is remembered in that browser for every datasource; choosing the
  default again forgets it. The **Map tab** link and `map.html?…&map=<id>` carry a pick that is not
  the default, so a copied link shows the same background. Users choose among the maps the server
  offers; they cannot point the server at a file of their own.
- **Formats:** TIFF (uncompressed is read straight from the file and is fastest; LZW, Deflate,
  PackBits and JPEG compressed TIFFs work through Java's own reader, more slowly), also PNG and JPEG.
- **Where it lies:** a world file next to the image (`.tfw`, `.wld`), else the GeoTIFF tags, else
  the whole globe (180° W to 180° E, 90° N to 90° S, as the Natural Earth rasters). Only
  latitude/longitude rasters are placed correctly; projected ones are reported in the log.
- **Tiles** (256 px, Web Mercator) are made from the raster when first needed and kept in
  `cache/maps` (rebuilt when the raster file changes). The world view is made in the background
  at start-up. The console shows one line (`Map: 2 background maps (default …), 8 overlays
  loading; the layers are listed in the log file`) and any problems; the log file
  (`simwjunction.log`, 2.7) shows each map it found (0.11.5):

  ```
  Map:           HYP_HR_SR_W_DR (default): maps/raster/HYP_HR_SR_W_DR/HYP_HR_SR_W_DR.tif, 21600 x 10800, uncompressed TIFF, 3 x 8 bit RGB, strips of 1 row; whole globe (no georeferencing found); zoom 0-6
  ```

- Without a map the view still works, on a plain background with a grid.
- `map.enabled=false` in `etc/server.root.settings` removes the map from the Web UI and the API.

### 2.5 Map overlays: shapefiles (optional)

Shapefiles (coastlines, borders, roads, towns, airports, areas) can be drawn over the background
map. Users turn each one on or off in the map view (**▦ OVERLAYS**); the server decides which
files there are and how they look.

```properties
map.overlays=D:/gis/roads.shp; D:/gis/towns.zip
# or put them in maps/overlays/: the .zip packages as downloaded, or unpacked .shp files

map.overlay.roads.color=#c0392b
map.overlay.roads.width=1.5
map.overlay.towns.label=NAMN
map.overlay.towns.labelrank=INVANARE
map.overlay.towns.labelminzoom=6
```

- **Files.** A `.shp` with its `.dbf` (attributes: labels), `.prj` (coordinate system) and `.cpg`
  (text encoding) next to it, as GIS tools write them. An overlay's id is its file name without
  `.shp` (`roads`), and its settings are `map.overlay.<id>.*`.
- **Zip packages** are read as they are, nothing is unpacked: drop the `.zip` from the download
  site into `maps/overlays/`. A package may hold one layer or several, at any folder depth; each
  `.shp` in it is an overlay, with the `.dbf`, `.prj` and `.cpg` of the same name in the same
  folder of the zip. Other files in it (README, `.shx`, `__MACOSX/`) are ignored. When the same
  layer (same `.shp` name) is both in a zip and unpacked, the unpacked files are used and the log
  says so. A package or layer that cannot be read is shown in the log and in `problems` of
  `GET /api/maps`; the other overlays still work. To update a layer, replace its zip; the tiles
  are made again on the next start.
- **Coordinate systems** (from the `.prj`):
  - longitude/latitude: WGS 84, ETRS89, SWEREF 99 geographic;
  - Transverse Mercator: SWEREF 99 TM and its local zones, UTM, Gauss-Krüger;
  - Web Mercator.
  - Without a `.prj`, coordinates that look like longitude/latitude are taken as such.
  - Other projections (Lambert, RT 90 on its own datum, ...) are reported in the log and not drawn.
  - No datum shift is applied: data on ETRS89 / SWEREF 99 / WGS 84 is placed within a metre;
    other datums can be off by tens to hundreds of metres, and the log says so.
- **Shapes:** points, multipoints, lines and polygons (with holes), also their Z and M variants.
- **Text encoding** of the `.dbf`: the `.cpg` when there is one, else the dBASE language octet,
  else UTF-8 with a Windows-1252 fallback (Swedish data without a `.cpg` reads right).
- **Style** (`map.overlay.<id>.…`):

  | Key | Default | Meaning |
  |---|---|---|
  | `name` | the file name | Name in the overlay menu |
  | `color` | from a palette | Lines, outlines and point borders: `#rrggbb` or `#rrggbbaa` |
  | `width` | `1.2` | Line width in pixels |
  | `fill` | none | Polygon fill, usually half transparent: `#3498db40` |
  | `point` | `3` | Point radius in pixels; `0` draws no symbol |
  | `pointfill` | the colour | Point fill |
  | `minzoom` / `maxzoom` | `0` / `18` | Zoom levels the overlay is drawn at |
  | `visible` | `true` | Shown until the user turns it off |
  | `label` | none | `.dbf` field with the label text (e.g. `NAME`); without it, no labels |
  | `labelminzoom` | `6` | Labels from this zoom level on |
  | `labelrank` | none | Numeric `.dbf` field that decides which labels win where they would overlap |
  | `labelorder` | `desc` | `desc`: a higher value wins (population); `asc`: a lower one (rank 1 first) |
  | `labelcolor` | `#1b2631` | Label colour (drawn with a white halo) |

- **Labels** are placed by the browser, never cut at tile edges: at the point (to its right),
  the middle of a line, or the centre of a polygon. Where two would overlap, the one that ranks
  higher is shown.
- **Tiles** (transparent PNG) are drawn from the shapes when first asked for and kept in memory
  and under `cache/maps/overlays/<id>/` (made again when a file or the style changes). The files
  are read in the background at start-up; the log file shows each one (0.11.5: not the
  console, which only shows an overlay that cannot be read or has a problem):

  ```
  Map overlay:   towns: D:/gis/towns.zip!towns.shp, 1956 point features (point), SWEREF99_TM (Transverse Mercator, GRS 1980), 1956 labels (NAMN), 11.120..24.150 E, 55.340..69.050 N
  ```

- Which overlays are on is remembered in each browser (**Clear browser data** forgets it).

**Example: Natural Earth 10 m** (public domain, naturalearthdata.com). The downloaded zips go
in `maps/overlays/` as they are (`ne_10m_coastline.zip`, `ne_10m_airports.zip`, ...); the ids are
the `.shp` names in them:

```properties
map.overlay.ne_10m_coastline.name=Coastline
map.overlay.ne_10m_coastline.color=#1f4e79
map.overlay.ne_10m_coastline.width=0.9

map.overlay.ne_10m_admin_0_boundary_lines_land.name=Borders
map.overlay.ne_10m_admin_0_boundary_lines_land.color=#7d3c98cc
map.overlay.ne_10m_admin_0_boundary_lines_land.width=1.4

map.overlay.ne_10m_populated_places_simple.name=Towns
map.overlay.ne_10m_populated_places_simple.color=#4a2c2a
map.overlay.ne_10m_populated_places_simple.pointfill=#ffffff
map.overlay.ne_10m_populated_places_simple.point=2.5
map.overlay.ne_10m_populated_places_simple.label=name
map.overlay.ne_10m_populated_places_simple.labelrank=pop_max
map.overlay.ne_10m_populated_places_simple.labelminzoom=4

map.overlay.ne_10m_airports.name=Airports
map.overlay.ne_10m_airports.color=#b03a2e
map.overlay.ne_10m_airports.point=3.5
map.overlay.ne_10m_airports.minzoom=5
map.overlay.ne_10m_airports.label=name
map.overlay.ne_10m_airports.labelrank=scalerank
map.overlay.ne_10m_airports.labelorder=asc
map.overlay.ne_10m_airports.labelminzoom=7
map.overlay.ne_10m_airports.labelcolor=#7b241c
```

Field names are matched without regard to case, so `name` and `NAME` both work (the full
`ne_10m_populated_places` writes them in upper case). Its id is then `ne_10m_populated_places`.

### 2.6 The Infra page (0.9.20)

**Infra** in the top bar (`infra.html`) lists what this server has contact with, from everything that is running: Rift's datasources and Junction's gateway endpoints. Nothing needs configuring.

| List | What appears |
|---|---|
| DIS 6 / DIS 7 exercises | Every exercise a DIS socket hears, by protocol version, *before* the socket's own version and exercise filters: a DIS 7 datasource listening to exercise 1 also reports the DIS 6 exercise 3 on its port |
| C-DIS exercises | The exercises of the C-DIS a C-DIS datasource or endpoint decodes |
| HLA 1516-2010 / 1516-2025 federations | Every federation a datasource or an endpoint has joined |

- **One row per contact.** The same exercise heard by two sockets (a datasource and a gateway on port 3000, say) is two rows, each with its source. The source links to the datasource page or the Junction page.
- **A row opens to its live detail** (every 1.5 s):
  - *Exercise*: the PDU types, and each sender — address and port (*this computer* when it is one of the server's own addresses), the site and application numbers in its PDUs, entities, PDU types, PDUs per second, traffic and the last minute as a sparkline. Site and application are read from the first record of every PDU (8-bit numbers for the Live Entity family). A Junction endpoint does not list its own PDUs.
  - *Federation*: the RTI, the time implementation and the federates. Name, type, host, state and time state come from the MOM (`HLAmanager.HLAfederate`), with what each one sends and receives per second (from the MOM's counters) and what this datasource or endpoint receives from it (by producing federate). Click a federate for all its MOM values and **Ask the MOM for publications & subscriptions**: the RTI answers with report interactions, shown as object classes with their attributes and interaction classes (passive subscriptions marked).
- **How the MOM is used.** The federate that is already joined subscribes the MOM classes and asks for their values with attribute update requests: every `infra.hla.pollseconds` while someone has the federation open, every `infra.hla.slowpollseconds` otherwise. Publications and subscriptions are asked for only on the button. Nothing is sent that changes the federation (no `HLAsetTiming`, no switches). An RTI whose MOM lacks an attribute or report of the standard is shown with what it has; without a MOM the federates are known by their traffic only.
- **Breakout tab.** Tick rows and **Open breakout tab**: a tab (`infra.html?watch=key1,key2`) that keeps showing those items, live, while you work elsewhere. The keys stay the same when the same datasource configuration or gateway starts again, so the tab picks an item up again after a restart; until then it says *not connected now*. The marks are kept in your browser.
- The rows stay while their source runs. A DIS sender is forgotten after `infra.dis.forgetseconds` of silence, a resigned federate after five minutes.

### 2.7 Logging and syslog (0.9.22)

**The log folder.** The server writes everything it prints to `<logdir>/simwjunction.log`; warnings and errors also go to `simwjunction.err.log`. Each line starts with the date and time; each file is rotated at 1 MB, five files kept. A log line is `LEVEL: text`, and an *event* (below) adds its fields in brackets:

```
2026-10-26 21:01:54.476 NOTICE: Datasource HLA3-RPR2 (Blue) created  [event=datasource.created id=4b33… config=HLA3-RPR2 standard=IEEE1516_2010 federation=Blue by=10.0.0.5]
```

**Events.** Lifecycle and audit events, logged at level `NOTICE` (normal but significant) or, when something failed, `WARNING`. Each carries `event=<id>` and `by=` — who asked for it:

| `by=` | Meaning |
|---|---|
| an IP address, e.g. `10.0.0.5` | A REST call (the Web UI or a script) from that client. Behind a proxy that sets `X-Forwarded-For`: `10.0.0.1 (forwarded for 10.0.0.5)`; the forwarded address is the client's claim, not checked |
| `autostart` | A gateway with `junction.autostart=true` at start-up |
| `shutdown` | The server stopping |
| `rti`, `reconnect` | The RTI or the network (a lost connection, a reconnect) |
| `server` | The server itself |

| Event | Level | Fields |
|---|---|---|
| `server.started` / `server.stopping` / `server.stopped` | NOTICE | `version`, `port`, `pid` |
| `server.webfailed` | SEVERE | `port`: the web server could not start |
| `datasource.created` / `datasource.createfailed` | NOTICE / WARNING | `id`, `config`, `standard`, `federation`, `lsd`, `code` (failed) |
| `datasource.removed` / `datasource.removefailed` | NOTICE / WARNING | `id`, `config`, `federation`, `code` (failed) |
| `datasource.connectionlost` | WARNING | `id`, `config`, `federation`: the RTI connection (or the DIS socket) was lost; the datasource is removed |
| `gateway.started` / `gateway.startfailed` | NOTICE / WARNING | `gateway`, `instance`, `group`, `targets`, `code` (failed: also a start the server refused, e.g. `VARIABLES_REQUIRED`) |
| `gateway.stopped` | NOTICE | `gateway`, `instance`, `group` |
| `group.started` / `group.startfailed` | NOTICE / WARNING | `group`, `instance`, `started`, `failed` (startfailed: none started) |
| `group.stopped` | NOTICE | `group`, `instance`, `stopped` |
| `endpoint.connectionlost` / `endpoint.reconnected` | WARNING / NOTICE | `gateway`, `endpoint`, `federation`: a Junction HLA endpoint lost its RTI connection / joined again |

**The console and the log file** (0.11.5). The console shows what needs attention; a few details
go to the log file only: each background map and overlay read at start-up (2.4, 2.5), and the
repeats of a federation probe that cannot reach its RTI (2.2, *Federation probes*).

**Syslog.** With `syslog.enabled=true` the server sends the same log to a syslog server too (rsyslog, syslog-ng, a SIEM). Messages wait in a queue, so logging never waits for the network; while the syslog server cannot be reached the queue is kept and sending is retried (after 1 s, doubling up to a minute). When the queue is full, newer messages are dropped; after the next connection a NOTICE tells the syslog server how many. The local log notes once that syslog cannot be reached, and when it is connected again. The Web UI's server readout (top bar, tooltip) shows the syslog target and what was sent, queued and dropped; `GET /api/serverinfo` has it as `syslog`.

| Key | Default | Meaning |
|---|---|---|
| `syslog.enabled` | `false` | Send the log to a syslog server |
| `syslog.host` | (required) | Its name or address |
| `syslog.port` | `514`; `6514` for TLS | Its port |
| `syslog.protocol` | `udp` | `udp` (RFC 5426: one message per datagram, nothing is known about delivery), `tcp` (RFC 6587) or `tls` (RFC 5425: TCP with TLS) |
| `syslog.format` | `rfc5424` | `rfc5424`, or `rfc3164` for older collectors (BSD format, local time without a year) |
| `syslog.facility` | `local0` | `kern`, `user`, `mail`, `daemon`, `auth`, `syslog`, `lpr`, `news`, `uucp`, `cron`, `authpriv`, `ftp`, `local0` … `local7`, or a number 0-23 |
| `syslog.level` | `INFO` | Lowest level sent: `SEVERE`, `WARNING`, `NOTICE` (events and problems only), `INFO`, `CONFIG`, `FINE` (more detail than the local log shows) |
| `syslog.appname` | `simweaver` | APP-NAME (RFC 5424) / TAG (RFC 3164) |
| `syslog.hostname` | this computer's name | HOSTNAME in each message |
| `syslog.tcp.framing` | `octet` (rfc5424), `lf` (rfc3164) | TCP / TLS: octet counting (`<length> <message>`) or a line feed after each message (for collectors that read lines) |
| `syslog.maxlength` | `2048` (UDP; `1024` with rfc3164), `8192` (TCP, TLS) | Longer messages are cut |
| `syslog.queuesize` | `10000` | Messages kept while the syslog server cannot be reached |
| `syslog.bom` | `true` | RFC 5424: mark the message as UTF-8 with a BOM, as the RFC asks; `false` for collectors that show it as junk |
| `syslog.tls.truststore` | Java's CA certificates | TLS: a `.jks` or `.p12` file with the certificate of the CA that signed the syslog server's certificate (or that certificate itself) |
| `syslog.tls.truststorepassword` | | Its password |
| `syslog.tls.verifyhostname` | `true` | TLS: the server's certificate must name `syslog.host`; `false` accepts any certificate the trust store trusts |

A mistake in these settings (an unknown protocol, no host) is shown at start-up (`Syslog: WARNING: …`) and syslog stays off; the server starts anyway.

A message in RFC 5424 format:

```
<133>1 2026-10-26T21:01:54.476+01:00 rift-1 simweaver 2645 datasource.created [origin software="SimWeaver" swVersion="0.9.22"] Datasource HLA3-RPR2 (Blue) created  [event=datasource.created id=… by=10.0.0.5]
```

- PRI = facility × 8 + severity. `SEVERE` is severity 3 (error), `WARNING` 4, `NOTICE` 5, `INFO` 6, `CONFIG` and `FINE` 7 (debug).
- MSGID is the event id (`-` for other messages), so a collector can filter on it; the event's fields are in the message as `key=value` pairs.
- The process id is the PROCID. Line breaks in a message become ` | `.

Example: TLS to a central collector, events and problems only.

```
syslog.enabled=true
syslog.host=logs.example.org
syslog.protocol=tls
syslog.tls.truststore=etc/syslog-ca.p12
syslog.tls.truststorepassword=changeit
syslog.level=NOTICE
```

### 2.8 J2J network (0.10.0)

**J2J** (Junction to Junction) connects SimWeaver servers into one network: each server keeps encrypted links to the others, traffic finds its way through the servers that can reach each other, and the **J2J** page (`j2j.html`) shows every member, how it is reached and how well. Junction gateways on different servers share traffic through it in *sessions*: a gateway joins one with a `j2j` endpoint ([junction.md](junction.md), *J2J sessions*) — DIS PDUs as they are, or the objects and interactions of an HLA object model (RPR, NETN, HLA Comms …).

J2J is **off** until `etc/j2j/network.settings` lists members. While it is off nothing listens and the **J2J** button is hidden in the top bar.

**Switching it on** — on every server of the network:

1. Put **the same** `etc/j2j/network.settings` on every server: the whole network, also the servers it cannot reach itself.
2. Put **the same** network key in `etc/j2j/network.key` (the J2J page makes one: *New key text*).
3. Set this server's own id in `etc/server.root.settings`: `j2j.node.id=sto-1`.
4. Restart the server, or open the J2J page and press **Reload member list**.

```
# etc/j2j/network.settings - the same file on every member; no members = J2J off
network.id=exercise-net
network.name=Exercise network North

member.sto-1.name=Stockholm lab
member.sto-1.addresses=10.10.0.5:8844; 192.0.2.10:8844
member.sto-1.fallback=gw.sto.example.org:443
member.sto-1.site=North

member.got-2.name=Gothenburg
member.got-2.addresses=10.20.0.7
member.got-2.site=West

# no addresses: behind NAT or a strict firewall, it dials out
member.mlm-3.name=Malmo
member.mlm-3.site=South
```

| Key | Meaning |
|---|---|
| `network.id` | The network's id (required). Servers of another network are refused |
| `network.name` | A name for the page |
| `member.<id>.name` | A name for the page. The `<id>` (1-32 of `a-z`, `0-9`, `-`) is fixed: it is how the servers know each other |
| `member.<id>.addresses` | Where it listens, tried in order, `;`-separated `host` or `host:port` (port `8844` when not given). None: nobody dials it; it dials the others |
| `member.<id>.fallback` | The last resort, `host:443`: J2J inside TLS, for sites where only HTTPS gets through |
| `member.<id>.site` | Optional: groups servers in the network diagram |
| `member.<id>.connect` | `false`: no server dials it (known to be out of reach); it is reached when it dials, or through others |

```
# etc/j2j/network.key - the same on every member; keep it secret (readable by the server's account only)
k1=3q2+7wQ0yk1o2J6m2b1pZ7C5mQ0jY8c9aYd6Hc1yJ0E=
```

- A key is `<key id>=<32 random octets in base64>`. The page shows only its id and a fingerprint (8 hex digits): compare fingerprints over the phone, never the key.
- **Changing the key without a stop:** add the new key as a second line on every server; then add `preferred=k2` on every server (new links use it); then remove the old line. Reload the member list after each step.

**Server settings** (`etc/server.root.settings`, read at start-up):

| Key | Default | Meaning |
|---|---|---|
| `j2j.node.id` | | This server's id in the member list (required when the list has members) |
| `j2j.port` | `8844` | TCP and UDP port of the links |
| `j2j.bind` | all addresses | Listen on this address only |
| `j2j.udp` | `true` | Also use UDP for best-effort traffic; `false`: TCP only |
| `j2j.fallback.port` | `443` | Port of the TLS last-resort listener; `0`: none. On Linux a port below 1024 needs the right to bind it (e.g. `setcap cap_net_bind_service=+ep` on `java`, or a firewall redirect from 443 to a high port) |
| `j2j.fallback.keystore` / `j2j.fallback.keystorepwd` | the web server's key store | Certificate of the TLS listener. It is not checked by the other side: the J2J handshake inside authenticates |
| `j2j.fallback.proxy` | | `host:port` of an HTTP proxy: the last resort is dialled through it with `CONNECT` |
| `j2j.fallback.retryseconds` | `60` | On the last resort, the primary addresses are tried again this often |
| `j2j.deadseconds` | `5` | A link that has not been heard from for this long is down (2-120) |
| `j2j.rekeyminutes` | `60` | A link gets fresh keys this often, without a break (at most 60) |
| `j2j.session.lostseconds` | `10` | A session member whose server has had no route for this long is *lost* |

**What a member's state means** (the J2J page, *Members*):

| State | Meaning |
|---|---|
| *direct* | A link to it is up; *How* says on what: `TCP`, `TCP + UDP`, `TLS 443` |
| *routed* | No link of its own, but reachable through other members (*via*) |
| *waiting* | Not reachable now; the next try is shown. A member never reached is tried less and less often, up to every 5 minutes |
| *refused* | The handshake was refused: another network key or network id, or this server is not in its list |
| *waits for it* | No addresses (or `connect=false`): it has to dial this server |
| *not started* | J2J did not start here: the page says why |

- **Ports and firewalls.** Each server listens on TCP and UDP `j2j.port`. It is enough that one side of a pair can be dialled: a server behind NAT is listed without addresses and dials out. UDP is optional; without it best-effort traffic goes over TCP.
- **Who is in.** Only the members of the list who hold the key get in. Every refused attempt (wrong key, not in the list, another network) is logged as `j2j.handshake.refused`, at most once per address and minute with a count.
- **Same list everywhere.** Each server tells the others a hash of its member list; the page warns when a member's list differs (*list differs*), so the file can be rolled out one server at a time.
- **Time.** Run NTP on every server. Times on the links are UTC; the page shows each member's clock offset.
- **What is shared.** Each server tells the others its version, start time, CPU, memory and number of gateways (the member's details on the page). Nothing on one server can control another.
- **Mistakes.** A problem in the files (an unknown setting, a malformed address, `j2j.node.id` not in the list, no key) stops J2J, not the server: the start-up banner (`J2J: NOT STARTED: …`) and the page say what. *Reload member list* does not apply a list with problems while J2J runs; the running list stays.

Log events (2.7):

| Event | Level | Fields |
|---|---|---|
| `j2j.started` / `j2j.config.invalid` | NOTICE / WARNING | `network`, `node`, `members`, `port` / `problems` |
| `j2j.members.reloaded` | NOTICE | `state` |
| `j2j.link.up` / `j2j.link.down` | NOTICE / WARNING | `member`, `address`, `direction`, `channel` / `reason`, `uptimeseconds` |
| `j2j.node.reachable` / `j2j.node.unreachable` / `j2j.route.changed` | NOTICE / WARNING / NOTICE | `member`, `via`, `hops`, `cost` |
| `j2j.channel.fallback` / `j2j.channel.primary` | NOTICE | `member`, `address`, `proxy`: moved to the last resort on 443 / back to a primary address |
| `j2j.handshake.refused` | WARNING | `from`, `address`, `reason`, `side` (`ours`: we refused; `theirs`: they refused us), `count` |
| `j2j.members.mismatch` | WARNING | `member`, `theirs`, `ours`: its member list differs |
| `j2j.session.joined` / `j2j.session.left` | NOTICE | `session`, `member` (the server; none for this one's), `gateway`, `endpoint`, `model` |
| `j2j.session.memberlost` / `j2j.session.memberback` | WARNING / NOTICE | `session`, `member`, `gateway`: its server has had no route for `j2j.session.lostseconds` / is back |
| `j2j.session.modelmismatch` | WARNING | `session`, `member`, `gateway`, `theirs`, `ours`: another DIS version or exercise; no PDUs between them |
| `j2j.listen.failed` / `j2j.fallback.failed` / `j2j.udp.failed` | WARNING | `port`: it could not be opened (J2J runs without it; the page shows it) |

The protocol on the links is described in [j2j-wire-protocol.md](j2j-wire-protocol.md), the REST calls of the J2J page in [j2j-rest-api.md](j2j-rest-api.md).

### 2.9 API authentication (0.11.0)

With **API authentication** on, every call under `/api` needs an **API token**: the REST API, its live events (`/api/events`) and the map tiles (`/api/maps`). Programs send the token in a header; people using the Web UI paste it once on the login page. It is **off** by default (`api.auth.enabled=false`), and then everything works as before.

There is one access level: a valid token may do everything the API offers. The web pages themselves (HTML, scripts, pictures) are not protected; they hold no data.

**Switching it on:**

1. Make a token on the server, for its site (the server need not be stopped):

   ```
   ./run.sh --root=<site> --new-token=ops-wall          (Linux; the quick start: without --root)
   run.bat --root=<site> --new-token=ops-wall           (Windows)
   ```

   It prints the new token, e.g. `swt_VHuYdfV1XddBP5F2VOzsBSGNGTKyOoKLX3FGXwwC_-g`, and adds its *hash* to `etc/auth/api-tokens.settings`. **Copy it at once**: it is stored nowhere and cannot be shown again. The command makes the token and stops; it does not start the server.

   Run it as the account the server runs as, so the server can read the file: as a systemd service (1b) `sudo -u simweaver /opt/simweaver/junction/run.sh --root=/var/lib/simweaver-junction --new-token=ops-wall`; in Docker (1c) `docker exec simweaver-junction /bin/sh /opt/simweaver/junction/run.sh --new-token=ops-wall`.
2. Set `api.auth.enabled=true` in `etc/server.root.settings` and restart. The start-up lines say `API auth: on, 1 token in …`.

Run the command once per token. A token keeps working, across restarts, until its lines are deleted from the file or its expiry date (if it has one) has passed. Give each user or program its own token, so the log tells them apart and one can be revoked without the others.

| Option | Meaning |
|---|---|
| `--new-token=<name>` | The token's name: letters, digits, `.`, `_`, `-` (at most 64), first a letter or digit. It is what the log shows. `--new-token <name>` works too |
| `--expires=2027-06-30` | Optional: the last day the token is valid (UTC). Without it, it is valid until revoked |
| `--description="Ops wall screen"` | Optional: a note in the file |

**The token file** holds only the SHA-256 of each token, so a copy of the file does not let anyone in. The command makes it readable by its owner only (on Linux); keep it that way.

```
# etc/auth/api-tokens.settings
token.ops-wall.hash=sha256:6b0ab245fdb43c633d096ee2ba83b9fdbea2ac0a18fd44646d40665f9a7adbd1
token.ops-wall.created=2026-10-29T14:18:09Z
token.ops-wall.expires=2027-06-30
token.ops-wall.description=Ops wall screen
```

**Revoking a token:** delete its lines (`token.<name>.*`) from the file. The server reads the file again within a second of a change: from then on the token is refused, and browsers signed in with it are signed out. A token that has been lost cannot be shown again either: make a new one and delete the old one's lines.

**Programs** send the token in the `Authorization` header (RFC 6750):

```
curl -H "Authorization: Bearer swt_VHuY…" https://rift:8843/api/junction/gateways
```

Without a token, or with a wrong one, the answer is `401` with `WWW-Authenticate: Bearer realm="SimWeaver"`. `GET /api/auth/whoami` tells a program which token it is using ([rest-api.md](rest-api.md), 14).

**The Web UI** opens the login page (`login.html`) when it is not signed in. The token pasted there signs the browser in for `api.auth.sessionhours` (12): the server answers with a session cookie that the page's scripts cannot read, sent only to `/api`. **Sign out** in the top bar ends it (its tooltip names the token). A restart of the server signs every browser out. With the session cookie, a change (anything but reading) is accepted only from this server's own pages, so another web site cannot make a signed-in browser do something; behind a reverse proxy with another address, add the proxy's address to `api.auth.origins`.

**Wrong tokens:** an address that sends 10 wrong tokens within a minute gets `429 Too Many Requests` for the rest of that minute, also for a correct token. Browsers already signed in from that address carry on. Each refusal is logged as `api.auth.refused`, once per address and minute, with a count of the others.

**Log events** (2.7):

| Event | Level | Fields |
|---|---|---|
| `api.auth.on` | NOTICE | `tokens`, `file`: at start, when API authentication is on |
| `api.auth.tokens.invalid` | WARNING | `problem`: a line of the token file that is ignored (a bad hash, name or date) |
| `api.auth.refused` | WARNING | `address`, `reason` (no token, a wrong token, an ended session, a change from another site), `count` |
| `api.auth.signedin` / `api.auth.signedout` | NOTICE | `token`: a browser signed in / out with it |

With authentication on, the `by=` of every event names the token as well as the address, e.g. `by="10.0.0.5 (token ops-wall)"`.

**Not covered:** J2J links (2.8) have their own network key and port; the syslog connection (2.7) is outgoing.

### 2.10 Entity type names: SISO-REF-010 (0.11.1)

The object view shows an entity type in words below its numbers, with the country's ISO code before it:

```
EntityType   1.1.205.2.1.5.0
             SWE  CV9040A · Armored Fighting Vehicle
```

The names come from **SISO-REF-010** (*Enumerations for Simulation Interoperability*), delivered in the program folder as `enumerations/SISO-REF-010.xml` (release v37, 2026-05-25). It is read once at start; the start-up lines say `Enumerations: SISO-REF-010-v37 (2026-05-25), 27370 entity types`. They work for HLA and DIS datasources alike, for every value of the entity type form (`EntityType`, `AlternateEntityType`, a munition type in a `WeaponFire` …), and the object search finds objects by them.

When the file does not list a type down to its last number, the nearest broader name is shown, marked with ≈: an unknown specific gives the subcategory (*≈ Combat Vehicle 90 (CV90)*), an unknown category the domain and kind (*≈ Air platform*). Hover over the name for the whole chain. Kind 0 (*Other*) is not named.

**A newer release:** SISO publishes new releases a few times a year. Put SISO's `SISO-REF-010.xml` in the site's `etc/enumerations/` (it is used instead of the delivered one), or set `enumerations.siso.file` to another file, and restart. The schema (`.xsd`) is not needed. Without the file, or with `enumerations.siso.file=` empty, entity types are shown as numbers only.

**Licence:** SISO-REF-010 is © SISO Inc. and distributed unchanged under the licence in its own `<copyright>` element, with the attribution *Reprinted with permission from SISO Inc.* (`enumerations/NOTICE.txt` in the program folder). The BSD 3-Clause License of SimWeaver does not cover it.

### 2.11 MCP: tools for AI assistants (0.14.0)

The server can answer AI assistants and agents over the **Model Context Protocol** (MCP): Claude Desktop, Claude Code, an IDE assistant or a model running on your own computers can then ask it what the simulation looks like — which objects there are, where they are, how far apart and closing how fast, what fired at what, which gateway has trouble. The tools only read; nothing an assistant does through them changes a datasource, a gateway or a setting. It is **off** by default.

```properties
# etc/server.root.settings
mcp.enabled=true
# optional:
mcp.tools=                          # the tools offered, ; between them; empty = all 14
mcp.ratelimit.perminute=120         # requests per token (or address) and minute; 0 = no limit
mcp.maxresultkb=64                  # a larger answer is refused, asking the assistant to narrow its question
mcp.allowremotewithoutauth=false    # without API authentication: answer other computers too
```

The start-up lines say `MCP: POST /api/mcp, 14 tools, API tokens` (or *this machine only*).

**Who may ask.** The endpoint is `https://<server>:<port>/api/mcp`.

- With API authentication on (2.9), every request needs `Authorization: Bearer <token>`. Make the assistant a token of its own (`--new-token=assistant`), so its calls are logged under that name and it can be revoked alone. The Web UI's session cookie is not accepted there: a browser page cannot use a signed-in user's session to drive the tools.
- Without API authentication, only clients on the server's own computer are answered, unless `mcp.allowremotewithoutauth=true`. Do not set it on a network you do not control.
- Requests from another web site's pages (an `Origin` that is not this server's) are refused either way.

**Connecting an assistant.** Most assistants take a server URL and a header. For example, for Claude Code:

```
claude mcp add --transport http simweaver https://rift:8843/api/mcp --header "Authorization: Bearer swt_…"
```

A self-signed certificate must be trusted by the assistant's computer (or its runtime, e.g. `NODE_EXTRA_CA_CERTS` for Node-based clients). Assistants that only start local programs (stdio) need a small bridge program that forwards to the URL.

**The tools.** `server_overview` (start here), `health_check`, `list_datasources`, `list_classes`, `find_objects`, `get_object`, `relation` (range, bearing, closing speed and closest point of approach on the WGS84 ellipsoid), `recent_interactions`, `get_interaction`, `list_gateways`, `get_gateway`, `j2j_status`, `infra_list`, `infra_item`. Each answer is as of the moment it is asked (positions dead reckoned to then), in metres, m/s and degrees, with knots and nautical miles alongside. [rest-api.md](rest-api.md) section 16 describes them.

**What the assistant sees** is what the Web UI shows: object names, markings and attribute values from the simulation, gateway and federation names, addresses of DIS senders. An assistant using a model in the cloud sends what it asks for there. Use `mcp.tools` to leave tools out, or keep the server's MCP off, where that matters.

**Log events** (2.7): every tool call is logged as `mcp.call` (INFO; WARNING when it failed), with `tool`, `caller` (the token), `arguments` (cut at 300 characters), `ms`, `bytes` and `error`.

---

## 3. Security

Without API authentication (2.9, off by default) the REST API and the Web UI have **no login**: anyone who can reach the server's port can start and remove datasources and gateways and read everything they receive. Switch it on with `api.auth.enabled=true`, and restrict access to the port with a firewall or network segmentation either way.

With API authentication on, a token is a password: anyone who holds it can do everything the API offers. Give each user or program its own, keep them out of scripts that others can read, and revoke one by deleting its lines as soon as it may have leaked. The server keeps only their hashes. Traffic is always HTTPS, so tokens and session cookies never cross the network in clear text; with a self-signed certificate, check its fingerprint once on each client, or an attacker in between could read them.

J2J (2.8) links are encrypted and authenticated with the network key (AES-256-GCM, keys from an X25519 exchange, so recorded traffic stays secret even if the key leaks later). Whoever holds `etc/j2j/network.key` and is in the member list is trusted as a member: keep the file readable by the server's account only, and make a new key when someone leaves. The J2J port must be reachable by the other members only.

MCP (2.11) is off by default and only reads. With it on, an assistant holding a token can read everything the Web UI shows; text from the simulation (names, markings, chat) reaches the assistant's model and could try to steer it, so the tools describe such text as data, and none of them can change anything.

Syslog over UDP or TCP is not encrypted, and UDP messages can be lost without notice. Use `syslog.protocol=tls` when the log crosses networks you do not trust (2.7). The `by=` of an event is the client's address as the server sees it: without API authentication it says *from where*, not *who*; with it, also which token.

## 4. Configuration check codes (0.14.7)

Each finding of `--check` (1) has a code that stays the same in later releases, for monitoring rules
and searches. An *error* means the server, or a part of it, will not work; a *warning*, that it works
but probably not as meant or not safely; a *note*, something worth knowing. `--check` exits with 2
when there are errors, 1 when there are warnings (2 with `--strict`), else 0.

| Code | Severity | Meaning | What to do |
|---|---|---|---|
| FLD-001 | error | The site folder cannot be written: the server cannot keep its lock, logs and key there | Run the server as the owner of the site folder, or give that account write access |
| FLD-002 | note | The configuration folder does not exist yet: the first start (or --init) makes it from etc.dist |  |
| FLD-003 | warning | Settings read only at start were changed after the running server started | Restart the server to use them |
| FLD-004 | warning | Little free disk space for the site (logs, map tiles) | Free some space |
| FLD-005 | note | Files in the site hide delivered ones with the same name (FOMs, SISO-REF-010, the RPR table) | Delete the copies that are the same as the delivered files, so updates reach the site |
| FLD-006 | warning | A file in a configuration folder is not read: its name does not end as the server expects | Rename it (e.g. x.junction.settings), or remove it |
| FLD-007 | error | The log folder cannot be made or written: the log goes to the console only | Check logdir and the folder's permissions |
| FLD-008 | note | etcdir names another configuration folder than the site's etc |  |
| SET-001 | warning | A setting the server does not know (often a typing mistake): it has no effect | Correct the name, or remove the line |
| SET-002 | note | A setting written with an older name: still read | Use the current name |
| SET-003 | warning | A value the setting does not take: the server uses the default instead | Correct the value |
| SET-004 | warning | A setting that works only on the command line is in a settings file: it has no effect there | Remove the line; give it on the command line |
| SET-005 | error | Two settings use the same port: one of the listeners cannot open | Give each its own port |
| SET-006 | warning | A port is in use by another program (found with --probe) | Stop that program, or choose another port |
| SET-007 | note | A setting that has no effect as the others are set |  |
| SET-008 | note | A port below 1024 needs the right to bind it on Linux (not root) | Give java CAP_NET_BIND_SERVICE (the systemd unit has the lines), or use a port from 1024 |
| TLS-001 | error | The HTTPS key store cannot be opened: the web server does not start | Check webserver.keystore.path and webserver.keystore.pwd |
| TLS-002 | error | The key store holds no private key | Use a key store with the server's key and certificate |
| TLS-003 | error | The HTTPS certificate has expired: browsers refuse the server | Renew it; for the server's own key: delete the file and restart |
| TLS-004 | warning | The HTTPS certificate expires within 30 days | Renew it in time |
| TLS-005 | warning | The HTTPS certificate is not valid yet (or the clock is wrong) | Check the computer's clock |
| TLS-006 | warning | A name in webserver.tls.san is not in the certificate (the key was made before the setting changed) | Delete the key store file and restart: the server makes a new key with the names |
| TLS-007 | warning | A CA certificate without its intermediate certificates: browsers that lack them do not trust the server | Make the key store with the CA's chain (--setup can import PEM files) |
| TLS-008 | warning | A weak key (RSA under 2048 bits) | Make a new key |
| TLS-009 | note | There is no HTTPS key store yet: the first start (or --init) makes one |  |
| TLS-010 | warning | An entry of webserver.tls.san is neither a host name nor an address: it is left out | Correct it |
| RTI-001 | warning | HLA is configured, but the RTI library for that HLA version is not on the class path (RTI_JAR) | Set RTI_JAR to the RTI's jar (start script, /etc/default/simweaver-junction, the service file) |
| RTI-002 | error | An endpoint's own RTI library (endpoint.hla.rtijar) cannot be found or loaded | Correct the path |
| FOM-001 | error | A FOM cannot be read: a module is missing, is not a FOM, or the modules contradict each other | Correct the module names or files |
| JNC-001 | warning | The Junction configuration folder does not exist: no gateways | Copy the samples from the program's etc.dist/junctions, or set up a gateway with --setup |
| JNC-002 | error | A file of the Junction folder cannot be read |  |
| JNC-003 | error | A gateway configuration has errors: it cannot be started |  |
| JNC-004 | warning | A gateway configuration has a warning (as the Junction page shows it) |  |
| JNC-005 | warning | A setting Junction does not know in a gateway or kit file: it has no effect | Correct the name, or remove the line |
| JNC-006 | note | A gateway or kit setting with an older name: still read | Use the current name |
| JNC-007 | warning | A value a gateway or kit setting does not take | Correct the value |
| JNC-008 | error | A gateway with junction.autostart=true cannot start: it has errors or variables without defaults |  |
| JNC-009 | warning | Gateways started together use the same target: traffic may be doubled or loop |  |
| JNC-010 | note | Kits that no gateway uses |  |
| JNC-011 | note | Samples of this release that are not in the site's Junction folder | See the program's junctions.dist |
| JNC-012 | note | Junction is off (junction.enabled=false) |  |
| DSC-001 | warning | The datasource folder does not exist: no datasource configurations | Copy the samples from the program's etc.dist/datasources, or set one up with --setup |
| DSC-002 | warning | A file of the datasource folder is skipped by the server: no datasource.name or no valid datasource.standard |  |
| DSC-003 | warning | A setting a datasource configuration does not know: it has no effect | Correct the name, or remove the line |
| DSC-004 | warning | A value a datasource setting does not take | Correct the value |
| DSC-005 | warning | Two datasource configurations have the same name: the page cannot tell them apart | Rename one |
| DSC-006 | warning | A DIS interface that this computer does not have | Correct the interface or address |
| DSC-007 | note | A datasource setting with an older name: still read | Use the current name |
| J2J-001 | error | The J2J configuration has a problem: J2J does not start |  |
| J2J-002 | warning | An address of this server's own member entry is not an address of this computer | Correct member.&lt;id&gt;.addresses of this server, or j2j.node.id |
| J2J-003 | warning | A member's host name cannot be resolved (found with --probe) | Check the name or DNS |
| J2J-004 | note | J2J settings are set, but there is no member list: J2J is off |  |
| SEC-001 | warning | API authentication is off: anyone who reaches the web server's port can start and stop datasources and gateways | Turn it on (api.auth.enabled=true, a token with --new-token), or limit access to the port |
| SEC-002 | warning | MCP answers other computers without authentication | Turn API authentication on, or mcp.allowremotewithoutauth off |
| SEC-003 | warning | A secret file can be read by other accounts | Make it readable by the server's account only (chmod 600) |
| SEC-004 | warning | Lines of the token file are ignored | Correct or remove them |
| SEC-005 | note | Expired API tokens are still in the token file | Remove their lines |
| SEC-006 | note | A certificate of your own is kept with the default key store password | Choose another password |
| SEC-007 | note | The log goes to another computer unencrypted (syslog over UDP or TCP) | Use syslog.protocol=tls across networks you do not trust |
| SEC-008 | warning | API authentication is on, but there is no valid token: nobody can use the API or sign in | Make one with --new-token=&lt;name&gt; (or --setup) |
| LOG-001 | warning | A syslog setting is wrong: syslog stays off | Correct it |
| LOG-002 | warning | The syslog trust store cannot be found | Correct syslog.tls.truststore |
| LOG-003 | warning | SISO-REF-010 cannot be found or read: entity types are shown as numbers | Correct enumerations.siso.file |
| MAP-001 | warning | A map file named in the settings cannot be found | Correct map.file / map.files |
| MAP-002 | warning | map.default names no map that was found | Use the id (file name without extension) of a map |
| MAP-003 | note | No background maps: the map shows a grid | Put maps in maps/raster (install guide 2.4) |
| MAP-004 | warning | An overlay named in map.overlays cannot be found | Correct map.overlays |
| MAP-005 | warning | map.dir or map.overlays.dir names a folder that does not exist | Correct it, or remove the line |
| CHK-001 | error | A part of the check failed (a fault in the check, not in the configuration) | Report it, with the message |

---

By SimWeaver - released under the BSD 3-Clause License.
