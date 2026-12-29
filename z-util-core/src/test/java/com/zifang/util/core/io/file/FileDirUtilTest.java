package com.zifang.util.core.io.file;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FileDirUtilTest类。
 */
public class FileDirUtilTest {

    private File tempBaseDir;

    @BeforeEach
    /**
     * setUp方法。
     */
    public void setUp() throws Exception {
        tempBaseDir = Files.createTempDirectory("dir-test-base").toFile();
        tempBaseDir.deleteOnExit();
    }

    @AfterEach
    /**
     * tearDown方法。
     */
    public void tearDown() throws Exception {
        if (tempBaseDir != null && tempBaseDir.exists()) {
            deleteRecursively(tempBaseDir);
        }
    }

    private void deleteRecursively(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursively(child);
                }
            }
        }
        file.delete();
    }

    // ==================== mkdir ====================

    @Test
    /**
     * testMkdirCreatesDirectory方法。
     */
    public void testMkdirCreatesDirectory() throws Exception {
        File newDir = new File(tempBaseDir, "newdir");
        FileDirUtil.mkdir(newDir);
        assertTrue(newDir.exists());
        assertTrue(newDir.isDirectory());
    }

    @Test
    /**
     * testMkdirFromPathString方法。
     */
    public void testMkdirFromPathString() throws Exception {
        File newDir = new File(tempBaseDir, "newdir2");
        FileDirUtil.mkdir(newDir.getPath());
        assertTrue(newDir.exists());
        assertTrue(newDir.isDirectory());
    }

    @Test
    /**
     * testMkdirDoesNotThrowWhenExists方法。
     */
    public void testMkdirDoesNotThrowWhenExists() throws Exception {
        File existingDir = new File(tempBaseDir, "existing");
        existingDir.mkdirs();
        FileDirUtil.mkdir(existingDir); // should not throw
        assertTrue(existingDir.isDirectory());
    }

    @Test
    /**
     * testMkdirWithNullPath方法。
     */
    public void testMkdirWithNullPath() throws Exception {
        IOException ex = assertThrows(IOException.class, () -> {
        FileDirUtil.mkdir((String) null);
        });
    }

    @Test
    /**
     * testMkdirWithEmptyPath方法。
     */
    public void testMkdirWithEmptyPath() throws Exception {
        IOException ex = assertThrows(IOException.class, () -> {
        FileDirUtil.mkdir("");
        });
    }

    // ==================== mkdirs ====================

    @Test
    /**
     * testMkdirsCreatesNestedDirectories方法。
     */
    public void testMkdirsCreatesNestedDirectories() throws Exception {
        File nested = new File(tempBaseDir, "a/b/c/d");
        FileDirUtil.mkdirs(nested.getAbsolutePath());
        assertTrue(nested.exists());
        assertTrue(nested.isDirectory());
    }

    @Test
    /**
     * testMkdirsFromPathString方法。
     */
    public void testMkdirsFromPathString() throws Exception {
        File nested = new File(tempBaseDir, "x/y/z");
        FileDirUtil.mkdirs(nested.getPath());
        assertTrue(nested.exists());
        assertTrue(nested.isDirectory());
    }

    // ==================== cleanDir ====================

    @Test
    /**
     * testCleanDirRemovesFiles方法。
     */
    public void testCleanDirRemovesFiles() throws Exception {
        File dir = new File(tempBaseDir, "cleanme");
        dir.mkdirs();
        new File(dir, "file1.txt").createNewFile();
        new File(dir, "file2.txt").createNewFile();

        FileDirUtil.cleanDir(dir);
        assertTrue(dir.exists());
        assertTrue(dir.isDirectory());
        assertEquals(0, dir.listFiles().length);
    }

    @Test
    /**
     * testCleanDirRemovesSubdirs方法。
     */
    public void testCleanDirRemovesSubdirs() throws Exception {
        File dir = new File(tempBaseDir, "cleansub");
        dir.mkdirs();
        File subDir = new File(dir, "subdir");
        subDir.mkdirs();
        new File(subDir, "file.txt").createNewFile();

        FileDirUtil.cleanDir(dir);
        assertTrue(dir.exists());
        assertEquals(0, dir.listFiles().length);
    }

    @Test
    /**
     * testCleanDirWithNull方法。
     */
    public void testCleanDirWithNull() throws Exception {
        IOException ex = assertThrows(IOException.class, () -> {
        FileDirUtil.cleanDir(null);
        });
    }

    @Test
    /**
     * testCleanDirWithNonExistent方法。
     */
    public void testCleanDirWithNonExistent() throws Exception {
        IOException ex = assertThrows(IOException.class, () -> {
        FileDirUtil.cleanDir(new File(tempBaseDir, "non-existent"));
        });
    }

    // ==================== deleteDir ====================

    @Test
    /**
     * testDeleteDirRemovesDirAndContents方法。
     */
    public void testDeleteDirRemovesDirAndContents() throws Exception {
        File dir = new File(tempBaseDir, "deleteme");
        dir.mkdirs();
        new File(dir, "file.txt").createNewFile();
        File subDir = new File(dir, "subdir");
        subDir.mkdirs();
        new File(subDir, "file2.txt").createNewFile();

        FileDirUtil.deleteDir(dir);
        assertFalse(dir.exists());
    }

    @Test
    /**
     * testDeleteDirDoesNotThrowIfNotExists方法。
     */
    public void testDeleteDirDoesNotThrowIfNotExists() throws Exception {
        File nonExistent = new File(tempBaseDir, "non-existent-dir");
        FileDirUtil.deleteDir(nonExistent); // should not throw
    }

    @Test
    /**
     * testDeleteDirWithNull方法。
     */
    public void testDeleteDirWithNull() throws Exception {
        IOException ex = assertThrows(IOException.class, () -> {
        FileDirUtil.deleteDir((File) null);
        });
    }

    // ==================== deleteFile ====================

    @Test
    /**
     * testDeleteFileRemovesFile方法。
     */
    public void testDeleteFileRemovesFile() throws Exception {
        File file = new File(tempBaseDir, "deletefile.txt");
        file.createNewFile();
        FileDirUtil.deleteFile(file);
        assertFalse(file.exists());
    }

    @Test
    /**
     * testDeleteFileDoesNotThrowIfNotExists方法。
     */
    public void testDeleteFileDoesNotThrowIfNotExists() throws Exception {
        File nonExistent = new File(tempBaseDir, "non-existent-file.txt");
        FileDirUtil.deleteFile(nonExistent); // should not throw
    }

    @Test
    /**
     * testDeleteFileWithNull方法。
     */
    public void testDeleteFileWithNull() throws Exception {
        IOException ex = assertThrows(IOException.class, () -> {
        FileDirUtil.deleteFile((File) null);
        });
    }

    // ==================== isEmptyDir ====================

    @Test
    /**
     * testIsEmptyDirWithEmptyDir方法。
     */
    public void testIsEmptyDirWithEmptyDir() throws Exception {
        File emptyDir = new File(tempBaseDir, "empty");
        emptyDir.mkdirs();
        assertTrue(FileDirUtil.isEmptyDir(emptyDir));
    }

    @Test
    /**
     * testIsEmptyDirWithNonEmptyDir方法。
     */
    public void testIsEmptyDirWithNonEmptyDir() throws Exception {
        File dir = new File(tempBaseDir, "nonempty");
        dir.mkdirs();
        new File(dir, "file.txt").createNewFile();
        assertFalse(FileDirUtil.isEmptyDir(dir));
    }

    @Test
    /**
     * testIsEmptyDirWithFile方法。
     */
    public void testIsEmptyDirWithFile() throws Exception {
        File file = new File(tempBaseDir, "afile.txt");
        file.createNewFile();
        assertFalse(FileDirUtil.isEmptyDir(file));
    }

    @Test
    /**
     * testIsEmptyDirWithNull方法。
     */
    public void testIsEmptyDirWithNull() throws Exception {
        IOException ex = assertThrows(IOException.class, () -> {
        FileDirUtil.isEmptyDir(null);
        });
    }

    // ==================== listFiles ====================

    @Test
    /**
     * testListFilesReturnsFiles方法。
     */
    public void testListFilesReturnsFiles() throws Exception {
        File dir = new File(tempBaseDir, "listfiles");
        dir.mkdirs();
        File file1 = new File(dir, "file1.txt");
        File file2 = new File(dir, "file2.txt");
        file1.createNewFile();
        file2.createNewFile();

        List<File> files = FileDirUtil.listFiles(dir);
        assertEquals(2, files.size());
    }

    @Test
    /**
     * testListFilesWithEmptyDir方法。
     */
    public void testListFilesWithEmptyDir() throws Exception {
        File emptyDir = new File(tempBaseDir, "empty-list");
        emptyDir.mkdirs();
        List<File> files = FileDirUtil.listFiles(emptyDir);
        assertEquals(0, files.size());
    }

    @Test
    /**
     * testListFilesWithNull方法。
     */
    public void testListFilesWithNull() throws Exception {
        IOException ex = assertThrows(IOException.class, () -> {
        FileDirUtil.listFiles(null);
        });
    }

    // ==================== listFiles with extension filter ====================

    @Test
    /**
     * testListFilesWithExtension方法。
     */
    public void testListFilesWithExtension() throws Exception {
        File dir = new File(tempBaseDir, "extfilter");
        dir.mkdirs();
        new File(dir, "file1.txt").createNewFile();
        new File(dir, "file2.java").createNewFile();
        new File(dir, "file3.txt").createNewFile();

        List<File> txtFiles = FileDirUtil.listFiles(dir, "txt");
        assertEquals(2, txtFiles.size());
    }

    @Test
    /**
     * testListFilesWithExtensionNoMatch方法。
     */
    public void testListFilesWithExtensionNoMatch() throws Exception {
        File dir = new File(tempBaseDir, "extnomatch");
        dir.mkdirs();
        new File(dir, "file1.txt").createNewFile();
        List<File> xmlFiles = FileDirUtil.listFiles(dir, "xml");
        assertEquals(0, xmlFiles.size());
    }

    // ==================== listFilesRecursively ====================

    @Test
    /**
     * testListFilesRecursively方法。
     */
    public void testListFilesRecursively() throws Exception {
        File dir = new File(tempBaseDir, "recursive");
        dir.mkdirs();
        new File(dir, "file1.txt").createNewFile();
        File subDir = new File(dir, "subdir");
        subDir.mkdirs();
        new File(subDir, "file2.txt").createNewFile();

        List<File> files = FileDirUtil.listFilesRecursively(dir);
        assertEquals(2, files.size());
    }

    @Test
    /**
     * testListFilesRecursivelyEmptyDir方法。
     */
    public void testListFilesRecursivelyEmptyDir() throws Exception {
        File emptyDir = new File(tempBaseDir, "empty-recursive");
        emptyDir.mkdirs();
        List<File> files = FileDirUtil.listFilesRecursively(emptyDir);
        assertEquals(0, files.size());
    }

    @Test
    /**
     * testListFilesRecursivelyWithNull方法。
     */
    public void testListFilesRecursivelyWithNull() throws Exception {
        IOException ex = assertThrows(IOException.class, () -> {
        FileDirUtil.listFilesRecursively(null);
        });
    }

    // ==================== searchFile ====================

    @Test
    /**
     * testSearchFileFindsFile方法。
     */
    public void testSearchFileFindsFile() throws Exception {
        File dir = new File(tempBaseDir, "search");
        dir.mkdirs();
        File target = new File(dir, "target.txt");
        target.createNewFile();

        File found = FileDirUtil.searchFile(dir, "target.txt");
        assertNotNull(found);
        assertEquals(target, found);
    }

    @Test
    /**
     * testSearchFileInSubdir方法。
     */
    public void testSearchFileInSubdir() throws Exception {
        File dir = new File(tempBaseDir, "searchsub");
        dir.mkdirs();
        File subDir = new File(dir, "subdir");
        subDir.mkdirs();
        File target = new File(subDir, "target.txt");
        target.createNewFile();

        File found = FileDirUtil.searchFile(dir, "target.txt");
        assertNotNull(found);
        assertEquals(target, found);
    }

    @Test
    /**
     * testSearchFileNotFound方法。
     */
    public void testSearchFileNotFound() throws Exception {
        File dir = new File(tempBaseDir, "notfound");
        dir.mkdirs();
        File found = FileDirUtil.searchFile(dir, "nonexistent.txt");
        assertNull(found);
    }

    @Test
    /**
     * testSearchFileWithNullDir方法。
     */
    public void testSearchFileWithNullDir() throws Exception {
        IOException ex = assertThrows(IOException.class, () -> {
        FileDirUtil.searchFile(null, "file.txt");
        });
    }

    @Test
    /**
     * testSearchFileWithNullName方法。
     */
    public void testSearchFileWithNullName() throws Exception {
        IOException ex = assertThrows(IOException.class, () -> {
        FileDirUtil.searchFile(tempBaseDir, null);
        });
    }

    // ==================== ensureDirExists ====================

    @Test
    /**
     * testEnsureDirExistsCreatesNewDir方法。
     */
    public void testEnsureDirExistsCreatesNewDir() throws Exception {
        File newDir = new File(tempBaseDir, "ensure-new");
        FileDirUtil.ensureDirExists(newDir);
        assertTrue(newDir.exists());
    }

    @Test
    /**
     * testEnsureDirExistsReturnsExistingDir方法。
     */
    public void testEnsureDirExistsReturnsExistingDir() throws Exception {
        File existing = new File(tempBaseDir, "ensure-existing");
        existing.mkdirs();
        FileDirUtil.ensureDirExists(existing);
        assertTrue(existing.exists());
    }

    @Test
    /**
     * testEnsureDirExistsCreatesNestedDirs方法。
     */
    public void testEnsureDirExistsCreatesNestedDirs() throws Exception {
        File nested = new File(tempBaseDir, "ensure/nested/dir");
        FileDirUtil.ensureDirExists(nested);
        assertTrue(nested.exists());
    }

    @Test
    public void testDeleteDirQuietly() throws Exception {
        java.nio.file.Path dir = tempBaseDir.toPath().resolve("quiet/a");
        java.nio.file.Files.createDirectories(dir);
        java.nio.file.Files.write(dir.resolve("x.txt"), "x".getBytes("UTF-8"));
        FileDirUtil.deleteDirQuietly(tempBaseDir.toPath().resolve("quiet"));
        assertTrue(!java.nio.file.Files.exists(tempBaseDir.toPath().resolve("quiet")));
    }

    @Test
    /**
     * testEnsureDirExistsWithNull方法。
     */
    public void testEnsureDirExistsWithNull() throws Exception {
        IOException ex = assertThrows(IOException.class, () -> {
        FileDirUtil.ensureDirExists(null);
        });
    }
}
