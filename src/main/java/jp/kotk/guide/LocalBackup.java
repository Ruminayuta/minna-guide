package jp.kotk.guide;

import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.zip.*;
import static java.nio.file.StandardOpenOption.*;

// サーバー停止中に使う。通常版のDBを復元先に指定できないようにする。
public class LocalBackup {
    private static final String FILE = "local.mv.db";

    public static void main(String[] args) throws IOException {
        Path home = Path.of(System.getProperty("user.home"), ".kotk-guide");
        if (args.length == 0) {
            System.out.println("Backup: " + backup(home));
        } else if (args.length == 1) {
            System.out.println("Recovered copy: " + restore(home, Path.of(args[0])));
        } else throw new IOException("Select one backup file.");
    }

    static Path backup(Path home) throws IOException {
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"));
        Path folder = home.resolve("backups");
        try (var source = FileChannel.open(home.resolve(FILE), READ, WRITE);
             var lock = source.tryLock()) {
            if (lock == null) throw new IOException("Stop the app before backing up.");
            long size = source.size();
            if (size == 0) throw new IOException("Empty database.");
            Files.createDirectories(folder);
            Path pending = Files.createTempFile(folder, "saving-", ".part");
            try {
                try (var zip = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(pending)))) {
                    zip.putNextEntry(new ZipEntry(FILE));
                    if (Channels.newInputStream(source).transferTo(zip) != size)
                        throw new IOException("Incomplete backup.");
                }
                return Files.move(pending, folder.resolve("guide-" + stamp + ".zip"));
            } finally {
                Files.deleteIfExists(pending);
            }
        } catch (OverlappingFileLockException busy) {
            throw new IOException("Stop the app before backing up.", busy);
        }
    }

    static Path restore(Path home, Path archive) throws IOException {
        // 末尾が欠けたZIPや、想定外のファイルを含むZIPは展開しない。
        long expected;
        try (var zip = new ZipFile(archive.toFile())) {
            ZipEntry entry = zip.getEntry(FILE);
            if (zip.size() != 1 || entry == null || entry.getSize() <= 0)
                throw new IOException("Not a guide backup.");
            expected = entry.getSize();
        }
        Files.createDirectories(home);
        Path folder = Files.createTempDirectory(home, "recovered-");
        Path pending = folder.resolve("restore.part");
        try {
            try (var zip = new ZipInputStream(new BufferedInputStream(Files.newInputStream(archive)))) {
                ZipEntry entry = zip.getNextEntry();
                if (entry == null || !FILE.equals(entry.getName()))
                    throw new IOException("Not a guide backup.");
                // 名前をパスに使わず、最後まで読んでZIPの破損も確認する。
                try (var out = Files.newOutputStream(pending, CREATE_NEW)) {
                    byte[] buffer = new byte[8192];
                    int n;
                    while ((n = zip.read(buffer)) != -1) {
                        expected -= n;
                        if (expected < 0) throw new IOException("Invalid size.");
                        out.write(buffer, 0, n);
                    }
                }
                if (expected != 0 || zip.getNextEntry() != null)
                    throw new IOException("Invalid backup.");
            }
            return Files.move(pending, folder.resolve(FILE));
        } finally {
            Files.deleteIfExists(pending);
            if (!Files.exists(folder.resolve(FILE))) Files.deleteIfExists(folder);
        }
    }
}
