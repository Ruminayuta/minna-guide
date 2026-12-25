package jp.kotk.guide;

import java.io.IOException;
import java.nio.file.*;
import java.sql.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import static org.junit.jupiter.api.Assertions.*;

class LocalBackupTests {
    @TempDir Path home;

    Connection open(Path folder) throws SQLException {
        return DriverManager.getConnection("jdbc:h2:file:" + folder.resolve("local")
            + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE");
    }

    @Test void roundTrip() throws Exception {
        try (var db = open(home); var sql = db.createStatement()) {
            ScriptUtils.executeSqlScript(db, new ClassPathResource("schema.sql"));
            sql.execute("insert into members values('読者','disabled')");
            sql.execute("insert into drafts(username,draft_key,content) values('読者','new','しんなり')");
            assertThrows(IOException.class, () -> LocalBackup.backup(home));
        }
        Path archive = LocalBackup.backup(home);
        try (var db = open(home); var sql = db.createStatement()) {
            sql.execute("update drafts set content='更新後'");
        }
        Path restored = LocalBackup.restore(home,archive);
        assertNotEquals(home,restored.getParent());
        try (var db = open(restored.getParent()); var sql = db.createStatement()) {
            ScriptUtils.executeSqlScript(db, new ClassPathResource("schema.sql"));
            try (var row = sql.executeQuery("select content from drafts where username='読者'")) {
                assertTrue(row.next());
                assertEquals("しんなり",row.getString(1));
            }
        }
        try (var db = open(home); var sql = db.createStatement();
             var row = sql.executeQuery("select content from drafts")) {
            assertTrue(row.next());
            assertEquals("更新後",row.getString(1));
        }
    }

    @Test void rejectIncompleteArchive() throws Exception {
        Files.writeString(home.resolve("local.mv.db"),"test");
        Path zip = LocalBackup.backup(home);
        try (var file = new java.io.RandomAccessFile(zip.toFile(),"rw")) {
            file.setLength(file.length()-12);
        }
        assertThrows(IOException.class, () -> LocalBackup.restore(home,zip));
        assertEquals("test",Files.readString(home.resolve("local.mv.db")));
    }
}
