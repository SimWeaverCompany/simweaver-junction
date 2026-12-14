package com.simweaver.rift.admin;

import com.simweaver.common.config.SimwPaths;
import com.simweaver.common.config.SimwProperties;
import com.simweaver.common.config.SiteFolders;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;

/**
 * 0.14.7: the site the setup wizard and the configuration check work on: its folders, its settings as the server
 * reads them, and whether a server runs on it now (the site lock of 0.14.5, tried without taking it).
 */
public final class Site {

    public final Path program;
    public final Path root;
    public final Path etc;
    /** How the site was chosen: {@code root}, {@code JUNCTION_SITE} or {@code the program folder}. */
    public final String source;
    /** The server settings as the server reads them (files and command line). */
    public final SimwProperties settings;

    private final String[] args;

    /**
     * @param settings the settings as {@link com.simweaver.rift.Server#readSettings} read them (it also set the
     *                 folders of {@link SimwPaths})
     * @param args     the command line, to read the settings again after the wizard wrote them
     */
    public Site(Path program, Path root, String source, SimwProperties settings, String[] args) {
        this.program = program;
        this.root = root;
        this.etc = SimwPaths.etcAbsolute();
        this.source = source;
        this.settings = settings;
        this.args = args == null ? new String[0] : args.clone();
    }

    /** The site with its settings read again (after the wizard changed them). */
    public Site reread() {
        return new Site(program, root, source, com.simweaver.rift.Server.readSettings(program, root, args), args);
    }

    /** A running server on this site, or null. */
    public static final class Running {
        public final long pid;
        public final Instant started;

        Running(long pid, Instant started) {
            this.pid = pid;
            this.started = started;
        }
    }

    /** Whether a server holds this site's lock now (the lock is not taken). */
    public Running running() {
        Path f = root.resolve(SiteFolders.LOCK_FILE);
        if (!Files.isRegularFile(f)) {
            return null;
        }
        try (FileChannel ch = FileChannel.open(f, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            FileLock l;
            try {
                l = ch.tryLock();
            } catch (OverlappingFileLockException e) {
                return new Running(ProcessHandle.current().pid(), null);   // this process holds it (tests)
            }
            if (l != null) {
                l.release();
                return null;
            }
            ByteBuffer b = ByteBuffer.allocate(64);
            ch.read(b, 0);
            String s = new String(b.array(), 0, b.position(), StandardCharsets.US_ASCII).trim();
            long pid = s.matches("\\d+") ? Long.parseLong(s) : -1;
            Instant started = pid < 0 ? null : ProcessHandle.of(pid).flatMap(p -> p.info().startInstant()).orElse(null);
            return new Running(pid, started);
        } catch (IOException e) {
            return null;
        }
    }

    /** A path for messages: relative to the site when it is in it, else as it is. */
    public String show(Path p) {
        if (p == null) {
            return null;
        }
        Path a = p.toAbsolutePath().normalize();
        if (a.startsWith(root)) {
            String r = root.relativize(a).toString().replace('\\', '/');
            return r.isEmpty() ? "." : r;
        }
        return a.toString();
    }

    /** A setting's path, relative to the site (the server's rule). */
    public Path path(String setting, String def) {
        return SimwPaths.site(settings.getString(setting, def));
    }

    /** The HTTPS key store as the server finds it. */
    public Path keyStore() {
        return SimwPaths.site(settings.getString("webserver.keystore.path",
                com.simweaver.common.tls.ServerKeyStore.defaultPath().toString()));
    }

    /** The junctions folder as the server finds it. */
    public Path junctionsDir() {
        String jdir = settings.getString("junction.dir", settings.getString("junktion.dir", "")).trim();
        if (jdir.isEmpty() || (SimwPaths.isMoved() && jdir.replace('\\', '/').equals("etc/junctions"))) {
            return SimwPaths.etc("junctions").toAbsolutePath().normalize();
        }
        return SimwPaths.site(jdir);
    }
}
